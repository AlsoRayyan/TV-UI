#!/usr/bin/env bash
# Drives TV Home on the emulator with remote keys. Each step leaves a
# screenshot, and notes.txt says what the system reported after it.
set -u
OUT=tv-app/emulator-run
rm -rf "$OUT"; mkdir -p "$OUT"
N=0
note() { echo "$*" >> "$OUT/notes.txt"; }
ime() { adb shell dumpsys input_method | grep -o "mInputShown=[a-z]*" | head -1; }
top() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | sed 's/^ *//'; }
shot() { # name, wait seconds
  sleep "${2:-2}"; N=$((N+1)); f=$(printf "%02d-%s.png" "$N" "$1")
  adb exec-out screencap -p > "$OUT/$f"
  note "$f | $(ime) | $(top)"
}
key() { adb shell input keyevent "$@"; }

adb wait-for-device
adb shell wm size >> "$OUT/notes.txt"
adb logcat -c
adb install -r tv-app/build/tv-home.apk >> "$OUT/notes.txt" 2>&1
adb shell am start -W -n com.tvui.home/.MainActivity >> "$OUT/notes.txt" 2>&1
shot home 8

# Move down towards the search box, one press at a time.
for i in 1 2 3; do key KEYCODE_DPAD_DOWN; shot "down$i"; done
key KEYCODE_DPAD_CENTER; shot ok-on-focused 3
adb shell input text hello; shot typed-hello 3
key KEYCODE_ENTER; shot enter-after-typing 3
key KEYCODE_BACK; shot back 2
key KEYCODE_BACK; shot back-again 2

# Open whatever app tile is left of the stage (YouTube is on this emulator).
key KEYCODE_DPAD_LEFT; shot left 2
key KEYCODE_DPAD_CENTER; shot ok-on-app 6
key KEYCODE_BACK; shot back-from-app 3
adb shell am start -n com.tvui.home/.MainActivity >/dev/null 2>&1; shot home-again 3

# Apps: Netflix/YouTube/Spotify aren't on the emulator, so expect "isn't installed".
note "launchable apps on the emulator:"
adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER | grep -E "packageName=" | sort -u >> "$OUT/notes.txt"
note "tv inputs:"
adb shell dumpsys tv_input | grep -iE "inputId|label" | head -20 >> "$OUT/notes.txt"

# Home button without the helper.
key KEYCODE_HOME; shot home-key-no-helper 4

# Switch on the helper (same as the Accessibility setting), then Home again.
adb shell settings put secure enabled_accessibility_services com.tvui.home/com.tvui.home.HomeService
adb shell settings put secure accessibility_enabled 1
shot helper-on 5
adb shell am start -n com.android.tv.settings/.MainSettings >/dev/null 2>&1; shot opened-tv-settings 4
key KEYCODE_HOME; shot home-key-with-helper 4

# Music: not signed in to Spotify, so this should open Spotify's own sign-in
# page for the TV Home app (an "invalid client" or "redirect URI" error means
# the Client ID or Redirect URI is wrong).
adb shell am start -n com.tvui.home/.MainActivity >/dev/null 2>&1; sleep 2
adb shell am start -n com.tvui.home/.MainActivity --es open music >/dev/null 2>&1; shot spotify-sign-in 12
key KEYCODE_BACK; shot back-from-sign-in 3

# ---- v0.4: Wi-Fi menu, weather, USB, voice, picture, sleep timer
go() { adb shell am start -n com.tvui.home/.MainActivity "$@" >/dev/null 2>&1; }
go; shot home-weather 6
note "weather prefs: $(adb shell run-as com.tvui.home cat shared_prefs/weather.xml 2>/dev/null | tr -d '\n' | head -c 400)"
go --es open wifi; shot wifi-menu-first 5
key KEYCODE_DPAD_CENTER; shot wifi-after-ok 3
adb shell pm grant com.tvui.home android.permission.ACCESS_FINE_LOCATION
key KEYCODE_BACK; sleep 1; go; sleep 1; go --es open wifi; shot wifi-menu-location-on 8
note "wifi: $(adb shell dumpsys wifi | grep -m2 -E 'mWifiInfo|SSID:' | head -c 300)"
key KEYCODE_BACK; sleep 1
# USB browser on a test folder (the emulator has no USB drive), then the real drive list.
adb shell mkdir -p /sdcard/Download/tvtest/Holiday
adb shell screencap -p /sdcard/Download/tvtest/Holiday/screen1.png
adb shell screencap -p /sdcard/Download/tvtest/screen2.png
adb shell cp /system/media/audio/ringtones/*.ogg /sdcard/Download/tvtest/ 2>/dev/null
adb shell pm grant com.tvui.home android.permission.READ_EXTERNAL_STORAGE
go --es open media --es root /sdcard/Download/tvtest; shot usb-folder 4
key KEYCODE_DPAD_CENTER; shot usb-open-folder 3
key KEYCODE_DPAD_CENTER; shot usb-photo 4
key KEYCODE_BACK; key KEYCODE_BACK; shot usb-back 3
go --es open media --es kind photos --es root /sdcard/Download/tvtest; shot photos-list 4
key KEYCODE_BACK; sleep 1
go --es open media; shot usb-no-drive 3
key KEYCODE_BACK; sleep 1
go --es open voice; shot voice 5
key KEYCODE_BACK; sleep 2
go --es open picture; shot picture-settings 4
key KEYCODE_HOME; sleep 2
# Sleep timer end: with the Home helper on, the screen should turn off.
go --es open sleepnow; sleep 4
note "after sleep: $(adb shell dumpsys power | grep -m1 -E 'mWakefulness=')"
key KEYCODE_WAKEUP; sleep 3
note "after wake: $(adb shell dumpsys power | grep -m1 -E 'mWakefulness=')"
go; shot after-sleep-wake 4

# Frame rate: the home screen, then the music screen while browsing discs
# (sample shelf, a disc spinning). gfxinfo counts frames that missed 16 ms.
# The emulator draws with a software GPU, so compare the two, not the TV.
frames() { # label
  note "frames: $1"
  adb shell dumpsys gfxinfo com.tvui.home | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile" >> "$OUT/notes.txt"
}
adb shell am start -n com.tvui.home/.MainActivity >/dev/null 2>&1; sleep 3
adb shell dumpsys gfxinfo com.tvui.home reset >/dev/null
for i in 1 2 3; do key KEYCODE_DPAD_RIGHT; sleep 1; done; for i in 1 2 3; do key KEYCODE_DPAD_LEFT; sleep 1; done; sleep 3
frames "home screen, arrows"
adb shell am start -n com.tvui.home/.MainActivity --es open music-demo >/dev/null 2>&1; sleep 4
adb shell dumpsys gfxinfo com.tvui.home reset >/dev/null
for i in 1 2 3 4; do key KEYCODE_DPAD_RIGHT; sleep 1.5; done; key KEYCODE_SPACE; sleep 2; key KEYCODE_SPACE; sleep 1.5
for i in 1 2 3 4; do key KEYCODE_DPAD_LEFT; sleep 1.5; done; sleep 4
frames "music screen, browsing discs"
shot music-demo 1
# Spotify in-app player test: not signed in here, but the copy protection (Widevine) step runs.
go --es open playertest; shot player-test 8
adb logcat -d -s PlayerTest > "$OUT/player-test-log.txt" 2>/dev/null
key KEYCODE_BACK; sleep 1
key KEYCODE_BACK; sleep 2

# ---- 0.6: browser pop-up blocking, remote on a full-screen video, self-update.
# Test pages come from this machine: localhost:8000 and 127.0.0.1:8000 count as two sites.
PAGES=tv-app/emulator-pages
command -v ffmpeg >/dev/null && ffmpeg -loglevel error -f lavfi -i testsrc=duration=120:size=640x360:rate=25 -pix_fmt yuv420p -y "$PAGES/clip.mp4"
(cd "$PAGES" && python3 -m http.server 8000 > ../emulator-run/http.log 2>&1 &)
sleep 2
adb reverse tcp:8000 tcp:8000
served() { grep -c "$1" "$OUT/http.log" || true; }
go --es open web --es url http://localhost:8000/trap.html; shot browser-trap 6
key KEYCODE_DPAD_CENTER; shot browser-trap-after-ok 4
note "popup blocking: ad requests=$(served 'GET /ad.html') (want 0)"
key KEYCODE_HOME; sleep 2
go --es open web --es url http://localhost:8000/link.html; shot browser-link 6
key KEYCODE_DPAD_CENTER; shot browser-link-after-ok 5
note "real link: other.html requests=$(served 'GET /other.html') (want 1)"
key KEYCODE_HOME; sleep 2
go --es open web --es url http://localhost:8000/video.html; sleep 6
key KEYCODE_DPAD_CENTER; shot video-fullscreen 4
note "video before OK: $(grep -o 'paused=[a-z]*&t=[0-9]*&fs=[a-z]*' "$OUT/http.log" | tail -1)"
key KEYCODE_DPAD_CENTER; sleep 3
note "video after OK (want paused=true): $(grep -o 'paused=[a-z]*&t=[0-9]*&fs=[a-z]*' "$OUT/http.log" | tail -1)"
key KEYCODE_DPAD_RIGHT; sleep 2
note "video after Right (want t +10): $(grep -o 'paused=[a-z]*&t=[0-9]*&fs=[a-z]*' "$OUT/http.log" | tail -1)"
key KEYCODE_MEDIA_PLAY_PAUSE; sleep 3
note "video after Play/Pause (want paused=false): $(grep -o 'paused=[a-z]*&t=[0-9]*&fs=[a-z]*' "$OUT/http.log" | tail -1)"
shot video-after-keys 1
key KEYCODE_BACK; sleep 1; key KEYCODE_HOME; sleep 2
# The same player inside a frame from another site: only the Space/arrow keys can reach it.
go --es open web --es url http://localhost:8000/iframe.html; sleep 6
key KEYCODE_DPAD_CENTER; shot iframe-fullscreen 4
last() { grep 'video.html?frame' -A0 "$OUT/http.log" >/dev/null; grep -o 'paused=[a-z]*&t=[0-9]*&fs=[a-z]*' "$OUT/http.log" | tail -1; }
note "iframe video before OK: $(last)"
key KEYCODE_DPAD_CENTER; sleep 3
note "iframe video after OK (want paused=true): $(last)"
key KEYCODE_DPAD_RIGHT; sleep 2
note "iframe video after Right (want t +10): $(last)"
key KEYCODE_BACK; sleep 1; key KEYCODE_HOME; sleep 2
# Self-update: this build calls itself an old version, so the latest release is newer.
note "installed: $(adb shell dumpsys package com.tvui.home | grep -m1 versionName)"
adb shell appops set com.tvui.home REQUEST_INSTALL_PACKAGES allow
go --es open update; sleep 8
note "update state: $(adb shell run-as com.tvui.home cat shared_prefs/update.xml 2>/dev/null | tr -d '\n' | head -c 400)"
go --es open update-install; shot update-installer 15
key KEYCODE_DPAD_RIGHT; shot update-installer-right 2
key KEYCODE_DPAD_CENTER; sleep 15
note "after install: $(adb shell dumpsys package com.tvui.home | grep -m1 versionName)"
shot after-update 2
adb shell am start -n com.tvui.home/.MainActivity >/dev/null 2>&1; sleep 3

adb logcat -d > "$OUT/logcat-before-reboot-all.txt" 2>/dev/null
# Power-on: reboot and see what comes up.
adb reboot
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
shot after-reboot 25

adb shell dumpsys gfxinfo com.tvui.home | grep -E "Total frames|Janky|percentile" >> "$OUT/notes.txt"
adb logcat -d > "$OUT/logcat-all.txt" 2>/dev/null
for f in before-reboot-all all; do
  grep -E "FATAL|tvhome|Console|com.tvui.home|HomeService|ActivityTaskManager: START" "$OUT/logcat-$f.txt" | grep -v "E chromium" | tail -150 > "$OUT/logcat-${f%-all}.txt"
  rm -f "$OUT/logcat-$f.txt"
done
exit 0
