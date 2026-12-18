#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$ANDROID_HOME/build-tools/36.0.0:$ANDROID_HOME/platform-tools:$PATH"
jar="$ANDROID_HOME/platforms/android-35/android.jar"
image="system-images;android-30;default;x86_64"
sdkmanager "platform-tools" "emulator" "$image"
echo no | avdmanager create avd --name mobile --package "$image" --force
sudo chmod 666 /dev/kvm
"$ANDROID_HOME/emulator/emulator" -avd mobile -no-window -no-snapshot -no-audio -no-boot-anim \
    -gpu swiftshader_indirect -cores 2 >build/emulator.log 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true' EXIT
if ! timeout 240 bash -c 'adb wait-for-device; until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'; then
    tail -100 build/emulator.log
    exit 1
fi
adb shell input keyevent 82
adb install "release/Zapret-Plus-$(python3 scripts/version.py).apk"
adb shell am start -W -n local.zm.plus/.Main
sleep 3
adb shell pidof local.zm.plus || { adb logcat -d -b crash; exit 1; }

# Test the JNI entry points with a socket pair without requesting a system VPN.
mkdir -p build/smoke
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$ANDROID_HOME/build-tools/36.0.0/core-lambda-stubs.jar:$jar" \
    -cp build/classes -d build/smoke tests/Smoke.java
d8 --min-api 29 --lib "$jar" --output build/smoke.jar \
    build/smoke/local/zm/plus/Smoke.class build/classes/local/zm/plus/Profiles.class \
    build/classes/hev/htproxy/TProxyService.class
adb push build/smoke.jar build/lib/x86_64/libhev-socks5-tunnel.so assets/*.txt /data/local/tmp/
adb push build/lib/x86_64/libtpws.so /data/local/tmp/testtpws
adb shell chmod 755 /data/local/tmp/testtpws
timeout 75 adb shell 'cd /data/local/tmp && CLASSPATH=/data/local/tmp/smoke.jar app_process -Djava.library.path=/data/local/tmp /system/bin local.zm.plus.Smoke'
timeout 150 python3 tests/android_tpws.py --auth-only
