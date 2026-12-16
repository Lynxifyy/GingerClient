#!/usr/bin/env bash
# Build the debug APK. Requires JDK 17, Android SDK 34, NDK 26.1, cargo-ndk.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

: "${ANDROID_HOME:?set ANDROID_HOME to your Android SDK}"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17}"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties

if ! command -v cargo-ndk >/dev/null 2>&1; then
    echo "[ginger] warning: cargo-ndk missing; the APK will not include the Rust preloader" >&2
fi

./gradlew :app:assembleDebug "$@"
echo "[ginger] APK: $ROOT/app/build/outputs/apk/debug/app-debug.apk"
