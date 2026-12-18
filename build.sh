#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="$ANDROID_HOME/build-tools/36.0.0:$JAVA_HOME/bin:$PATH"
jar="$ANDROID_HOME/platforms/android-35/android.jar"
if [ "${SKIP_NATIVE:-0}" != 1 ]; then bash native.sh; fi
mkdir -p build
rm -rf build/classes build/dex build/extra
rm -f build/res.zip build/raw.apk build/aligned.apk
mkdir -p build/classes build/dex build/extra
aapt2 compile --dir res -o build/res.zip
aapt2 link -I "$jar" --manifest AndroidManifest.xml -A assets --java build/extra -o build/raw.apk build/res.zip
printf 'package local.zm.plus; final class BuildInfo { static final String VERSION = "%s"; }\n' \
    "$(python3 scripts/version.py)" > build/extra/BuildInfo.java
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$ANDROID_HOME/build-tools/36.0.0/core-lambda-stubs.jar:$jar" -d build/classes $(find src build/extra -name '*.java')
d8 --min-api 29 --lib "$jar" --output build/dex $(find build/classes -name '*.class')
(cd build && zip -q -j raw.apk dex/classes.dex && zip -q raw.apk lib/*/*.so)
zipalign -P 16 -f 4 build/raw.apk build/aligned.apk
if [[ ${UNSIGNED:-0} != 1 ]]; then bash scripts/sign.sh; fi
