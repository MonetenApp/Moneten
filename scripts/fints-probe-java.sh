#!/bin/sh
# Builds and runs Tools/FinTSProbeJava, the hbci4java probe for the bank tests of issue #11.
# It gets the jars of hbci4java through scripts/hbci4java-jars.sh and compiles the probe with a JDK
# 17 or later.
# The arguments go to the probe. Its source file explains them. With --build-only the script compiles
# the probe and runs its self-test, which contacts no bank, as CI does. The output has the risks of each recording.
set -e

# A relative folder of --record belongs to the folder of the caller, and not to the repository.
previous=""
for argument in "$@"; do
	shift
	if [ "$previous" = "--record" ]; then
		case "$argument" in ""|/*) ;; *) argument="$PWD/$argument" ;; esac
	fi
	set -- "$@" "$argument"
	previous="$argument"
done

cd "$(dirname "$0")/.."
OUT=.build/hbci4java/classes
. scripts/hbci4java-jars.sh

# The probe shares the masking rules, the passport, and the orders of the helper, and its self-test reads recorded
# dialogs through the helper. The probe itself is no part of the helper, whose jar ships in the app.
# The stamp names the sources, the jars, and the JDK of the build. A new, changed, or deleted one compiles everything
# into an empty folder, so that no class of a deleted file stays.
STAMP="$JDK $CP $(shasum -a 256 "$LOCK" Tools/FinTSProbeJava/*.java Tools/FinTSHelper/*.java)"
if [ "$(cat "$OUT/built" 2>/dev/null)" != "$STAMP" ]; then
	rm -rf .build/hbci4java/classes
	mkdir -p "$OUT"
	"$JDK/bin/javac" --release 17 -nowarn -cp "$CP" -d "$OUT" Tools/FinTSProbeJava/*.java Tools/FinTSHelper/*.java
	echo "$STAMP" > "$OUT/built"
fi
# scripts/record-banks.py builds before the first bank, so that its time limit never stops a build.
if [ "$1" = "--compile-only" ]; then
	exit 0
fi
if [ "$1" = "--build-only" ]; then
	echo "Built $OUT/FinTSProbeJava.class with $("$JDK/bin/javac" -version 2>&1)"
	# The script that asks the banks of a list through this probe, with a script in place of the probe.
	python3 scripts/test-record-banks.py
	# The self-test may not reach a bank (issue #668): the helper refuses, and the closed port is the second layer.
	exec "$JDK/bin/java" -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=9 -cp "$OUT:$CP" FinTSProbeJava --self-test Tools/FinTSProbeJava/Dialogs 2>/dev/null
fi
exec "$JDK/bin/java" -cp "$OUT:$CP" FinTSProbeJava "$@"
