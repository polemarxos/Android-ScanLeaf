#!/bin/bash
# Installs the release build and its tests on the connected device, runs them and collects screenshots and the log.
set -e
./gradlew --no-daemon -PdeviceTest assembleRelease assembleReleaseAndroidTest
mkdir -p device-out
adb install -r app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
adb logcat -c
# A slow emulator's own launcher must not cover the app with "isn't responding".
adb shell settings put global hide_error_dialogs 1 || true
adb shell am instrument -w -r com.polemarxos.scanleaf.test/androidx.test.runner.AndroidJUnitRunner | tee device-out/result.txt || true
adb logcat -d > device-out/logcat.txt || true
adb pull /sdcard/Android/data/com.polemarxos.scanleaf/files/shots device-out/ || true
grep -q "^OK (" device-out/result.txt
