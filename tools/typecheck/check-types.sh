#!/usr/bin/env bash
# Real TYPE check of the app's Kotlin against the Android API, without the Android SDK.
# Downloads an android.jar (API 34) once and compiles every file in app/src/main with kotlinc, using small throw-away stubs
# (tools/typecheck/stubs) for androidx, coroutines and the MediaPipe wrapper. It catches wrong names, wrong types and wrong Android
# calls. It does NOT build the APK, does not check resources/manifest/Gradle, and the stubs only approximate the real libraries.
# The steam/ flavor (JavaSteam) is not covered. Needs Java 17+ and internet the first time.
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../../app/src/main/java/com/promaxx/wallpaper/live"
KC="${KOTLINC:-$HOME/.kotlinc/kotlinc/bin/kotlinc}"
JAR="${ANDROID_JAR:-/tmp/android-34.jar}"
if [ ! -x "$KC" ]; then bash "$HERE/../jvm-tests/run-tests.sh" > /dev/null 2>&1; fi
if [ ! -s "$JAR" ]; then
  curl -sSL -o "$JAR" https://github.com/Reginer/aosp-android-jar/raw/main/android-34/android.jar || { echo "could not download android.jar"; exit 2; }
fi
FILES=$(ls "$SRC"/*.kt | grep -v "/SubjectSegmenter.kt")
"$KC" -nowarn -cp "$JAR" -d /tmp/typecheck-out $FILES "$HERE"/stubs/*.kt > /tmp/typecheck.log 2>&1
N=$(grep -c "error:" /tmp/typecheck.log)
if [ "$N" = "0" ]; then echo "type check OK (0 errors)"; else echo "$N errors:"; grep "error:" /tmp/typecheck.log | sed -E 's#^.*/live/##' | head -40; fi
