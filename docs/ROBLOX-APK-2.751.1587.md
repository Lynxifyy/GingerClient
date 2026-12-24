# Roblox 2.751.1587 (armeabi-v7a) — what is in the APK

Source: `Lynxifyy/Roblox-Apks-for-research` release `V1`
(`com.roblox.client_2.751.1587-25428_minAPI26.armeabi-v7a.nodpi._apkmirror.com.apk`,
141,058,444 bytes).

## Native libraries

The bundle is a **single-ABI (32-bit ARM) build**; there is no arm64-v8a or x86_64 split.

| library | size |
| --- | --- |
| `libroblox.so` | 78,221,940 |
| `libbacktrace-native.so` | 4,306,848 |
| `libbarhopper_v3.so` | 3,244,440 |
| `libzstd-jni-1.5.7-6.so` | 478,512 |
| `libimage_processing_util_jni.so` | 24,448 |
| `libdatastore_shared_counter.so` | 4,416 |
| `libtrampoline.so` | 3,664 |
| `libsurface_util_jni.so` | 3,460 |

`libroblox.so` is the engine: `ET_DYN`, `EM_ARM`, `.text` at `0xf083c0`
(58.7 MB), `.rodata` at `0x1d5000` (10.0 MB), `.rel.dyn` as `ANDROID_REL`
(APS2-packed, 300,959 bytes), `.rel.plt` (4,512 bytes), `.plt` present,
1,181 exported functions — none of them Luau.

## Why the in-game VM still cannot be anchored here

The scanner finds Luau by the literals its undump formats. In this build:

* `"%s: bytecode version mismatch (expected [%d..%d], got %d)"` is at `0x497a02`
  and appears **once** in the file;
* `"attempt to call missing method '%s' of %s"` is at `0x45b62c`, once;
* `"%s: bytecode types version mismatch..."` is **absent** (newer Luau than the
  0.663 we vendor, which is why that check is gone);
* and neither string is referenced *by address anywhere*: no 32-bit word in
  `.text`, `.data.rel.ro` or `.got` holds their vaddrs, and no `movw`/`movt`
  pair in `.text` composes them (6,421 `movw` and 7,810 `movt` sites checked).

So the format strings survive as data but the code that used them does not
reference them directly — the same result as 2.748's x86_64 library. String-xref
anchoring is not viable for current Roblox builds; a per-build offset table or a
structural signature (VM dispatch table, `setjmp` chain) is required.

## ARMv7 is also new work

Everything in `src/inject` currently speaks x86-64 and AArch64 only: the
relocator has no Thumb-2 path, and the scanner has no ARM/Thumb decoder (BL/BLX
call edges, literal-pool loads, `.ARM.exidx` function index). Running chunks
inside *this* APK therefore needs ARMv7 support end to end, on top of an anchor
that this build does not expose.
