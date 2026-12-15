#!/usr/bin/env bash
set -euo pipefail
adb install -r simulator/build/outputs/apk/debug/simulator-debug.apk
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w \
  de.gessm.healthbridge.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt
if ! grep -q '^OK (' result.txt; then
  adb logcat -d | grep -E 'HealthBridge|PebbleKit|PebbleSimulator|AndroidRuntime|WM-|HealthConnect' | tail -150
  exit 1
fi
# The privacy text promises this.
if adb shell dumpsys package de.gessm.healthbridge | grep -q 'android.permission.INTERNET'; then
  echo "The app must not request internet access" && exit 1
fi
P=de.gessm.healthbridge
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
D=$(python3 -c "import struct,time;n=int(time.time());print(b''.join(struct.pack('<BBHIIiiHH',1,o,t,n,0,v,0,9,i) for i,(o,t,v) in enumerate([(0,1,250),(1,1,50),(0,22,4200)])).hex())")
adb shell am start -W -n $P.simulator/.SendActivity --es data $D; sleep 5
for l in fr es it pt zh-Hans-CN zh-Hant-TW; do
  adb shell cmd locale set-app-locales $P --locales $l; adb shell am force-stop $P
  adb shell am start -W -n $P/.MainActivity; sleep 4; adb exec-out screencap -p > s.png; convert s.png -resize 360x s.jpg; echo "SHOT-$l-1 $(base64 -w0 s.jpg)"
  adb shell input swipe 150 500 150 60 200; adb shell input swipe 150 500 150 60 200; adb shell input swipe 150 500 150 60 200; sleep 2; adb exec-out screencap -p > s.png; convert s.png -resize 360x s.jpg; echo "SHOT-$l-2 $(base64 -w0 s.jpg)"
done
