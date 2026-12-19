# Roblox APK analysis (2.750.2046)

What Ginger needs to know about the app it launches. This document records an
inventory of a real, current Roblox Android bundle. **No Roblox binaries are
committed to this repository** — they are proprietary and not redistributable.
Everything below is metadata produced by `scripts/roblox_apk.py` from a bundle
you supply yourself.

## Bundle examined

| Field | Value |
|---|---|
| Package | `com.roblox.client` |
| Version | 2.750.2046 (versionCode 25104) |
| minSdk / targetSdk | 26 / 36 |
| Format | XAPK (base APK + one ABI split) |
| ABI split examined | `armeabi-v7a` |
| Base APK | 2,225 entries, **0 native libraries** |
| ABI split | 13 entries, **8 native libraries** |

The base APK contains no `.so` files. A base APK installed on its own cannot
start the engine; Google Play installs the matching ABI split alongside it.
Ginger never does this — it launches the *installed* app, so Play has already
delivered the right split.

Launcher component resolved from the manifest (the MAIN/LAUNCHER filter lives
on an activity-alias):

```
com.roblox.client.startup.LauncherAliasMain
  └─ targetActivity: com.roblox.client.startup.ActivitySplash
```

## Native libraries (armeabi-v7a split)

| Library | Size | JNI exports | SONAME | NEEDED |
|---|---:|---:|---|---|
| `libroblox.so` | 75.00 MB | 597 | `libroblox.so` | libandroid, liblog, libOpenMAXAL, libmediandk, libGLESv2, libEGL, libOpenSLES, libdl, libm, libc |
| `libbacktrace-native.so` | 4.31 MB | 10 | `libbacktrace-native.so` | liblog, libz, libdl, libm, libc |
| `libzstd-jni-1.5.7-6.so` | 0.48 MB | 148 | `libzstd-jni-1.5.7-6.so` | libm, libdl, libc |
| `librenderscript-toolkit.so` | 0.25 MB | 4 | `librenderscript-toolkit.so` | libjnigraphics, liblog, libdl, libm, libc |
| `libimage_processing_util_jni.so` | 24 KB | 8 | `libimage_processing_util_jni.so` | liblog, libandroid, libjnigraphics, libm, libdl, libc |
| `libsurface_util_jni.so` | 3.4 KB | 1 | `libsurface_util_jni.so` | libandroid, libm, libdl, libc |
| `libdatastore_shared_counter.so` | 4.4 KB | 4 | `libdatastore_shared_counter.so` | libm, libdl, libc |
| `libtrampoline.so` | 3.7 KB | 0 | — (PIE) | liblog, libdl, libc |

SHA-256 of the armeabi-v7a `libroblox.so` in this bundle:

```
fbdc42a4bfbaa612ae65ea149ad7d203a3965077cbd7898875caa8a014fb3da8
```

`libroblox.so` is the game engine. Its ELF facts matter more than its size:

- **597 `Java_*` exports.** The Java app drives the engine through JNI
  (`NativeGLInterface`, `NativeSettingsInterface`, `NativeInputInterface`,
  `ActivityLifecycleCallbacks`, and the protocol proxy classes).
- **`JNI_OnLoad` is exported.** Loading the library registers the engine.
- **No `ANativeActivity_onCreate` / `android_main`.** It is not a NativeActivity;
  the Kotlin/Java shell owns the activity and the GL surface.
- **No exported Luau symbols.** `lua_*`, `luau_*`, `luaL_*` are absent from the
  dynamic symbol table. Luau is statically linked and hidden. `strings` still
  finds engine-internal markers such as `lua_vm_init`, `Luau_GC`,
  `lua_exception: runtime error`, `fpsCap`, `SetFrameRate`, and
  `eglSwapInterval`, which confirms the runtime and the frame-rate levers exist
  inside the library.
- **9,416 bytes of `.init_array`.** Many static constructors run at load time.

## Libraries referenced by DEX but not in this bundle

The DEX loads four libraries by name:

```
libroblox.so
libbacktrace-native.so
libtrampoline.so
librobloxwebrtc.so      <- not present in this split
```

`librobloxwebrtc.so` is delivered separately (Play Feature Delivery or a voice
feature module). Roblox can start without it; voice chat may request it later.
The arm64-v8a split follows the same shape with 64-bit builds and a larger
`libroblox.so`.

## What this means for Ginger

### Embedded launch needs none of these files

`docs/EMBEDDED_LAUNCH.md` runs Roblox on a `VirtualDisplay` through a Shizuku
shell service. Roblox stays installed and unmodified; Android loads its own
splits in its own process. Ginger does not copy, patch, or bundle
`libroblox.so`, so there is nothing to extract for this path.

### In-process hosting is a different, much larger problem

To run the engine inside Ginger's process (VirtualApp-style), all of the
following would be required, and none of it is shippable:

1. Every library above for the device ABI, including the optional WebRTC split.
2. Roblox's Java runtime (`classes*.dex`) and its resource/asset tree, because
   the engine expects the app's JNI classes and lifecycle callbacks.
3. A signature/offset resolver for Luau internals, since no `lua_*` symbol is
   exported. `lua_vm_init` and `Luau_GC` are strings, not symbols.
4. Redistribution of proprietary binaries, which is not permitted.

Ginger therefore treats Roblox as a black-box app it can host on a display, not
as a library it links.

### The preloader's Luau VM is independent

`native/ginger_preloader` embeds its own Luau VM (via `mlua`) to run Ginger's
performance modules. It does not use, link, or require `libroblox.so`. That is
why the Rust tests run with no Roblox install and no device.

## Reproducing the inventory

```bash
# Point this at an APK, a directory of split APKs, or an XAPK you obtained yourself.
python3 scripts/roblox_apk.py /path/to/Roblox.xapk --json inventory.json --md inventory.md
```

The script parses ELF headers, `.dynamic` (SONAME/NEEDED), `.dynsym`, and DEX
strings directly; `aapt2` is only used for package metadata and the launcher
alias when it is on `PATH`. It never writes into the repository.

## Honest limits

- The bundle analyzed here is the 32-bit ARM split. Exact hashes and sizes differ
  per version and per ABI; re-run the script against your bundle for current
  numbers.
- This is static analysis. It proves what is packaged and what the engine
  exports; it does not prove runtime behaviour on a specific device.
