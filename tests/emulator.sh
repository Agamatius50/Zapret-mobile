#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$ANDROID_HOME/build-tools/36.0.0:$ANDROID_HOME/platform-tools:$PATH"
jar="$ANDROID_HOME/platforms/android-35/android.jar"
image="system-images;android-30;default;x86_64"
sdkmanager "platform-tools" "emulator" "$image"
RUNNER_TEMP=${RUNNER_TEMP:-"$PWD/build"}
export ANDROID_USER_HOME="$RUNNER_TEMP/android-user"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
avdmanager create avd --name mobile --package "$image" --device pixel_2 --force </dev/null
if [[ ! -f "$ANDROID_AVD_HOME/mobile.ini" ]]; then
    ini=$(find "$RUNNER_TEMP" "$HOME" -name mobile.ini -print -quit)
    test -n "$ini" || { avdmanager list avd; exit 1; }
    export ANDROID_AVD_HOME="${ini%/*}"
fi
emulator="$ANDROID_HOME/emulator/emulator"
"$emulator" -list-avds | grep -Fx mobile
sudo chown "$(id -un)" /dev/kvm
"$emulator" -avd mobile -no-window -no-snapshot -no-audio -no-boot-anim \
    -gpu swiftshader -cores 2 >build/emulator.log 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true' EXIT
deadline=$((SECONDS + 240))
until timeout 6 adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; do
    if ! kill -0 "$emulator_pid" 2>/dev/null || (( SECONDS >= deadline )); then
        tail -100 build/emulator.log
        exit 1
    fi
    sleep 2
done
adb shell input keyevent 82
adb install "release/Zapret-Plus-$(python3 scripts/version.py).apk"
adb shell am start -W -n local.zm.plus/.Main
sleep 3
adb shell pidof local.zm.plus || { adb logcat -d -b crash; exit 1; }
python3 - <<'PY'
import re, subprocess as sp, xml.etree.ElementTree as ET
def find(text):
    for _ in range(3):
        sp.run(["adb","shell","uiautomator","dump","/data/local/tmp/screen.xml"],check=True,timeout=15)
        screen=ET.fromstring(sp.check_output(["adb","exec-out","cat","/data/local/tmp/screen.xml"]))
        for node in screen.iter("node"):
            if node.get("text")==text:
                return node
    raise AssertionError(text)
button=find("Подобрать стратегии")
x,y,right,bottom=map(int,re.findall(r"\d+",button.get("bounds")))
sp.run(["adb","shell","input","tap",str((x+right)//2),str((y+bottom)//2)],check=True)
find("Автоподбор для текущей сети")
sp.run(["adb","shell","input","keyevent","BACK"],check=True)
print("Strategy selection confirmation opened and dismissed")
PY

# Test the JNI entry points with a socket pair without requesting a system VPN.
mkdir -p build/smoke
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$ANDROID_HOME/build-tools/36.0.0/core-lambda-stubs.jar:$jar" \
    -cp build/classes -d build/smoke tests/Smoke.java
d8 --min-api 29 --lib "$jar" --output build/smoke.jar \
    build/smoke/local/zm/plus/Smoke.class build/classes/local/zm/plus/Profiles.class \
    build/classes/local/zm/plus/LocalProxy*.class \
    build/classes/hev/htproxy/TProxyService.class
adb push build/smoke.jar build/lib/x86_64/libhev-socks5-tunnel.so assets/*.txt /data/local/tmp/
adb push build/lib/x86_64/libtpws.so /data/local/tmp/testtpws
adb shell chmod 755 /data/local/tmp/testtpws
timeout 75 adb shell 'cd /data/local/tmp && CLASSPATH=/data/local/tmp/smoke.jar app_process -Djava.library.path=/data/local/tmp /system/bin local.zm.plus.Smoke'
timeout 150 python3 tests/android_tpws.py
