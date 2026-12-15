#!/usr/bin/env bash
set -euo pipefail
adb install -r simulator/build/outputs/apk/debug/simulator-debug.apk
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w \
  io.github.semagess.healthbridge.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt
if ! grep -q '^OK (' result.txt; then
  adb logcat -d | grep -E 'HealthBridge|PebbleKit|PebbleSimulator|AndroidRuntime|WM-|HealthConnect' | tail -150
  exit 1
fi
# The privacy text promises this.
if adb shell dumpsys package io.github.semagess.healthbridge | grep -q 'android.permission.INTERNET'; then
  echo "The app must not request internet access" && exit 1
fi
