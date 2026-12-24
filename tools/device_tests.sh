#!/bin/bash
# Installs the release build and its tests on the connected device, runs them and collects screenshots and the log.
set -e
./gradlew --no-daemon -PdeviceTest assembleRelease assembleReleaseAndroidTest
mkdir -p device-out
# Now and then an emulator starts without its memory setting and gives apps 16 MB, far less than any phone.
heap=$(adb shell getprop dalvik.vm.heapsize | tr -d '\r'); limit=$(adb shell getprop dalvik.vm.heapgrowthlimit | tr -d '\r'); echo "app memory: ${heap:-not set} / ${limit:-not set}"
case "$heap" in ""|?m|??m)
  adb root && adb wait-for-device
  adb shell "setprop dalvik.vm.heapsize 512m; setprop dalvik.vm.heapgrowthlimit 256m; stop; start"; sleep 5
  for i in $(seq 60); do [ "$(adb shell getprop init.svc.bootanim | tr -d '\r')" = stopped ] && adb shell pm path android >/dev/null 2>&1 && break; sleep 2; done; sleep 10
  echo "app memory now: $(adb shell getprop dalvik.vm.heapsize)";;
esac
adb install -r app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
adb logcat -c
# A slow emulator's own launcher must not cover the app with "isn't responding".
adb shell settings put global hide_error_dialogs 1 || true
adb shell am instrument -w -r com.polemarxos.scanleaf.test/androidx.test.runner.AndroidJUnitRunner | tee device-out/result.txt || true
adb logcat -d > device-out/logcat.txt || true
adb pull /sdcard/Android/data/com.polemarxos.scanleaf/files/shots device-out/ || true
grep -q "^OK (" device-out/result.txt
