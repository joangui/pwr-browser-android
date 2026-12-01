#!/bin/bash
# Installs Obert in the running emulator and captures screenshots (used by CI for phone and tablet).
set -u
KIND="$1"
PKG=com.joanguisado.obert
OUT=ci-output/screenshots
mkdir -p "$OUT"
python3 tools/mock_paywall_server.py > "ci-output/mock-server-$KIND.log" 2>&1 &
SERVER=$!
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r -g Obert.apk
# The emulator's launcher sometimes shows an "isn't responding" dialog right after boot; let it settle.
sleep 25
adb shell am force-stop com.google.android.apps.nexuslauncher 2>/dev/null || true
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true

shot() {
  local name=$1 wait=$2; shift 2
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.MainActivity "$@" > /dev/null
  sleep "$wait"
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
  sleep 1
  adb exec-out screencap -p > "$OUT/$KIND-$name.png"
  echo "captured $KIND-$name"
}

shot 01-start-page          8
shot 02-website            20 -a android.intent.action.VIEW -d "https://en.wikipedia.org/wiki/Barcelona"
shot 03-paywall-reader     20 -a android.intent.action.VIEW -d "http://10.0.2.2:8080/jsonld"
shot 04-paywall-overlay    20 -a android.intent.action.VIEW -d "http://10.0.2.2:8080/soft"
shot 05-tab-switcher       18 -a android.intent.action.VIEW -d "https://www.apple.com/" --es extraTabs "https://github.com/,https://www.uoc.edu/" --es screen tabs
shot 06-settings            6 --es screen settings
shot 07-bookmarks           6 --es screen bookmarks
shot 08-address-bar         7 --es screen edit
adb shell cmd uimode night yes
shot 09-dark-website       20 -a android.intent.action.VIEW -d "https://www.bbc.com/news"
adb shell cmd uimode night no

adb logcat -d -t 400 | grep -iE "obert|chromium|AndroidRuntime" > "ci-output/logcat-$KIND.txt" || true
kill $SERVER 2>/dev/null || true
