#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
NDK=${NDK:-$ANDROID_HOME/ndk/28.2.13676358}
out="$PWD/build"
mkdir -p "$out"
python3 scripts/udp_data.py "$out/udp-data.h"
rm -rf "$out/lib"
abis=${ABIS:-"arm64-v8a armeabi-v7a x86_64"}
"$NDK/ndk-build" -C native/hev -j5 NDK_PROJECT_PATH=. APP_BUILD_SCRIPT=Android.mk NDK_APPLICATION_MK=Application.mk APP_ABI="$abis" APP_MODULES=hev-socks5-tunnel NDK_OUT="$out/obj" NDK_LIBS_OUT="$out/lib" REV_ID=74a76b9
for a in $abis; do
 case "$a" in
 arm64-v8a) cpu=aarch64;;
 armeabi-v7a) cpu=armv7a;;
 x86_64) cpu=x86_64;;
 *) echo "Unsupported ABI: $a" >&2; exit 1;;
 esac
 if [ "$cpu" = armv7a ];then cpu=armv7a-linux-androideabi;else cpu=$cpu-linux-android;fi
 "$NDK"/toolchains/llvm/prebuilt/*/bin/"${cpu}29-clang" -O2 -fPIE -pie -s -Wl,-z,max-page-size=16384 -Wl,-z,relro,-z,now -fstack-protector-strong -D_FORTIFY_SOURCE=2 -DZAPRET_GH_HASH=5fa754d -DZAPRET_GH_VER=ZMobile -o "$out/lib/$a/libtpws.so" native/tpws/*.c native/tpws/andr/*.c -llog -lz
done
