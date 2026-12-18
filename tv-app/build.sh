#!/usr/bin/env bash
# Builds TV Home without Gradle, straight from Android's build tools.
#   ANDROID_BUILD_TOOLS  folder with aapt2, d8, zipalign, apksigner (build-tools 34)
#   ANDROID_JAR          android.jar of the platform to compile against (API 33)
# Output: build/tv-home.apk, signed with a local test key (build/test.keystore).
set -euo pipefail
cd "$(dirname "$0")"
BT="${ANDROID_BUILD_TOOLS:?set ANDROID_BUILD_TOOLS}"
JAR="${ANDROID_JAR:?set ANDROID_JAR}"

rm -rf build/gen build/obj build/dex build/res.zip build/unsigned.apk build/aligned.apk
mkdir -p build/gen build/obj build/dex

python3 make_web.py          # the launcher page, from design/stage-demo.dc.html
python3 make_icons.py
mkdir -p assets && cp web/player-test.html assets/player-test.html   # Spotify in-app player test
# The browser's ad blocker: a public list of ad, pop-up and tracking servers
# (StevenBlack/hosts). Without the internet the app still builds, just with no list.
if curl -fsSL --max-time 60 https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts -o build/hosts.txt; then
  awk '$1=="0.0.0.0" && $2!="0.0.0.0" {print $2}' build/hosts.txt > assets/adhosts.txt
  echo "ad list: $(wc -l < assets/adhosts.txt) servers"
else
  echo "warning: no ad list (offline)"; : > assets/adhosts.txt
fi
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml -A assets \
  --java build/gen build/res.zip --min-sdk-version 24 --target-sdk-version 28 \
  ${VERSION_NAME_OVERRIDE:+--version-name "$VERSION_NAME_OVERRIDE" --replace-version}

javac -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -classpath "$JAR:$BT/core-lambda-stubs.jar" \
  -d build/obj $(find src build/gen -name '*.java')
(cd build/obj && jar cf ../classes.jar .)
"$BT/d8" --release --min-api 24 --lib "$JAR" --output build/dex build/classes.jar
(cd build/dex && zip -qj ../unsigned.apk classes.dex)

"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f build/test.keystore ]; then
  keytool -genkeypair -keystore build/test.keystore -storepass tvhome -keypass tvhome \
    -alias tvhome -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TV Home test" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks build/test.keystore --ks-pass pass:tvhome --key-pass pass:tvhome \
  --out build/tv-home.apk build/aligned.apk
"$BT/apksigner" verify build/tv-home.apk
ls -l build/tv-home.apk
