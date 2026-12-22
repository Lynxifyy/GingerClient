# Roblox Android 2.748.1527 — what is inside the APK

The in-process host does not ship Roblox. It loads the copy the user already installed.
This page records the exact contents that host depends on, taken from the x86_64 split
(`com.roblox.client` 2.748.1527) extracted with `unzip` and inventoried with `aapt2`/`zipalign`.

## Native libraries

`lib/x86_64/` in the APK, and the identical set in the installed
`/data/app/.../com.roblox.client-*/lib/x86_64/` directory:

| Library | Size | Role |
| --- | --- | --- |
| `libroblox.so` | 118,268,784 B | The engine: Luau, DataModel, renderer (Vulkan/GLES), JNI entry points. This is the library the guest must map. |
| `libbacktrace-native.so` | 5,896,832 B | Crash backtraces for the engine. Loaded before `libroblox.so`. |
| `libzstd-jni-1.5.7-6.so` | 726,088 B | Zstd decompression used by the asset and datastore paths. |
| `librenderscript-toolkit.so` | 384,952 B | Image processing support for avatars and thumbnails. |
| `libimage_processing_util_jni.so` | 49,496 B | JNI shim over the RenderScript toolkit. |
| `libdatastore_shared_counter.so` | 6,224 B | Shared counter for DataStore. |
| `libsurface_util_jni.so` | 4,912 B | Surface helpers used by the video player and screen capture. |
| `libtrampoline.so` | 4,920 B | Small JNI trampoline loaded by the engine. |

Load order matters: `libtrampoline.so`, `libbacktrace-native.so` and `libzstd-jni-*` are
mapped globally first, then `libroblox.so` is passed to `System.load` so its `JNI_OnLoad`
runs after Roblox's `Application` exists. `RobloxNativeLoader` implements exactly this and
records each step in the launch log (`C3` gate).

## Java side

The APK is a normal split install with an `x86_64` ABI split. The classes the guest needs
come from the installed APK, not from a copy: `RobloxAssets` opens the installed
`base.apk` with `ZipFile`, and the guest `ClassLoader` chains to Roblox's
`PathClassLoader`, so `com.roblox.client.startup.ActivitySplash`,
`com.roblox.client.ActivityNativeMain` and the engine's `com.roblox.*` classes resolve to
the user's own install.

`AndroidManifest.xml` declares `ActivitySplash` (launcher), `ActivityNativeMain` (the
surface), and the `roblox://` / `https://www.roblox.com/...` intent filters that
`RobloxLink` targets.

## Verification performed

- `adb shell pm path com.roblox.client` → `/data/app/~~.../base.apk`, ABI `x86_64`.
- `ls /data/app/.../lib/x86_64` shows the eight libraries above, same sizes as the APK.
- `adb shell am start -a android.intent.action.VIEW -d roblox://placeId=1818` resolves to
  Roblox and starts `ActivitySplash` → `ActivityNativeMain` on this device.
