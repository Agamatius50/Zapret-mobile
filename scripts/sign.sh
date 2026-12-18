#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${KS:?Set KS to PKCS12 path}" "${KSPASS:?Set KSPASS to signing password}"
export PATH="$ANDROID_HOME/build-tools/36.0.0:$JAVA_HOME/bin:$PATH"
mkdir -p release
apk="Zapret-Plus-$(python3 scripts/version.py).apk"
apksigner sign --ks "$KS" --ks-pass env:KSPASS --v4-signing-enabled false \
    --out "release/$apk" build/aligned.apk
apksigner verify --verbose --print-certs "release/$apk"
zipalign -c -P 16 4 "release/$apk"
(cd release && sha256sum "$apk" > "$apk.sha256")
