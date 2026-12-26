#!/bin/bash
# Runs the page finder in the real Android library on an emulated ARM processor that knows SME but not SME2, like Snapdragon 8 Elite Gen 5.
# The emulators of the device tests are x86 and cannot show such a crash. Downloads 1.2 GB once.
# check.sh VERSION WORK_FOLDER [session option, e.g. mlas.disable_kleidiai]     needs: qemu-user-static, debugfs, python3 with numpy and onnxruntime
set -e
V=$1; mkdir -p "$2"; W=$(cd "$2"; pwd); H=$(cd "$(dirname "$0")"; pwd); M=$H/../../app/src/main/assets/page.onnx; cd "$W"
[ -d ndk ] || { curl -fsSo ndk.zip https://dl.google.com/android/repository/android-ndk-r27c-linux.zip; unzip -qo ndk.zip 'android-ndk-r27c/toolchains/llvm/*'; mv android-ndk-r27c ndk; rm ndk.zip; }
if [ ! -d root ]; then
  curl -fsSo img.zip https://dl.google.com/android/repository/sys-img/android/arm64-v8a-30_r02.zip; unzip -qo img.zip arm64-v8a/system.img
  tail -c +3145729 arm64-v8a/system.img | head -c 777146368 > sys.img; mkdir -p root/bin root/lib
  debugfs -R "rdump /system/bin/bootstrap root/bin" sys.img; debugfs -R "rdump /system/lib64/bootstrap root/lib" sys.img; rm -r img.zip arm64-v8a sys.img
fi
R=run-$V; mkdir -p $R; curl -fsS --retry 3 -o $R/a.aar ${MAVEN:-https://repo1.maven.org/maven2}/com/microsoft/onnxruntime/onnxruntime-android/$V/onnxruntime-android-$V.aar; unzip -qo $R/a.aar -d $R; cp $R/jni/arm64-v8a/libonnxruntime.so $R
B=ndk/toolchains/llvm/prebuilt/linux-x86_64; CC=$B/bin/aarch64-linux-android29-clang
# Empty stand-ins for the two libraries that need a whole phone.
for l in log android; do
  comm -12 <($B/bin/llvm-nm -D --undefined-only $R/libonnxruntime.so | awk '{print $2}' | sed 's/@.*//' | sort -u) <($B/bin/llvm-nm -D --defined-only $B/sysroot/usr/lib/aarch64-linux-android/29/lib$l.so | awk '{print $3}' | sed 's/@.*//' | sort -u) | awk '{print "void* "$1"(void){return 0;}"}' > $R/$l.c
  $CC -w -fno-builtin -shared -fPIC -o $R/lib$l.so $R/$l.c -Wl,-soname,lib$l.so
done
$CC -I$R/headers -o $R/t "$H/run.c" -L$R -lonnxruntime
python3 - "$M" <<'P'
import sys, numpy as np, onnxruntime as o
x = np.random.RandomState(1).rand(1, 3, 320, 320).astype('f4'); x.tofile('in.raw'); o.InferenceSession(sys.argv[1]).run(None, {'photo': x})[0].tofile('ref.raw')
P
rm -f out.raw; qemu-aarch64-static -cpu max -E LD_LIBRARY_PATH=$W/$R:$W/root/lib/bootstrap root/bin/bootstrap/linker64 $W/$R/t "$M" in.raw out.raw $3
python3 -c "import numpy as np; d = abs(np.fromfile('out.raw', 'f4') - np.fromfile('ref.raw', 'f4')).max(); print('largest difference', d); assert d < 1e-3"
