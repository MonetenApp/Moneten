#!/bin/sh
# Builds and runs Tools/FinTSProbeJava, the hbci4java probe for the bank tests of issue #11.
# It gets the jars of hbci4java through scripts/hbci4java-jars.sh and compiles the probe with a JDK
# 17 or later.
# The arguments go to the probe. Its source file explains them. With --build-only the script compiles
# the probe and runs its self-test, which contacts no bank, as CI does.
set -e
cd "$(dirname "$0")/.."
OUT=.build/hbci4java/classes
. scripts/hbci4java-jars.sh
mkdir -p "$OUT"

# The probe shares the masking rules, the passport, and the orders of the helper, and its self-test reads recorded
# dialogs through the helper. The probe itself is no part of the helper, whose jar ships in the app.
if [ ! -f "$OUT/built" ] || [ -n "$(find Tools/FinTSProbeJava Tools/FinTSHelper -name '*.java' -newer "$OUT/built")" ]; then
	"$JDK/bin/javac" --release 17 -nowarn -cp "$CP" -d "$OUT" Tools/FinTSProbeJava/*.java Tools/FinTSHelper/*.java
	touch "$OUT/built"
fi
if [ "$1" = "--build-only" ]; then
	echo "Built $OUT/FinTSProbeJava.class with $("$JDK/bin/javac" -version 2>&1)"
	exec "$JDK/bin/java" -cp "$OUT:$CP" FinTSProbeJava --self-test Tools/FinTSProbeJava/Dialogs 2>/dev/null
fi
exec "$JDK/bin/java" -cp "$OUT:$CP" FinTSProbeJava "$@"
