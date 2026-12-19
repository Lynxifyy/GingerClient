# How CaramelClient launches Minecraft without root

Research source: `ChimeraAnt-DEV/CaramelClient`, especially
`launcher/core/minecraft/MinecraftLauncher.java`,
`MinecraftRuntimePreparer.kt`, `MinecraftActivity.kt`, and the `minecraft/`
Java shim module. This is a design reference, not code copied into Ginger.

## The actual model

CaramelClient does **not** inject into the installed Google Play Minecraft
process. Its own documentation says an installed Play Store copy cannot be
used because the game's native library lives in that app's private library
directory. The launcher:

1. Imports a Minecraft APK the user owns.
2. Extracts the ABI libraries into `filesDir/minecraft_libs/<profile>/<abi>`.
3. Builds a fake `ApplicationInfo` whose `sourceDir` points at the imported
   APK and whose `nativeLibraryDir` points at the extracted directory.
4. Owns a **Java shim** for Minecraft's Java classes (`minecraft/` module) and
   starts its own `MinecraftActivity : com.mojang.minecraftpe.MainActivity`.
5. Loads native libraries in dependency order (`c++_shared`, `HttpClient`,
   `fmod`, `MediaDecoders`, `MallocRedirect`, then `minecraftpe`).
6. Shows a dedicated loading activity with progress, a launch log, a watchdog,
   and a first-draw handoff before the game activity takes over.

The speed comes from extraction being a one-time cache keyed by version and
ABI, not from a privileged launch. The first import/launch is slow; later
launches reuse the extracted directory and the already-prepared runtime.

## What transfers to Ginger

- **Extraction cache.** Ginger already keys by `versionCode` and ABI; the new
  loader reuses the combined class loader and reports `Reusing cached …` on a
  second launch.
- **One loader, one native registration.** Load `libroblox.so` from the same
  combined Ginger+Roblox loader that later defines `RobloxApplication` and
  `MainGameActivity`. A second `DexClassLoader` creates duplicate classes while
  JNI still points at the first copy. This was a real bug in the first C5 pass.
- **Fake `ApplicationInfo` / data roots.** The host gives Roblox its real
  package, resources, code paths and a private `roblox_guest` data root instead
  of writing into Ginger's own files.
- **Ordered `dlopen`.** Helpers are mapped `RTLD_NOW|RTLD_GLOBAL` before the
  main library so `DT_NEEDED` resolves.
- **Loading UI.** A dark launch screen with an icon fill, a log panel, a
  watchdog-style status line, and a stop action is the right shape for the long
  extraction/attach phase.

## What does not transfer

Minecraft's Java layer is thin enough for CaramelClient to provide a shim.
Roblox's Java layer is large, obfuscated, and is the app: `RobloxApplication`,
`MainGameActivity`, GameActivity, services, resources and package checks. Ginger
therefore runs Roblox's own classes through a combined loader and attaches its
activity to a Ginger window token. That is a different, more fragile route than
CaramelClient's shim.

## Hard limits

- A normal Android app cannot inject code into another app's process. Ginger's
  in-process host runs Roblox in Ginger's process instead; it is not an
  injection into the retail Roblox process.
- Roblox can reject a host based on process name, package, signature, Play
  Integrity or its own checks. Ginger does not patch those.
- `Activity.attach` and `Resources` are hidden APIs; debug builds are the
  supported target and `HiddenApiBypass` is required.
- The host must not claim a frame until C6 actually captures one.
