#!/bin/sh
# Runs the UI performance scenarios of App/Sources/PerfCheck.swift in the optimized Perf build.
# A scenario over the half second of the spec is reported as slow. The script fails when a scenario
# hangs past the limit, a table misses rows, or the app dies.
# The app runs with a temporary data folder, so it never opens the real database, with a throwaway keychain
# file in MONETEN_KEYCHAIN_PATH, so it never opens the login keychain, and as a copy under
# its own bundle ID, so it leaves the settings and window frames of an installed Moneten alone.
# "scripts/perf-check.sh switching 5" runs the sidebar switches on a ledger of 100,000 transactions five times instead.
set -e
cd "$(dirname "$0")/.."
scripts/generate-project.sh
xcodebuild -project App/Moneten.xcodeproj -scheme Moneten -configuration Perf -derivedDataPath .build/xcode \
	-disableAutomaticPackageResolution -quiet build
BUILT=.build/xcode/Build/Products/Perf/Moneten.app
# Each run has a bundle ID of its own, whose settings the end of the run deletes, so runs from several
# worktrees at once never share settings.
BUNDLE_ID=io.github.alexander-schneider.Moneten.perf-check

NOTIFY=.build/perf-notify
if [ ! -x "$NOTIFY" ] || [ scripts/perf-check.sh -nt "$NOTIFY" ]; then
	cat > "$NOTIFY.swift" <<-'EOF'
	import Foundation
	let a = CommandLine.arguments
	DistributedNotificationCenter.default().postNotificationName(Notification.Name("io.github.moneten.debug"), object: a[1],
		userInfo: ["command": a[2], "argument": a.count > 3 ? a[3] : ""], deliverImmediately: true)
	EOF
	swiftc -o "$NOTIFY" "$NOTIFY.swift"
fi

WORK="$(mktemp -d)"
# The keychain file of the run, created and unlocked by its path. `security create-keychain` leaves the default
# keychain and the search list of the user alone. The end of the run removes the file itself, because
# `security delete-keychain` edits the search list.
KEYCHAIN="$WORK/perf-check.keychain-db"
trap 'rm -rf "$WORK"' EXIT
security create-keychain -p perf-check "$KEYCHAIN"
security unlock-keychain -p perf-check "$KEYCHAIN"
security set-keychain-settings "$KEYCHAIN"
LOG="$WORK/debug/debug.log"
APP="$WORK/Moneten.app"
BUNDLE_ID="$BUNDLE_ID.${WORK##*.}"
# Without a banner, the app never asks for the permission to notify, so a run leaves no entry in the
# Notifications settings. A run with a data folder of its own reads its settings from "Settings.plist" in the
# folder (issue #220), which goes with the folder.
mkdir -p "$WORK/data"
defaults write "$WORK/data/Settings" showBannerNotificationOnNewTransactions -bool NO
ditto "$BUILT" "$APP"
/usr/libexec/PlistBuddy -c "Set :CFBundleIdentifier $BUNDLE_ID" "$APP/Contents/Info.plist"
codesign --force --sign - --entitlements App/Moneten.entitlements "$APP"
MONETEN_DATA_DIR="$WORK/data" MONETEN_DEBUG_DIR="$WORK/debug" MONETEN_KEYCHAIN_PATH="$KEYCHAIN" MONETEN_DEBUG_NO_IDLE_LOCK=1 "$APP/Contents/MacOS/Moneten" \
	-viewMode barChart -ApplePersistenceIgnoreState YES >"$WORK/app.log" 2>&1 &
PID=$!

report() {
	[ -f "$LOG" ] && awk -F '[ =]' 'BEGIN { printf "%-30s %9s %10s %13s  %-6s %8s\n", "scenario", "stall_ms", "budget_ms", "footprint_mb", "result", "busy_ms" }
		/^perf .* stall_ms=/ { printf "%-30s %9s %10s %13s  %-6s %8s\n", $2, $4, $6, $8, $10, $12; next } /^perf / { print }' "$LOG"
	kill $PID 2>/dev/null || true
	wait $PID 2>/dev/null || true
	scripts/forget-bundle.sh "$BUNDLE_ID" "$APP"
	rm -rf "$WORK"
}
trap report EXIT

send() {
	"$NOTIFY" "$WORK/debug" "$@"
}

alive() {
	case "$(ps -o stat= -p "$PID")" in "" | Z*) return 1 ;; esac
}

died() {
	echo "The app exited $1. Its output:" >&2
	tail -20 "$WORK/app.log" >&2
	exit 1
}

# Waits up to $2 seconds for a line in the debug log that matches $1.
wait_for() {
	deadline=$(($(date +%s) + $2))
	until grep -q "$1" "$LOG" 2>/dev/null; do
		alive || died "before \"$1\", in the scenario after the last one listed"
		if [ "$(date +%s)" -ge "$deadline" ]; then
			echo "No \"$1\" after $2 seconds." >&2
			exit 1
		fi
		sleep 0.2
	done
}

started=$(($(date +%s) + 60))
until grep -q "^phase=" "$LOG" 2>/dev/null; do
	alive || died "at launch"
	if [ "$(date +%s)" -ge "$started" ]; then
		echo "The app did not answer within 60 seconds of its launch." >&2
		exit 1
	fi
	send state
	sleep 1
done
send create perf-check
send state
wait_for "phase=unlocked" 30
send perf "$*"
wait_for "^perf done" 1800
send quit
for _ in 1 2 3 4 5 6 7 8 9 10; do alive || break; sleep 0.5; done
# Issue #220: the settings of the run go into "Settings.plist" in its data folder, and the standard defaults of the
# bundle ID get none of them, so a run never changes the settings of a real copy of the app.
defaults read "$WORK/data/Settings" showBannerNotificationOnNewTransactions >/dev/null 2>&1 \
	|| { echo "The settings of the run hold no showBannerNotificationOnNewTransactions." >&2; exit 1; }
for key in selectedSidebarRow showBannerNotificationOnNewTransactions categoryViewMode extensionDeviceUuid vatRates; do
	if defaults read "$BUNDLE_ID" "$key" >/dev/null 2>&1; then
		echo "The run wrote $key into the standard defaults of its bundle ID." >&2
		exit 1
	fi
done
if [ -n "$GITHUB_ACTIONS" ]; then
	awk '/^perf .* result=slow$/ { print "::warning title=Slow UI scenario::" $2 " blocked the main thread for " substr($3, 10) " ms, over the budget of " substr($4, 11) " ms" }' "$LOG"
fi
grep -q "^perf done failures=0 " "$LOG"
