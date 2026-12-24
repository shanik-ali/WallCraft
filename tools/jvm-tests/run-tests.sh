#!/usr/bin/env bash
# Runs the pure-Kotlin tests on a plain JVM (no Android needed). Needs Java 17+ and internet the first time (downloads kotlinc).
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../../app/src/main/java/com/promaxx/wallpaper/live"
KC="${KOTLINC:-$HOME/.kotlinc/kotlinc/bin/kotlinc}"
if [ ! -x "$KC" ]; then
  mkdir -p "$HOME/.kotlinc"
  curl -sSL -o /tmp/kotlinc.zip https://github.com/JetBrains/kotlin/releases/download/v2.3.21/kotlin-compiler-2.3.21.zip
  unzip -q -o /tmp/kotlinc.zip -d "$HOME/.kotlinc"
fi
run() { name=$1; shift; "$KC" -nowarn -include-runtime -d "/tmp/$name.jar" "$HERE/$name.kt" "$@" 2>&1 | grep -v '^warning' || true; echo "== $name"; java -jar "/tmp/$name.jar"; }
run CutoutTest "$SRC/CutoutOps.kt"
run PaletteTest "$SRC/PaletteOps.kt"
run ViewMathTest "$SRC/ViewMath.kt"
run NumeralsFeatherTest "$SRC/Numerals.kt" "$SRC/FeatherOps.kt"
run MergeStyleTest "$SRC/MergeOps.kt" "$SRC/StyleIds.kt"
run EffectsModelTest "$SRC/Effects.kt" "$SRC/ClockModel.kt" "$SRC/ClockStyles.kt" "$SRC/Numerals.kt"
run SafetyTest "$SRC/PathSafe.kt"
run OrderOpsTest "$SRC/OrderOps.kt"
run SnapTest "$SRC/SnapOps.kt"
run UndoTest "$SRC/UndoOps.kt"
run TutorialTest "$SRC/TutorialContent.kt"
run StrokeTest "$SRC/StrokeOps.kt"
run DateWeatherTest "$SRC/ClockModel.kt" "$SRC/ClockStyles.kt" "$SRC/Numerals.kt" "$SRC/Effects.kt" "$SRC/WeatherOps.kt"
run RemixTest "$SRC/RemixOps.kt" "$SRC/ClockModel.kt" "$SRC/ClockStyles.kt" "$SRC/Numerals.kt" "$SRC/Effects.kt"
run ScheduleTest "$SRC/ScheduleOps.kt"
run MediaTest "$SRC/MediaOps.kt"
run UpdateTest "$SRC/UpdateOps.kt"
run ShareTest "$SRC/ShareOps.kt" "$SRC/PathSafe.kt" "$SRC/ClockModel.kt" "$SRC/ClockStyles.kt" "$SRC/Numerals.kt" "$SRC/Effects.kt" "$SRC/ViewMath.kt"
