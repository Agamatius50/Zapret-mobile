#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp -R native/hev "$tmp/"
h="$tmp/hev"
make -C "$h" -j4 shared REV_ID=74a76b9
export LD_LIBRARY_PATH=$h/third-part/hev-task-system/bin:$h/third-part/lwip/bin:$h/third-part/yaml/bin
python3 tests/tunnel.py "$h/bin/libhev-socks5-tunnel.so"
python3 tests/udp443.py "$h/bin/libhev-socks5-tunnel.so"
