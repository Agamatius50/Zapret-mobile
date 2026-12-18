#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp -R native/hev "$tmp/"
h="$tmp/hev"
python3 scripts/udp_data.py "$tmp/udp-data.h"
gcc -Wall -Werror -I"$tmp" -I"$h/src" tests/udp_profile.c -o "$tmp/udp-profile"
"$tmp/udp-profile"
echo 'UDP filters, private ranges and both sample payloads passed'
make -C "$h" -j4 shared REV_ID=74a76b9 CFLAGS="-DZM_TEST_UDP -I$tmp"
export LD_LIBRARY_PATH=$h/third-part/hev-task-system/bin:$h/third-part/lwip/bin:$h/third-part/yaml/bin
python3 tests/tunnel.py "$h/bin/libhev-socks5-tunnel.so"
python3 tests/udp443.py "$h/bin/libhev-socks5-tunnel.so"
