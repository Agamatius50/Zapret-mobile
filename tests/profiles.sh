#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
mkdir -p build/headers/sys
# Linux libc exports these system calls. Use the kernel header on minimal hosts.
printf '#include <linux/capability.h>\nint capget(cap_user_header_t, cap_user_data_t);\nint capset(cap_user_header_t, const cap_user_data_t);\n' > build/headers/sys/capability.h
gcc -O2 -Ibuild/headers tests/check_profiles.c $(find native/tpws -maxdepth 1 -name '*.c' ! -name tpws.c) -o build/check_profiles -lz -pthread
mkdir -p build/profiles
javac -d build/profiles src/local/zm/plus/Profiles.java tests/PrintArgs.java
python3 tests/profiles.py
python3 tests/tls_session.py
