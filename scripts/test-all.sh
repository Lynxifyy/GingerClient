#!/usr/bin/env bash
# Host test gate: Rust preloader + Rust Studio core + C++ core. No Android SDK or GPU required.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

echo "==> Rust preloader"
(cd "$ROOT/native/ginger_preloader" && cargo test)

echo "==> Rust Studio core"
(cd "$ROOT/native/studio_core" && cargo test)

echo "==> APK inventory (both Roblox distributions)"
python3 "$ROOT/scripts/test_roblox_apk.py"

echo "==> C++ core"
cmake -S "$ROOT/native/ginger_core" -B "$ROOT/native/ginger_core/build" -DGINGER_WITH_RUST=ON
cmake --build "$ROOT/native/ginger_core/build" -j"$(nproc)"
ctest --test-dir "$ROOT/native/ginger_core/build" --output-on-failure

echo "==> all host tests passed"
