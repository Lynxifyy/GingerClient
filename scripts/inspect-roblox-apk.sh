#!/usr/bin/env bash
# Inventory a Roblox APK/XAPK without installing it. Prints the base APK,
# every ABI split, each .so with its DT_NEEDED list, and the launcher classes.
#
#   scripts/inspect-roblox-apk.sh ~/Downloads/roblox.xapk [outdir]
#
# The APK is never copied into the repository.
set -euo pipefail

SRC="${1:?usage: inspect-roblox-apk.sh <roblox.apk|roblox.xapk> [outdir]}"
OUT="${2:-build/roblox-inspect}"
mkdir -p "$OUT"

READELF=""
for c in "${ANDROID_NDK_HOME:-}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" \
         "$(command -v llvm-readelf || true)" "$(command -v readelf || true)"; do
    [ -n "$c" ] && [ -x "$c" ] && READELF="$c" && break
done

AAPT=""
for c in "${ANDROID_HOME:-}/build-tools/34.0.0/aapt2" "${ANDROID_HOME:-}/build-tools/35.0.0/aapt2" \
         "$(command -v aapt2 || true)"; do
    [ -n "$c" ] && [ -x "$c" ] && AAPT="$c" && break
done

echo "[inspect] source: $SRC"
python3 - "$SRC" "$OUT" <<'PY'
import os, sys, zipfile, collections
src, out = sys.argv[1], sys.argv[2]
if not zipfile.is_zipfile(src):
    sys.exit("not a zip/apk: " + src)
z = zipfile.ZipFile(src)
names = z.namelist()
apks = [n for n in names if n.endswith(".apk")]
base = next((n for n in apks if n.endswith("com.roblox.client.apk")), None)
print("entries:", len(names))
print("apk members:", apks or ["(base apk itself)"])
if base:
    z.extract(base, out)
    for n in apks:
        if n != base:
            z.extract(n, out)
print("base:", os.path.join(out, base) if base else src)
for n in apks:
    if n == base:
        continue
    sub = zipfile.ZipFile(os.path.join(out, n))
    libs = [(m, sub.getinfo(m).file_size) for m in sub.namelist() if m.endswith(".so")]
    print("\n== split", n, "==")
    for m, size in sorted(libs):
        print(f"{size:>12}  {m}")
        sub.extract(m, os.path.join(out, "native", os.path.basename(n)))
    sub.close()
with open(os.path.join(out, "base.txt"), "w") as f:
    for n in names:
        f.write(n + "\n")
print("\n== top-level ==")
for k, v in collections.Counter(n.split("/")[0] for n in names).most_common(20):
    print(f"{v:>6}  {k}")
print("\nbase entries written to", os.path.join(out, "base.txt"))
PY

BASE_APK="$OUT/com.roblox.client.apk"
[ -f "$BASE_APK" ] || BASE_APK="$SRC"

if [ -n "$AAPT" ]; then
    "$AAPT" dump xmltree "$BASE_APK" --file AndroidManifest.xml > "$OUT/manifest.txt" 2>/dev/null || true
    echo
    echo "== manifest =="
    grep -E 'versionName|versionCode|minSdkVersion|targetSdkVersion|android:name\(.*\)="com\.roblox\.client\.(RobloxApplication|startup\.(ActivitySplash|MainGameActivity|LauncherAlias))"|android:value\(.*\)="roblox"' "$OUT/manifest.txt" | sed 's/^ *//' | head -30
fi

if [ -n "$READELF" ]; then
    echo
    echo "== ELF dependencies =="
    find "$OUT" -name '*.so' -type f | sort | while read -r so; do
        echo "--- $(basename "$so")"
        "$READELF" -d "$so" 2>/dev/null | grep -E 'NEEDED|SONAME' || true
        printf 'Java_* exports: '
        "$READELF" --dyn-syms "$so" 2>/dev/null | grep -c ' Java_' || true
        printf 'JNI_OnLoad: '
        "$READELF" --dyn-syms "$so" 2>/dev/null | grep -c 'JNI_OnLoad' || true
    done
else
    echo "[inspect] no readelf found; set ANDROID_NDK_HOME"
fi
echo
echo "[inspect] report dir: $OUT"
