#!/usr/bin/env bash
# Host-side syntax check for the JNI shim, which normally only compiles under
# the NDK. Catches typos and API drift without a full Android toolchain.
set -euo pipefail
cd "$(dirname "$0")/.."
cxx="${CXX:-g++}"
"$cxx" -std=c++20 -fsyntax-only -Wall -Wextra -Werror=return-type \
    -D__ANDROID__ \
    -Itests/jni_stub -Iinclude -Isrc \
    src/jni/bridge.cpp
echo "jni bridge: syntax ok"
