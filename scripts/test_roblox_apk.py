#!/usr/bin/env python3
"""Tests for scripts/roblox_apk.py against both Roblox distributions.

Play ships a base APK plus `config.<abi>` splits; the Amazon Appstore (Fire tablet)
build ships one universal APK with `lib/<abi>/` inside it. Both must analyse to the
same native inventory. The fixtures are real APK/ELF files built here, not mocks.
"""
from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import roblox_apk  # noqa: E402

LIBS = ("libroblox.so", "libbacktrace-native.so", "libzstd-jni-1.5.7-6.so")
MANIFEST = b"\x03\x00\x08\x00" + b"\x00" * 60


def build_so(path: Path, name: str) -> None:
    src = path.with_suffix(".c")
    src.write_text("int ginger_probe(void) { return 7; }\n")
    subprocess.run(
        ["cc", "-shared", "-fPIC", "-O1", f"-Wl,-soname,{name}", str(src), "-o", str(path)],
        check=True,
    )
    src.unlink()


def write_apk(path: Path, libs: dict[str, bytes], with_manifest: bool = True) -> None:
    with zipfile.ZipFile(path, "w") as z:
        if with_manifest:
            z.writestr("AndroidManifest.xml", MANIFEST)
        z.writestr("classes.dex", b"dex\n035\x00" + b"libroblox.so")
        for entry, blob in libs.items():
            z.writestr(entry, blob)


class ApkLayoutTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="ginger-apk-test-"))
        self.libs: dict[str, bytes] = {}
        for name in LIBS:
            so = self.tmp / name
            build_so(so, name)
            self.libs[f"lib/armeabi-v7a/{name}"] = so.read_bytes()
            so.unlink()

    def tearDown(self) -> None:
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_universal_apk_keeps_its_native_tree(self) -> None:
        apk = self.tmp / "com.roblox.client.apk"
        write_apk(apk, self.libs)
        report = roblox_apk.analyze(apk)
        self.assertEqual(report["layout"], "universal")
        self.assertIn("universal", report["flavor"])
        self.assertEqual(report["abis"], ["armeabi-v7a"])
        self.assertEqual(sorted(l["name"] for l in report["libs"]), sorted(LIBS))

    def test_split_set_is_detected_and_merged(self) -> None:
        bundle = self.tmp / "split-bundle"
        bundle.mkdir()
        write_apk(bundle / "com.roblox.client.apk", {})
        write_apk(bundle / "split_config.armeabi_v7a.apk", self.libs)
        report = roblox_apk.analyze(bundle)
        self.assertEqual(report["layout"], "split")
        self.assertEqual(report["flavor"], "play")
        self.assertEqual(report["abis"], ["armeabi-v7a"])
        self.assertEqual(sorted(l["name"] for l in report["libs"]), sorted(LIBS))

    def test_single_apk_named_zip_is_not_treated_as_a_bundle(self) -> None:
        apk = self.tmp / "roblox.zip"
        write_apk(apk, self.libs)
        report = roblox_apk.analyze(apk)
        self.assertEqual(report["layout"], "universal")
        self.assertEqual(len(report["libs"]), len(LIBS))

    def test_missing_runtime_library_is_reported(self) -> None:
        apk = self.tmp / "com.roblox.client.apk"
        partial = {k: v for k, v in self.libs.items() if "libroblox.so" not in k}
        write_apk(apk, partial)
        report = roblox_apk.analyze(apk)
        self.assertIn("libroblox.so", report["missing_runtime_libs"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
