#!/usr/bin/env bash
# Inventory a Roblox APK without committing its 300+ MB of native libraries.
#
# Usage: scripts/inspect-roblox-apk.sh /path/to/roblox.apk [output-dir]
# The APK is unpacked into output-dir (default: build/roblox-apk) and a
# summary is written to output-dir/inventory.txt.
set -euo pipefail

APK=${1:?usage: inspect-roblox-apk.sh /path/to/roblox.apk [output-dir]}
OUT=${2:-build/roblox-apk}
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/workspace/tools/android-sdk}}
AAPT=$(find "$SDK/build-tools" -name aapt2 -type f 2>/dev/null | sort -V | tail -1 || true)

rm -rf "$OUT"
mkdir -p "$OUT/extracted"
unzip -q "$APK" -d "$OUT/extracted"

{
    echo "source: $APK"
    echo "sha256: $(sha256sum "$APK" | awk '{print $1}')"
    echo "bytes:  $(stat -c %s "$APK")"
    echo
    if [ -n "$AAPT" ]; then
        "$AAPT" dump badging "$APK" | grep -E '^(package:|sdkVersion:|targetSdkVersion:|native-code:|application-label:)' || true
        echo
        echo "game activity / native library:"
        "$AAPT" dump xmltree --file AndroidManifest.xml "$APK" |
            grep -A8 'com.roblox.client.startup.MainGameActivity' | head -8 || true
        echo
    fi
    echo "native libraries:"
    find "$OUT/extracted/lib" -type f -name '*.so' -printf '%P\t%s\n' 2>/dev/null | sort || true
    echo
    echo "dex:"
    find "$OUT/extracted" -maxdepth 1 -name '*.dex' -printf '%f\t%s\n' | sort
    echo
    echo "top-level:"
    find "$OUT/extracted" -maxdepth 1 -mindepth 1 -printf '%f\n' | sort
} | tee "$OUT/inventory.txt"

echo
echo "Extracted to $OUT/extracted"
echo "Summary:      $OUT/inventory.txt"
