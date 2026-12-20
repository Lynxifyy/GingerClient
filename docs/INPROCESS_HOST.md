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
| C3 Map | `RobloxNativeLoader.prepare` extracts the ABI split and creates the combined loader. `mapDependencies` `dlopen`s every helper with `RTLD_NOW|RTLD_GLOBAL`; `GameActivity.onCreate` then loads `libroblox.so` through the combined loader, so `JNI_OnLoad` runs after `RobloxApplication` exists | Implemented |
| C4 Dex | `RobloxDexProbe` resolves `ActivitySplash`, `MainGameActivity`, `ActivityNativeMain`, `ActivityProtocolLaunch`, `RobloxApplication` from the combined loader | Implemented |
| C5 Attach | `RobloxGuest` builds Roblox `Resources`/`AssetManager`, creates `RobloxApplication`, instantiates `MainGameActivity`, and calls the hidden `Activity.attach` with the guest activity token | Verified on x86_64 API 35: Roblox splash, login screen, sign-in form and keyboard input |
| C6 Frame | `RobloxGuest` walks the target decor for a `SurfaceView`/`TextureView` and probes a real frame with `PixelCopy` | Implemented, device-dependent |

`Settings → Advanced → In-process host → Probe` runs C1–C4 and shows the report.
The embedded display path also has a real GLES3 compositor: `GlCompositor.kt`
wraps the `VirtualDisplay` output in a `SurfaceTexture`, samples it through an
external-texture shader, and applies ACES tonemap, sharpen, saturation, and
vignette before presenting on the `SurfaceView`. The `Shaders` setting controls
it; if EGL or shader compilation fails, the host falls back to the direct
surface path.
`launchMode = "inproc"` now starts `RobloxGuestActivity` in a dedicated process
named `com.roblox.client`. It does not require root, Shizuku, or ADB. The
process name matters because Roblox's native layer reads it during startup; it
also means a native crash cannot take down the Ginger launcher. The guest activity shows
C3/C5/C6 status, and back or Stop ends it.

On the x86_64 API 35 emulator the guest now reaches the real Roblox sign-in
screen, opens the username form and accepts keyboard input. The first working
run needed two host-side fixes: `DETECT_SCREEN_CAPTURE` is required by Roblox's
activity on Android 14+, and Roblox's widget/WorkManager startup calls
`AppWidgetManager` with `com.roblox.client` while the process UID is Ginger's.
That throws `SecurityException: Package com.roblox.client does not belong to
<uid>` on a background thread; `GingerApplication` logs and ignores only that
package-ownership failure instead of letting the default handler kill the game.
Widgets, jobs and boot receivers are nonessential to rendering.

The combined loader is deliberate: `System.load` records the caller's class
loader. Loading `libroblox.so` from a Ginger class would make JNI `FindClass`
look only at Ginger's dex. `RobloxLoaderBridge` is a tiny Java class loaded by
the combined loader, so Roblox's JNI sees Roblox's classes.

Ginger's own `libginger_preloader.so`, `libginger_studio.so`, and any `.so`
placed in `filesDir/roblox_guest/mods` are mapped globally after Roblox's
helpers and before `GameActivity`. They are Ginger-side native modules; they do
not patch Roblox's code.

Roblox's dex comes first and `kotlin.*`/`kotlinx.*` are child-first. Roblox
ships its own Kotlin runtime; parent-first resolved `kotlin.text.StringsKt` to
Ginger's newer stdlib and failed inside `RobloxApplication.onCreate` with
`NoSuchMethodError: StringsKt.A`. The loader logs which APK supplied
`StringsKt` so this cannot silently regress.

C5 uses `HiddenApiBypass` for `Activity.attach` and `Resources` because those
APIs are hidden. Debug builds are the supported target; a release build may be
blocked by the platform's hidden-API policy. The host does not patch Play
Integrity, PairIP, signature checks, or anti-cheat.

The order is deliberate: create `RobloxApplication`, map the helper libraries,
then attach `MainGameActivity`. `GameActivity` owns the `System.loadLibrary`
call for `libroblox.so`, so `JNI_OnLoad` runs after the Application exists.
Loading the main library first is what produced the instant return to the
launcher after "Loading libroblox.so". A small `inproc-stage.txt` marker
survives a native crash, so the next launch shows the exact stage instead of a
silent restart.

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
C5: attached com.roblox.client.startup.MainGameActivity
C6: frame captured from target SurfaceView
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

C5 is a VirtualApp-style host, but it attaches the target activity directly to
the guest activity's window token instead of replacing an `ActivityClientRecord`.
That is enough for Android to accept the target window. On the emulator C6
`PixelCopy` still reports `pending` for the GameActivity `SurfaceView` even while
the Roblox UI is visible and interactive, so C6 is a diagnostic rather than the
success criterion. If a real check fails, the guest activity prints the
exception and the separate `:crash` activity shows the stack trace.

## What this deliberately does not do

- Patch Play Integrity, PairIP, or any signature check.
- Run a modified Roblox APK.
- Read or export cookies, tokens, or account credentials.

C5 does present Roblox's own package identity (`ActivityThread.currentProcessName`
and the bound `ApplicationInfo`) to Roblox's Java layer, because that layer reads
those values during startup. It does not alter the APK, its signature, or the
integrity response.
- Claim an FPS number inside Roblox that the host cannot measure.

To inspect a real package before running the probe, use
`scripts/roblox_apk.py`. The embedded mode remains `VirtualDisplay` + Shizuku,
and external mode remains `roblox://placeId=…`. The in-process host is a real
no-root attempt, not a fake launch, but it is experimental and may be rejected
by Roblox's package/process checks.
