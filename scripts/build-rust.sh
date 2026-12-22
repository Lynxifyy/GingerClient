#!/usr/bin/env bash
# Builds the Rust halves (libginger_preloader.so, libginger_studio.so) for the
# Android ABIs the app ships. The C++ half resolves it at runtime with dlopen, so a missing Rust lib
# degrades to "engine unavailable" instead of breaking the build.
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"
CRATE="$ROOT/native/ginger_preloader"
STUDIO="$ROOT/native/studio_core"
OUT="$ROOT/app/src/main/jniLibs"

if ! command -v cargo >/dev/null 2>&1; then
    for dir in "${CARGO_HOME:-$HOME/.cargo}/bin" /usr/local/cargo/bin /workspace/tools/cargo/bin; do
        if [ -x "$dir/cargo" ]; then
            PATH="$dir:$PATH"
            export PATH
            break
        fi
    done
fi
if [ -z "${ANDROID_NDK_HOME:-}" ]; then
    sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [ -n "$sdk" ] && [ -d "$sdk/ndk" ]; then
        ndk="$(ls -d "$sdk"/ndk/* 2>/dev/null | sort -V | tail -1)"
        if [ -n "$ndk" ]; then
            ANDROID_NDK_HOME="$ndk"
            ANDROID_NDK_ROOT="$ndk"
            export ANDROID_NDK_HOME ANDROID_NDK_ROOT
        fi
    fi
fi
if ! command -v cargo >/dev/null 2>&1; then
    echo "[ginger] cargo not found; skipping Rust preloader build"
    exit 0
fi
if ! cargo ndk --version >/dev/null 2>&1; then
    echo "[ginger] cargo-ndk not found; skipping Rust preloader build"
    echo "[ginger] install with: cargo install cargo-ndk"
    exit 0
fi

mkdir -p "$OUT"
cd "$CRATE"
echo "[ginger] building libginger_preloader.so for arm64-v8a, armeabi-v7a, x86_64"
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o "$OUT" build --release
echo "[ginger] Rust preloader written to $OUT"

if [ -f "$STUDIO/Cargo.toml" ]; then
    echo "[ginger] building libginger_studio.so for arm64-v8a, armeabi-v7a, x86_64"
    cd "$STUDIO"
    cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o "$OUT" build --release
    echo "[ginger] Rust Studio core written to $OUT"
fi
