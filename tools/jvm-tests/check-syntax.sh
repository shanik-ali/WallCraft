#!/usr/bin/env bash
# Compiles every Kotlin file with kotlinc. Without the Android SDK almost every Android class is "unresolved", which is expected;
# this only reports REAL syntax-level errors (parse errors, redeclarations, platform clashes).
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../../app/src"
KC="${KOTLINC:-$HOME/.kotlinc/kotlinc/bin/kotlinc}"
"$KC" -nowarn -d /tmp/syntax-out $(find "$SRC" -name '*.kt') > /tmp/syntax.log 2>&1
grep -iE "expecting|unexpected tokens|unclosed|illegal|syntax|redeclaration|conflicting|already defined|platform declaration clash" /tmp/syntax.log || echo "no syntax-level errors"
