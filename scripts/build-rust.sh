#!/usr/bin/env bash
# Builds the Rust half (libginger_preloader.so) for the Android ABIs the app
# ships. The C++ half resolves it at runtime with dlopen, so a missing Rust lib
# degrades to "engine unavailable" instead of breaking the build.
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"
CRATE="$ROOT/native/ginger_preloader"
OUT="$ROOT/app/src/main/jniLibs"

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
echo "[ginger] building libginger_preloader.so for arm64-v8a, armeabi-v7a"
cargo ndk -t arm64-v8a -t armeabi-v7a -o "$OUT" build --release
echo "[ginger] Rust preloader written to $OUT"
