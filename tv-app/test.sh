#!/usr/bin/env bash
# Unit tests for TV Home's Android-free classes (no JUnit, no Gradle).
# Each test/**/*Test.java has a main that exits non-zero on a failed check.
# org.json comes from Robolectric's android-all jar (Maven Central).
set -euo pipefail
cd "$(dirname "$0")"
ALL=build/android-all.jar
if [ ! -f "$ALL" ]; then
  mkdir -p build
  curl -fsSL -o "$ALL" https://repo1.maven.org/maven2/org/robolectric/android-all/13-robolectric-9030017/android-all-13-robolectric-9030017.jar
fi
rm -rf build/test-obj; mkdir -p build/test-obj
SRC=$(grep -L "^import android\." src/com/tvui/home/*.java | xargs grep -l "^package" || true)
javac -source 8 -target 8 -Xlint:-options -nowarn -cp "$ALL" -d build/test-obj $SRC $(find test -name '*.java')
fail=0
for t in $(cd test && find . -name '*Test.java' | sed 's|^\./||; s|\.java$||; s|/|.|g'); do
  if java -cp "build/test-obj:$ALL" "$t"; then echo "ok   $t"; else echo "FAIL $t"; fail=1; fi
done
[ $fail -eq 0 ] && echo "all tests passed" || { echo "some tests failed"; exit 1; }
