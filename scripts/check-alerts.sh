#!/bin/sh
# Checks that the OK button of an alert of the main window closes the alert for good. It drives the debug build of
# dist/Moneten.app (scripts/build-app.sh debug) through the debug harness as a user does: it sets the first database
# password in the sheet "Set Database Password", changes it in the sheet "Change Database Password", imports a CSV file
# through its preview sheet, and refreshes while the Mac is offline. Each of them ends with an alert. The check waits
# until the alert is on screen, clicks its OK button, and then expects no alert on screen, none in line, and no sheet on
# the main window, for 2 seconds. The harness command "alert" closes an alert in the model, so it never finds an OK
# button that leaves its alert in line, and an OK that showed the alert again without end went unnoticed.
# The app runs with a data folder under .build and a throwaway keychain file in MONETEN_KEYCHAIN_PATH, so it never opens
# the real database or the login keychain, and as a copy under its own bundle ID, so it leaves an installed Moneten alone.
set -e
cd "$(dirname "$0")/.."
BUILT=dist/Moneten.app
[ -d "$BUILT" ] || { echo "No $BUILT. Run scripts/build-app.sh debug first." >&2; exit 1; }
BUNDLE_ID=io.github.alexander-schneider.Moneten.check-alerts

NOTIFY=.build/check-alerts-notify
if [ ! -x "$NOTIFY" ] || [ scripts/check-alerts.sh -nt "$NOTIFY" ]; then
	mkdir -p .build
	cat > "$NOTIFY.swift" <<-'EOF'
	import Foundation
	let a = CommandLine.arguments
	DistributedNotificationCenter.default().postNotificationName(Notification.Name("io.github.moneten.debug"), object: a[1],
		userInfo: ["command": a[2], "argument": a.count > 3 ? a[3] : ""], deliverImmediately: true)
	EOF
	swiftc -o "$NOTIFY" "$NOTIFY.swift"
fi

# Under .build and not in the temporary folder: the Keychain entry of a new database names the path of the database
# file, and a path under /private/tmp reads back as /tmp once the file exists.
WORK="$(mktemp -d "$PWD/.build/check-alerts.XXXXXX")"
BUNDLE_ID="$BUNDLE_ID.${WORK##*.}"
finish() {
	if [ -n "$PID" ]; then
		kill "$PID" 2>/dev/null || true
		wait "$PID" 2>/dev/null || true
	fi
	scripts/forget-bundle.sh "$BUNDLE_ID" "$APP"
	rm -f "$KEYCHAIN"
	[ -n "$KEEP" ] && echo "The log stays in $WORK/debug." || rm -rf "$WORK"
}
trap finish EXIT
# Created and unlocked by its path, and removed as a file, because `security delete-keychain` edits the search list.
KEYCHAIN="$WORK/check-alerts.keychain-db"
security create-keychain -p check-alerts "$KEYCHAIN"
security unlock-keychain -p check-alerts "$KEYCHAIN"
security set-keychain-settings "$KEYCHAIN"
LOG="$WORK/debug/debug.log"
APP="$WORK/Moneten.app"
DATA="$WORK/data"
mkdir -p "$DATA"
defaults write "$DATA/Settings" showBannerNotificationOnNewTransactions -bool NO
ditto "$BUILT" "$APP"
/usr/libexec/PlistBuddy -c "Set :CFBundleIdentifier $BUNDLE_ID" "$APP/Contents/Info.plist"
codesign --force --sign - --entitlements App/Moneten.entitlements "$APP" 2>/dev/null
# English, so that the check compares the hashes of the English titles.
MONETEN_DATA_DIR="$DATA" MONETEN_DEBUG_DIR="$WORK/debug" MONETEN_KEYCHAIN_PATH="$KEYCHAIN" MONETEN_FINTS_HELPER="$PWD/scripts/fake-fints-helper.sh" MONETEN_DEBUG_NO_IDLE_LOCK=1 \
	"$APP/Contents/MacOS/Moneten" -ApplePersistenceIgnoreState YES -AppleLanguages '(en)' -AppleLocale en_US >"$WORK/app.log" 2>&1 &
PID=$!

send() {
	"$NOTIFY" "$WORK/debug" "$@"
}

# The hash of LogValue.hash in App/Sources/DebugLog.swift.
digest() {
	printf %s "$1" | shasum -a 256 | cut -c1-8
}

alive() {
	case "$(ps -o stat= -p "$PID")" in "" | Z*) return 1 ;; esac
}

lines() {
	{ wc -l <"$LOG"; } 2>/dev/null || echo 0
}

fail() {
	echo "$1 The end of the log:" >&2
	tail -8 "$LOG" >&2
	exit 1
}

# Sends the command in $2 and the rest every half second until a line written after the first send matches $1, for up
# to 30 seconds. Only a command that reads goes out more than once.
poll() {
	pattern=$1
	shift
	seen=$(lines)
	deadline=$(($(date +%s) + 30))
	while :; do
		send "$@"
		sleep 0.5
		tail -n +"$((seen + 1))" "$LOG" 2>/dev/null | grep -q "$pattern" && return
		alive || { echo "The app exited while waiting for \"$pattern\"." >&2; tail -20 "$WORK/app.log" >&2; exit 1; }
		[ "$(date +%s)" -lt "$deadline" ] || fail "No \"$pattern\" after 30 seconds."
	done
}

# Sends the command in $2 and the rest once and waits up to 30 seconds for a line after the send that matches $1.
once() {
	pattern=$1
	shift
	seen=$(lines)
	send "$@"
	deadline=$(($(date +%s) + 30))
	until tail -n +"$((seen + 1))" "$LOG" 2>/dev/null | grep -q "$pattern"; do
		sleep 0.5
		alive || { echo "The app exited while waiting for \"$pattern\"." >&2; tail -20 "$WORK/app.log" >&2; exit 1; }
		[ "$(date +%s)" -lt "$deadline" ] || fail "No \"$pattern\" after 30 seconds."
	done
}

# Clicks the control of the password sheet with the English title $1, as "controls press" does with a click.
press() {
	poll "^controls roles=.*$(digest "$1")" controls
	labels=$(grep "^controls roles=" "$LOG" | tail -1 | sed 's/.* labels=\([^ ]*\) .*/\1/')
	n=$(printf %s "$labels" | tr , '\n' | grep -n "^$(digest "$1")$" | cut -d: -f1)
	send controls "press $((n - 1))"
}

# Types $2 into editable field $1 of the sheet on top, once the field has the focus.
field() {
	poll "^focusfield count=[1-9]" focusfield
	send focusfield "$1"
	poll "^focusfield .*position=$1 editor=true$" focusfield
	send type "$2"
}

gone="^alertline message=- shown=false attached=false$"

# Waits until the alert with the title $1 is on screen, clicks its OK button, and expects the alert gone, also from the
# line, and to stay gone for 2 seconds.
okforgood() {
	poll "^alertstate title=$(digest "$1") shown=true$" alertstate
	once "^modal texts=" modal OK
	poll "$gone" alertline
	for _ in 1 2 3 4; do
		sleep 0.5
		once "^alertline " alertline
		tail -n +"$((seen + 1))" "$LOG" | grep -q "$gone" || fail "The alert \"$1\" came back after OK."
	done
}

poll "^phase=firstLaunch" state
send create
poll "^phase=unlocked" state

# The first password, as the sidebar and the menu offer it for a new database without one.
send sheet setPassword
poll "^topsheet shown=true$" topsheet
field 0 check-alerts-1
field 1 check-alerts-1
send controls "press 0"
poll "^controls roles=AXCheckBox,.* values=true," controls
press "Set Password"
okforgood "The password has been changed."

send sheet changePassword
poll "^topsheet shown=true$" topsheet
field 0 check-alerts-1
field 1 check-alerts-2
field 2 check-alerts-2
press OK
okforgood "The password has been changed."

# The result of an import, which shows once the preview sheet has slid out.
once "^offline done$" offline "giro Cash"
send select Cash
poll "^phase=unlocked .*selected=giro" state
printf '%s\n' "Date;Name;Amount" "03/04/2026;Kiosk;1.25" "05/06/2026;Kiosk;-2.50" >"$WORK/rows.csv"
send importfile "$WORK/rows.csv"
poll "^csv state " csv state
send csv "column 0=bookingDate"
send csv "column 1=name"
send csv "column 2=amount"
send csv "date monthDayYear"
send csv "decimal point"
poll "^csv state .*count=2 canImport=true" csv state
poll "^topsheet shown=true$" topsheet
seen=$(lines)
send key return
okforgood "Transaction Import"

# The error of a refresh, which a refresh while the Mac is offline shows.
send network off
send refresh all
okforgood "There is no Internet connection."
echo "OK closes the alerts for good."
