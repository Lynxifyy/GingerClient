#!/usr/bin/env python3
"""Inventory a Roblox APK/XAPK without installing or modifying it.

Roblox is not redistributable, so this tool never copies binaries into the
repository. It reads an APK you already own (base APK, split APK, or XAPK),
lists every native library per ABI, parses each ELF's SONAME/NEEDED entries and
JNI exports, and flags libraries the app loads at runtime but the bundle does
not contain (Play Feature Delivery splits).

Usage:
    python3 scripts/roblox_apk.py Roblox.xapk --json out.json --md out.md

Requires only the Python standard library. `aapt2` (Android build-tools) is
used for package metadata when available; everything else is parsed here.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile
from dataclasses import dataclass, field, asdict
from pathlib import Path

# --------------------------------------------------------------------------- ELF


class ElfError(Exception):
    pass


@dataclass
class ElfInfo:
    abi: str
    name: str
    size: int
    sha256: str
    elf_class: int
    machine: int
    soname: str | None = None
    needed: list[str] = field(default_factory=list)
    jni_exports: int = 0
    lua_exports: int = 0
    exported_symbols: int = 0
    has_jni_onload: bool = False

    @property
    def machine_name(self) -> str:
        return {40: "ARM", 183: "AArch64", 3: "x86", 62: "x86_64"}.get(self.machine, str(self.machine))

    @property
    def bits(self) -> int:
        return 32 if self.elf_class == 1 else 64


def _read_cstr(data: bytes, off: int) -> str:
    end = data.find(b"\x00", off)
    if end < 0:
        end = len(data)
    return data[off:end].decode("utf-8", "replace")


def _parse_elf(path: Path, abi: str) -> ElfInfo:
    data = path.read_bytes()
    if len(data) < 52 or data[:4] != b"\x7fELF":
        raise ElfError(f"{path.name}: not an ELF file")
    ei_class, ei_data = data[4], data[5]
    if ei_data != 1:
        raise ElfError(f"{path.name}: big-endian ELF is not supported")
    is64 = ei_class == 2
    e = struct.unpack_from("<HHI", data, 16) if not is64 else struct.unpack_from("<HHI", data, 16)
    machine = e[1]
    # Header offsets
    if is64:
        (e_shoff,) = struct.unpack_from("<Q", data, 0x28)
        e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHH", data, 0x3A)
    else:
        (e_shoff,) = struct.unpack_from("<I", data, 0x20)
        e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHH", data, 0x2E)

    sections: list[dict] = []
    if e_shoff and e_shnum:
        for i in range(e_shnum):
            base = e_shoff + i * e_shentsize
            if base + (64 if is64 else 40) > len(data):
                break
            if is64:
                name, typ, flags, addr, off, size, link, info, align, entsize = struct.unpack_from(
                    "<IIQQQQIIQQ", data, base
                )
            else:
                name, typ, flags, addr, off, size, link, info, align, entsize = struct.unpack_from(
                    "<IIIIIIIIII", data, base
                )
            sections.append(
                dict(name_off=name, type=typ, addr=addr, off=off, size=size, link=link, entsize=entsize)
            )
        shstr = sections[e_shstrndx] if e_shstrndx < len(sections) else None
        if shstr:
            strtab = data[shstr["off"] : shstr["off"] + shstr["size"]]
            for s in sections:
                s["name"] = _read_cstr(strtab, s["name_off"])
        else:
            for s in sections:
                s["name"] = ""

    by_name = {s.get("name"): s for s in sections}
    dynstr = b""
    if ".dynstr" in by_name:
        s = by_name[".dynstr"]
        dynstr = data[s["off"] : s["off"] + s["size"]]

    needed: list[str] = []
    soname: str | None = None
    dyn = by_name.get(".dynamic")
    if dyn and dynstr:
        ent = 8 if not is64 else 16
        for off in range(dyn["off"], dyn["off"] + dyn["size"], ent):
            if off + ent > len(data):
                break
            if is64:
                tag, val = struct.unpack_from("<qQ", data, off)
            else:
                tag, val = struct.unpack_from("<iI", data, off)
            if tag == 0:
                break
            if tag == 1:
                needed.append(_read_cstr(dynstr, val))
            elif tag == 14:
                soname = _read_cstr(dynstr, val)

    jni = lua = total = 0
    onload = False
    dynsym = by_name.get(".dynsym")
    if dynsym and dynstr and dynsym["entsize"]:
        count = dynsym["size"] // dynsym["entsize"]
        for i in range(count):
            off = dynsym["off"] + i * dynsym["entsize"]
            if is64:
                name_off = struct.unpack_from("<I", data, off)[0]
            else:
                name_off = struct.unpack_from("<I", data, off)[0]
            name = _read_cstr(dynstr, name_off)
            if not name:
                continue
            total += 1
            if name.startswith("Java_"):
                jni += 1
            if name == "JNI_OnLoad":
                onload = True
            low = name.lower()
            if not low.startswith("java_") and low.startswith(("lua_", "luau_", "lual_", "luad_")):
                lua += 1

    return ElfInfo(
        abi=abi,
        name=path.name,
        size=len(data),
        sha256=hashlib.sha256(data).hexdigest(),
        elf_class=ei_class,
        machine=machine,
        soname=soname,
        needed=needed,
        jni_exports=jni,
        lua_exports=lua,
        exported_symbols=total,
        has_jni_onload=onload,
    )


# --------------------------------------------------------------------------- APK


def aapt_badging(apk: Path) -> dict[str, str]:
    aapt = shutil.which("aapt2") or shutil.which("aapt")
    if not aapt:
        return {}
    try:
        out = subprocess.run(
            [aapt, "dump", "badging", str(apk)], capture_output=True, text=True, timeout=120
        ).stdout
    except Exception:
        return {}
    fields: dict[str, str] = {}
    for line in out.splitlines():
        if line.startswith("package:"):
            for part in line[len("package:") :].split():
                if "=" in part:
                    k, v = part.split("=", 1)
                    fields[k] = v.strip("'")
        elif line.startswith(("sdkVersion:", "targetSdkVersion:", "launchable-activity:", "native-code:")):
            k, _, v = line.partition(":")
            fields[k] = v.strip()
    return fields


def launch_component(apk: Path) -> str | None:
    """Resolve the MAIN/LAUNCHER component, including activity-alias entries."""
    aapt = shutil.which("aapt2") or shutil.which("aapt")
    if not aapt:
        return None
    try:
        out = subprocess.run(
            [aapt, "dump", "xmltree", "--file", "AndroidManifest.xml", str(apk)],
            capture_output=True, text=True, timeout=120,
        ).stdout
    except Exception:
        return None
    lines = out.splitlines()
    for i, line in enumerate(lines):
        if "android.intent.action.MAIN" not in line:
            continue
        window = "\n".join(lines[i : i + 8])
        if "android.intent.category.LAUNCHER" not in window:
            continue
        indent = len(line) - len(line.lstrip())
        for j in range(i - 1, -1, -1):
            prev = lines[j]
            prev_indent = len(prev) - len(prev.lstrip())
            if prev_indent >= indent:
                continue
            if not prev.strip().startswith("E: activity"):
                continue
            name = target = None
            for k in range(j + 1, i):
                attr = lines[k].strip()
                if not attr.startswith("A:"):
                    continue
                m = re.search(r'="([^"]+)"', attr)
                if not m:
                    continue
                if "android:name" in attr and name is None:
                    name = m.group(1)
                elif "android:targetActivity" in attr:
                    target = m.group(1)
            if name:
                return f"{name}/{target}" if target else name
    return None


def native_code_from_manifest(apk: Path) -> str:
    aapt = shutil.which("aapt2") or shutil.which("aapt")
    if not aapt:
        return ""
    try:
        return subprocess.run(
            [aapt, "dump", "badging", str(apk)], capture_output=True, text=True, timeout=120
        ).stdout
    except Exception:
        return ""


# Play ships a base APK plus `config.<abi>`/`config.<density>` splits; the Amazon
# Appstore (Fire tablet) build ships one universal APK with `lib/<abi>/` inside it.
PLAY_INSTALLER = "com.android.vending"
AMAZON_INSTALLERS = {"com.amazon.venezia", "com.amazon.aws.device", "com.amazon.appstore"}


def apk_layout(apks: list[Path]) -> str:
    """`split` when config APKs carry the native tree, `universal` when the base APK does."""
    if any(p.name.startswith(("config.", "split_config.")) for p in apks):
        return "split"
    return "universal"


def apk_flavor(layout: str, package: str | None) -> str:
    """Distribution hint. Installer data is not in the APK, so layout is the signal."""
    if layout == "split":
        return "play"
    if package in (None, "com.roblox.client"):
        return "universal (Amazon Appstore / Fire tablet or sideloaded)"
    return "universal"


def collect_apks(root: Path) -> list[Path]:
    if root.is_file() and root.suffix.lower() in (".apk",):
        return [root]
    return sorted(root.rglob("*.apk"))


def _is_apk(path: Path) -> bool:
    """An APK has AndroidManifest.xml at the archive root; a bundle wraps APKs."""
    with zipfile.ZipFile(path) as z:
        return "AndroidManifest.xml" in z.namelist()


def analyze(root: Path) -> dict:
    tmp = None
    if root.is_file() and root.suffix.lower() in (".xapk", ".apks", ".zip"):
        if _is_apk(root):
            # A single APK that happens to be named .zip (common when downloading one).
            tmp = Path(tempfile.mkdtemp(prefix="ginger-apk-"))
            single = tmp / (root.stem + ".apk")
            shutil.copyfile(root, single)
            apks = [single]
        else:
            tmp = Path(tempfile.mkdtemp(prefix="ginger-apk-"))
            with zipfile.ZipFile(root) as z:
                z.extractall(tmp)
            apks = collect_apks(tmp)
        bundle = root.name
    else:
        apks = collect_apks(root if root.is_dir() else root.parent)
        bundle = root.name

    base = next((p for p in apks if p.name == "com.roblox.client.apk"), None)
    if base is None:
        base = next((p for p in apks if "config." not in p.name), apks[0] if apks else None)
    meta = aapt_badging(base) if base else {}

    libs: list[ElfInfo] = []
    splits: list[dict] = []
    loaded_by_dex: set[str] = set()
    for apk in apks:
        with zipfile.ZipFile(apk) as z:
            names = z.namelist()
            so = [n for n in names if n.startswith("lib/") and n.endswith(".so")]
            splits.append({"file": apk.name, "entries": len(names), "native_libs": len(so)})
            if apk.suffix == ".apk" and apk.name.startswith("config."):
                pass
            for n in names:
                if n.endswith(".dex"):
                    data = z.read(n)
                    for token in (b"libroblox.so", b"librobloxwebrtc.so", b"libtrampoline.so",
                                  b"libbacktrace-native.so"):
                        if token in data:
                            loaded_by_dex.add(token.decode())
        for n in so:
            abi = n.split("/")[1]
            out = Path(tempfile.mkdtemp(prefix="ginger-lib-")) / Path(n).name
            with zipfile.ZipFile(apk) as z:
                out.write_bytes(z.read(n))
            try:
                libs.append(_parse_elf(out, abi))
            finally:
                out.unlink(missing_ok=True)
                out.parent.rmdir()

    launcher = meta.get("launchable-activity") or (launch_component(base) if base else None)

    if tmp:
        shutil.rmtree(tmp, ignore_errors=True)

    present = {l.name for l in libs}
    missing = sorted(n for n in loaded_by_dex if n not in present)
    layout = apk_layout(apks)
    return {
        "bundle": bundle,
        "layout": layout,
        "flavor": apk_flavor(layout, meta.get("name")),
        "abis": sorted({l.abi for l in libs}),
        "package": meta.get("name"),
        "version_name": meta.get("versionName"),
        "version_code": meta.get("versionCode"),
        "min_sdk": meta.get("sdkVersion", "").strip("'"),
        "target_sdk": meta.get("targetSdkVersion", "").strip("'"),
        "launchable_activity": launcher,
        "splits": splits,
        "libs": [asdict(l) | {"machine_name": l.machine_name, "bits": l.bits} for l in libs],
        "dex_loads": sorted(loaded_by_dex),
        "missing_runtime_libs": missing,
    }


def render_markdown(r: dict) -> str:
    lines = [
        "# Roblox APK inventory",
        "",
        f"- Bundle: `{r['bundle']}`",
        f"- Package: `{r['package']}` {r['version_name']} (versionCode {r['version_code']})",
        f"- Layout: **{r['layout']}** ({r['flavor']}) · ABIs: {', '.join(r['abis']) or 'none'}",
        f"- minSdk {r['min_sdk']} / targetSdk {r['target_sdk']}",
        f"- Launcher: `{r['launchable_activity']}`",
        "",
        "## Splits",
        "",
        "| APK | entries | native libs |",
        "|---|---:|---:|",
    ]
    for s in r["splits"]:
        lines.append(f"| `{s['file']}` | {s['entries']} | {s['native_libs']} |")
    lines += ["", "## Native libraries", "", "| ABI | Library | Size | SONAME | NEEDED | JNI exports | Lua exports |", "|---|---|---:|---|---|---:|---:|"]
    for l in sorted(r["libs"], key=lambda x: (x["abi"], x["name"])):
        need = ", ".join(l["needed"]) or "-"
        lines.append(
            f"| {l['abi']} | `{l['name']}` | {l['size'] / 1e6:.2f} MB | `{l['soname'] or '-'}` | {need} | {l['jni_exports']} | {l['lua_exports']} |"
        )
    lines += ["", "## Runtime libraries referenced by DEX", ""]
    lines += [f"- `{n}`" for n in r["dex_loads"]]
    if r["missing_runtime_libs"]:
        lines += ["", "### Not in this bundle (Play Feature Delivery / optional)", ""]
        lines += [f"- `{n}`" for n in r["missing_runtime_libs"]]
    lines.append("")
    return "\n".join(lines)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("apk", type=Path, help="Roblox APK, split APK directory, or XAPK")
    ap.add_argument("--json", type=Path, help="write the raw inventory as JSON")
    ap.add_argument("--md", type=Path, help="write a markdown report")
    args = ap.parse_args()
    if not args.apk.exists():
        ap.error(f"{args.apk} does not exist")
    report = analyze(args.apk)
    text = render_markdown(report)
    if args.json:
        args.json.write_text(json.dumps(report, indent=2))
    if args.md:
        args.md.write_text(text)
    print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
