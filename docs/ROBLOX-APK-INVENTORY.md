# Roblox APK inventory (2.750.2046, versionCode 25104)

Downloaded on 2026-12-19 from APKPure as an XAPK. It is **not** committed to
this repository. The numbers below are from the real package, not from memory.
Reproduce the whole inventory with:

```bash
scripts/inspect-roblox-apk.sh ~/Downloads/roblox.xapk build/roblox-inspect
```

The script extracts the base and ABI splits, lists every `.so`, prints its
`DT_NEEDED`/`SONAME`, counts `Java_*` and `JNI_OnLoad`, and dumps the launcher
manifest entries. It never copies the APK into git.

## Package

| Field | Value |
|---|---|
| package | `com.roblox.client` |
| versionName | `2.750.2046` |
| versionCode | `25104` |
| minSdk | 26 |
| targetSdk | 36 |
| compileSdk | 36 |
| `extractNativeLibs` | `true` |
| application class | `com.roblox.client.RobloxApplication` |
| launcher alias | `com.roblox.client.startup.LauncherAliasMain` |
| launcher target | `com.roblox.client.startup.ActivitySplash` |
| game activity | `com.roblox.client.startup.MainGameActivity` |
| game activity lib | `android.app.lib_name = roblox` |
| game activity superclass | `com.google.androidgamesdk.GameActivity` |

## Base APK

`com.roblox.client.apk` is 103,210,402 bytes with 2,225 entries.

| Group | Entries |
|---|---|
| `res/` | 1,435 |
| `assets/` | 609 |
| `META-INF/` | 115 |
| `kotlin/` | 8 |
| `classes.dex` | 3,438,000 bytes |
| `classes2.dex` | 7,259,060 bytes |
| `classes3.dex` | 4,267,716 bytes |
| `AndroidManifest.xml` | 60,536 bytes |

The base APK contains **zero** `.so` files. `lib/` is not present. The native
engine is entirely in the ABI split.

Asset groups worth knowing:

| Path | Entries |
|---|---|
| `assets/content/textures` | 174 |
| `assets/content/fonts` | 118 |
| `assets/content/avatar` | 68 |
| `assets/ExtraContent/textures` | 62 |
| `assets/ExtraContent/LuaPackages` | 60 |
| `assets/android/textures` | 42 |
| `assets/content/configs` | 35 |
| `assets/content/sky` | 10 |
| `assets/ExtraContent/models` | 8 |
| `assets/content/models` | 4 |
| `assets/ExtraContent/places` | 3 |

`assets/content/avatar/scripts` contains the usual R15 animation Lua sources
(`humanoidAnimateR15.lua`, `humanoidAnimateSAuth.lua`, …). They are game content,
not the Luau VM.

## ABI split (`config.armeabi_v7a.apk`)

| Library | Bytes |
|---|---|
| `libroblox.so` | 74,998,580 |
| `libbacktrace-native.so` | 4,306,840 |
| `librenderscript-toolkit.so` | 247,064 |
| `libzstd-jni-1.5.7-6.so` | 478,512 |
| `libimage_processing_util_jni.so` | 24,448 |
| `libdatastore_shared_counter.so` | 4,416 |
| `libsurface_util_jni.so` | 3,460 |
| `libtrampoline.so` | 3,664 |

`libroblox.so` `DT_NEEDED` entries are all platform libraries:

```
libandroid.so  liblog.so  libOpenMAXAL.so  libmediandk.so
libGLESv2.so   libEGL.so  libOpenSLES.so   libdl.so  libm.so  libc.so
```

There is no `libc++_shared.so` and no Roblox-local dependency. The other seven
libraries depend only on `liblog`, `libz`, `libdl`, `libm`, `libc`, `libandroid`,
`libjnigraphics`, and `libGLESv2`.

`libroblox.so` exports:

| Symbol kind | Count |
|---|---|
| `Java_*` JNI functions | 597 |
| `JNI_OnLoad` | 1 |
| `lua_*` / `luau_*` | 0 |

The 597 `Java_*` exports cover `com.roblox.engine.jni.*`, `com.roblox.universalapp.*`,
`com.roblox.protocols.*`, payments, file pickers, and activity lifecycle callbacks.
There are no Lua C API exports, which is why a separate Luau VM cannot be replaced
by calling into `libroblox.so` directly.

## What this means for the in-process host

1. Extracting the split and `dlopen`ing the seven helper libraries is routine.
2. `System.load(libroblox.so)` should succeed: every `DT_NEEDED` is a public
   platform library, and `JNI_OnLoad` is present.
3. The wall is the Java/GameActivity layer, not the linker. `MainGameActivity`
   extends `com.google.androidgamesdk.GameActivity` and relies on the Roblox
   `Application`, resources, process name, and a large obfuscated dex.
4. `libroblox.so` is not a standalone game engine with a tiny shim, unlike
   Bedrock's `libminecraftpe.so`. It expects the Roblox Java object graph.

See [INPROCESS_HOST.md](INPROCESS_HOST.md) for the gates and the probe.
