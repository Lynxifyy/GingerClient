# In-process Roblox host (Track C)

The goal is to load the installed Roblox native libraries inside Ginger's own
process, the way CaramelClient loads Bedrock's `libminecraftpe.so`. This document
separates what is implemented from what is still a wall.

## Reference shape

CaramelClient:

1. Finds the Bedrock package.
2. Extracts `libminecraftpe.so` and `libpairipcore.so`.
3. `dlopen(RTLD_GLOBAL)` the PairIP library.
4. `System.load`s the game library.
5. Supplies a small `com.mojang.minecraftpe` Java shim and starts the activity.

Bedrock's Java layer is thin and the game logic is native. Roblox is the opposite:
the native library is large, but the Java/GameActivity layer is the app.

## Implemented gates

| Gate | Implementation | Result |
|---|---|---|
| C1 Package | `RobloxPackage.find` reads the installed package, split APKs, ABI, launcher activity, game activity, and `android.app.lib_name` | Implemented |
| C2 Extract | `RobloxNativeLoader.extract` reads `lib/<abi>/*.so` from the base and split APKs into `filesDir/roblox/<versionCode>/<abi>` | Implemented |
| C3 Map | `RobloxNativeLoader.load` `dlopen`s every helper with `RTLD_NOW|RTLD_GLOBAL` through `NativeBridge.nativeDlopenGlobal`, then `System.load`s `libroblox.so` | Implemented |
| C4 Dex | `RobloxDexProbe` opens the base APK with `DexClassLoader` and resolves `ActivitySplash`, `MainGameActivity`, `ActivityNativeMain`, `ActivityProtocolLaunch`, `RobloxApplication` | Implemented |
| C5 Attach | Create the activity through `ActivityThread`/`Instrumentation` and attach a base context, resources, and theme | Not implemented |
| C6 Frame | The activity creates its surface and renders a frame | Not implemented |

`Settings → Advanced → In-process host → Probe` runs C1–C4 and shows the report.
The embedded display path also has a real GLES3 compositor: `GlCompositor.kt`
wraps the `VirtualDisplay` output in a `SurfaceTexture`, samples it through an
external-texture shader, and applies ACES tonemap, sharpen, saturation, and
vignette before presenting on the `SurfaceView`. The `Shaders` setting controls
it; if EGL or shader compilation fails, the host falls back to the direct
surface path.
`launchMode = "inproc"` runs the probe and then falls back to the embedded or
external launch path, so the working display mode is not lost.

## What the probe prints

```
In-process host probe
Package: Roblox 2.750.2046 (25104) · arm64-v8a
Launcher: com.roblox.client.startup.LauncherAliasMain
Game activity: com.roblox.client.startup.MainGameActivity (lib_name=roblox)
APKs: 2 (base.apk, split_config.arm64_v8a.apk)
Libraries: 8 extracted, 7 mapped
C3 passed: libroblox.so is mapped and JNI_OnLoad ran
C4 partial: 5 class(es) resolved, 0 missing
  + com.roblox.client.startup.ActivitySplash
      extends ...
Next gate C5: attach the activity to this process. Not attempted.
```

The exact class list depends on the installed version. The report never says a
frame was rendered unless C6 actually happens.

## Why C5 is hard

`MainGameActivity` is not a plain `Activity`:

- Its superclass is `com.google.androidgamesdk.GameActivity`, which owns a
  `SurfaceView`, input, and the native `GameActivity` lifecycle.
- The manifest sets `android.app.lib_name = roblox`, so the framework expects to
  load `libroblox.so` for this activity.
- `RobloxApplication` initializes the app graph, resource paths, and services
  before any activity.
- The dex is obfuscated and checks its package, process, and signature in many
  places.
- The native library registers 597 JNI methods and expects the matching Java
  classes to be present under `com.roblox.client.*`.

A real C5 needs a VirtualApp-style activity host: build `ActivityClientRecord`,
call `ActivityThread.performLaunchActivity`, install a `Resources`/`AssetManager`
for the Roblox APK, and keep the Roblox `Application` alive. That is a separate
project, not a switch.

## What this deliberately does not do

- Patch Play Integrity, PairIP, or any signature check.
- Spoof `com.roblox.client` or run a modified Roblox.
- Read or export cookies, tokens, or account credentials.
- Claim an FPS number inside Roblox that the host cannot measure.

To inspect a real package before running the probe, use
`scripts/inspect-roblox-apk.sh`. The working embedded mode remains `VirtualDisplay` + `MediaProjection`, and the
external mode remains `roblox://placeId=…`. The in-process probe is a real,
inspectable step toward replacing them, not a fake launch.
