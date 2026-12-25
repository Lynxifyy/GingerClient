# GingerClient

A performance-focused Roblox companion for low-end Android devices: a native
preloader, a Luau module runtime, a budgeted GLES post-process stack, and a
flat, handmade Compose UI built for landscape phones and tablets.

GingerClient is built from three cooperating layers:

```
┌─────────────────────────────────────────────────────────────────────┐
│  Compose UI (Kotlin)                                                │
│  Launch · Luau mods · Studio · Account · Settings                   │
│  live FPS graph, frame-time history, thermal state, module editor   │
└───────────────▲─────────────────────────────────────────────────────┘
                │ JNI (NativeBridge.kt)
┌───────────────┴─────────────────────────────────────────────────────┐
│  C++ engine (libginger.so)                                          │
│  process/hook layer · ELF + proc-maps · trampolines · injector      │
│  thermal monitor · GLES post-process · JNI bridge · engine loop     │
└───────────────▲─────────────────────────────────────────────────────┘
                │ pure C ABI (ginger_*.h)
┌───────────────┴─────────────────────────────────────────────────────┐
│  Rust preloader (libginger_preloader.so)                            │
│  Luau VM (mlua) · cooperative scheduler · module registry           │
│  adaptive governor · lock-free command queue · C ABI                │
└─────────────────────────────────────────────────────────────────────┘
```

The Rust half owns everything that reasons about scripts and performance
policy. The C++ half owns the process, graphics and platform. Neither leaks
its types across the boundary: the seam is a small C ABI in
`native/ginger_core/include/ginger_preloader.h`.

## What is real today

- **Rust preloader** — a Luau VM with a sandboxed `ginger` API, a min-heap
  coroutine scheduler, a preemptive execution budget (Luau interrupt), a
  bounded bytecode cache, a hot-reloadable module registry, a p95 frame-time
  governor (resolution scale, FPS cap, quality tier), thermal pressure
  handling, and a bounded command queue. 39 host tests + 2 integration tests,
  including modern Luau syntax (type annotations, `continue`, `+=`, string
  interpolation).
  Also mirrored at
  [Lynxifyy/GingerRBLX-Preloader](https://github.com/Lynxifyy/GingerRBLX-Preloader).
- **C++ engine** — dynamic symbol loading, a real ptrace `process_vm_writev`
  injector, ELF/proc-maps parsing, AArch64 trampolines, thermal monitoring via
  Android `PowerManager` and sysfs, a GLES3 post-process pipeline with
  quality-budgeted passes, a real frame pacer (`eglSwapInterval(0)` plus
  `ANativeWindow_setFrameRate`), and the JNI surface. The embedded host feeds
  the virtual display through a `SurfaceTexture` and a real EGL compositor, so
  the shader toggle is not a dead switch.
- **Android app** — a complete Compose UI for both phone and tablet, live
  engine telemetry, a Luau module browser/editor/runner, settings persisted in
  `SharedPreferences`, a foreground service that keeps the engine alive while
  Roblox is in the foreground, and an APK that packages all three `.so` files
  for `arm64-v8a`, `armeabi-v7a` and `x86_64`. The embedded path uses a real GLES3
  compositor (`GlCompositor.kt`) with an external-texture pass and ACES tonemap,
  sharpen, saturation, and vignette.
- **Studio** — a real Android scene editor: a Rust instance tree with typed
  properties and undo/redo, a Luau runtime with `Instance.new`, `game`,
  `workspace`, `Vector3`, and `Color3`, a JNI bridge, and a Compose explorer,
  inspector, script editor, output/command bar, and isometric viewport. See
  [docs/STUDIO.md](docs/STUDIO.md).
- **In-process host** — package discovery, ABI split extraction, global
  `dlopen` of the helper libraries, a combined Ginger+Roblox class loader for
  `libroblox.so`, Roblox `Resources`/`AssetManager`, `RobloxApplication`, a
  C5 activity attach, and a C6 `PixelCopy` frame probe. No root and no Shizuku;
  the debug build is the supported target. See
  [docs/INPROCESS_HOST.md](docs/INPROCESS_HOST.md) and
  [docs/ROBLOX_APK_ANALYSIS.md](docs/ROBLOX_APK_ANALYSIS.md). Inspect a
  package with `python3 scripts/roblox_apk.py <apk|xapk> --json out.json --md out.md`.
- **ImGui mod menu** — a flat dark menu (Player / Visuals / World / Config) with a
  real dual-Kawase backdrop blur, vendored Dear ImGui, built as `libginger_menu.so`. It is
  intended to be called from the injected render hook (see
  `native/ginger_core/src/menu/integration_android.cpp`).
- **In-game Luau executor** — a signature scanner finds the Luau core inside
  the `libroblox.so` Ginger launched (`luau_load`, `lua_pcall`, `luaD_pcall`,
  `luaG_runerror`) from `.eh_frame_hdr` + string xrefs, a relocating hook patches
  `luau_load`/`luaD_pcall`, and chunks from the Studio editor run inside the
  game's own `lua_State` with `Run in game`. Verified end-to-end against a
  stripped Luau VM fixture in `ctest`; see
  [docs/LUAU_EXECUTOR.md](docs/LUAU_EXECUTOR.md).
- **Bundled Luau modules** — anti-AFK, FOV, clean HUD, FPS booster, fullbright,
  particle trim, render distance, shadow killer. Add your own from the Studio
  tab or drop a `.json` + `.luau` pair into the app's `files/modules` folder.

## Build

### Host tests (no Android SDK)

```bash
cd native/ginger_preloader
cargo test

cd ../ginger_core
cmake -S . -B build -DGINGER_WITH_RUST=OFF
cmake --build build -j"$(nproc)"
ctest --test-dir build --output-on-failure
```

The C++ host tests do not need a GPU. The Rust suite covers the VM, scheduler,
module registry, governor, thermal handling, bytecode cache, execution budget
and the C ABI. The C++ suite covers ELF/maps parsing, trampolines, logging,
thermal classification, frame pacing and the engine loop (which loads the Rust
host library).

### Android APK

Prerequisites: JDK 17, Android SDK 34, NDK 26.1.10909125, CMake 3.22.1, Rust
with the `aarch64-linux-android`, `armv7-linux-androideabi` and
`x86_64-linux-android` targets, and `cargo-ndk`.

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk

export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/26.1.10909125"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties

./gradlew :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk
```

`scripts/build-rust.sh` is wired into `preBuild`; it cross-compiles the Rust
preloader into `app/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}`. If cargo or
cargo-ndk is absent the script skips cleanly and the app still builds, reporting
"engine unavailable" at runtime.

For a release build, set up a signing config first; the default release build
is unsigned.

## Using the app

1. Install the APK and open GingerClient.
2. Optional: grant **Display over other apps** if you plan to attach the ImGui
   overlay; the launcher and performance engine do not need it.
3. Pick a profile on **Launch**. `Potato`/`Low`/`Balanced`/`Quality` map to
   quality tiers 0–3.
4. Start the launcher. GingerClient opens Roblox, starts its foreground engine
   service, and keeps a wake lock plus a tick thread while Roblox is in front.
5. Open the **Perf** segment on the Launch page to watch FPS, p95 frame time and
   the live frame graph, and to tune the cap and resolution scale.
6. Open **Luau** to enable bundled modules or write your own in **Studio**.

The **Performance** tab is the control surface: FPS unlock, resolution scale,
quality tier, adaptive governor, thermal guard, and shaders. Changes are applied
to the running engine immediately.

### Module API

Modules run in the preloader's Luau VM with a deliberately small surface:

| API | Purpose |
|---|---|
| `ginger.perf.set(key, value)` | `fps_cap`, `render_scale`, `quality_tier`, `quality_lock`, `auto_quality`, `budget_ms`, `thermal_guard`, `shaders`, `adaptive_scale`, `unlock_fps` |
| `ginger.perf.get(key)` | read a setting back |
| `ginger.stats()` | `fps`, `frame_ms`, `p95_ms`, `resolution_scale`, `fps_cap`, `quality_tier`, `tasks`, `errors` |
| `ginger.on_tick(fn)` | run `fn(dt)` once per scheduler tick; returns a handle |
| `ginger.off_tick(id)` | stop a tick callback |
| `ginger.log(level, msg)` | 0 debug, 1 info, 2 warn, 3 error |
| `ginger.version` | preloader version string |
| `task.spawn(fn, ...)` | cooperative coroutine |
| `task.wait(seconds)` | yield inside a task |
| `task.delay(seconds, fn)` | defer work |

A module is a JSON manifest plus a `.luau` file:

```json
{
  "id": "my_module",
  "name": "My module",
  "description": "What it does",
  "author": "You",
  "category": "Performance",
  "version": "1.0.0",
  "default_enabled": true
}
```

```lua
-- my_module.luau
local acc = 0
ginger.on_tick(function(dt)
    acc = acc + dt
    if acc < 1 then return end
    acc = 0
    local s = ginger.stats()
    if s.frame_ms > 1000 / s.fps_cap * 1.1 then
        ginger.perf.set("render_scale", math.max(0.5, s.resolution_scale - 0.03))
    end
end)
```

Built-in modules ship in `app/src/main/assets/modules`. User modules live in the
app's `files/modules` directory and are created from **Studio**.

## How performance is controlled

The governor is a p95 frame-time controller with hysteresis:

```
error   = p95_frame_ms - (1000 / target_fps)
scale   = clamp(scale * (0.85 + 0.15 * (target / p95)), min_scale, 1.0)
thermal = min(status, cap)            # severe thermal caps scale at 0.70–0.55
quality = tier(scale) - thermal_penalty
```

Every knob is applied to the host through `ginger_host_ops.apply_quality`, so a
module, the UI, or the native engine can react without sharing state. The
governor is deterministic and unit-tested on synthetic frame traces.

The GLES post stack is tiered:

- tier 3: bloom, SSAO, ACES tonemap, sharpen, FXAA, grade, vignette
- tier 2: drops vignette; SSAO at half resolution
- tier 1: bloom + tonemap + sharpen + FXAA
- tier 0: tonemap + sharpen only

`gfx::budget_for_tier()` is the single source of truth, and every pass can be
disabled independently.

## Supported Roblox builds

Ginger drives either distribution of the Roblox app. Both use the `com.roblox.client`
package name, so the app classifies the install from its installer and APK layout:

| Build | Layout | Native tree | Detected as |
| --- | --- | --- | --- |
| Google Play | base + `config.<abi>` splits | ABI split (and `nativeLibraryDir`) | `Google Play` |
| Amazon Appstore (Fire tablet) | one universal APK | `lib/<abi>/` inside the APK, usually armeabi-v7a | `Amazon Appstore` |
| Sideloaded / other store | either | whichever is present | `Universal APK` / `Other store` |

The ABI is chosen from the device's own order and what the install actually ships, so a
64-bit phone running the 32-bit Fire build loads armeabi-v7a rather than failing on a
missing arm64 tree. The host probe and Settings > Account show the detected
distribution. `scripts/roblox_apk.py` reports the same layout for an APK, split folder,
`.xapk` or `.apks` bundle; its tests build both layouts and check they analyse identically.

## Running Roblox inside Ginger

Settings > Advanced > Launch mode. With Shizuku running, Roblox opens on a virtual display
inside the Game page instead of switching apps; otherwise Ginger opens the Roblox app as
before. How it works, requirements and limits: [docs/EMBEDDED_LAUNCH.md](docs/EMBEDDED_LAUNCH.md).

## Honest scope

Two pieces cannot be completed from a source checkout alone:

1. **Injecting into Roblox on a retail, non-rooted phone.** Android blocks one
   app from ptracing another. The injector is implemented and works against a
   process you can attach to (root, a debuggable build, or a test process), but
   a retail Roblox install on a locked device will reject it. The app degrades
   gracefully and reports this in the console.
2. **Discovering live Roblox offsets and the `lua_State` for a specific
   Roblox build.** The binary is not redistributable. The engine exposes a
   configurable resolver and the hook/trampoline primitives; the signature and
   offsets are a device-integration task, not something that can be invented
   here.

The embedded host now owns a real EGL context and a `SurfaceTexture` compositor,
so the post-process shader runs on the virtual display without a hook inside
Roblox. The ImGui menu still needs a render hook inside the Roblox process to
draw; the launcher's own UI and performance engine do not depend on that hook.

Nothing here bypasses Roblox anti-cheat, and using an injector may violate
Roblox's terms of service. Treat it as an educational/performance research
project and use an account you can afford to lose.

## Repository layout

```
app/                         Android app (Kotlin + Compose)
  src/main/java/.../core/    NativeBridge, Engine, ClientBridge
  src/main/java/.../ui/      theme, components, shell, screens
  src/main/assets/modules/   bundled Luau modules
native/ginger_preloader/     Rust preloader (VM, scheduler, governor, C ABI)
native/ginger_core/          C++ engine (JNI, injector, gfx, thermal, menu)
native/third_party/imgui/    vendored Dear ImGui 1.91.0
research/                    research notes that informed the design
PLAN.md                      milestone plan and scope boundaries
scripts/                     build and test helpers
```

## Tests and verification

```bash
# Rust
cargo test                       # 39 passed

# C++ (host)
cmake --build native/ginger_core/build -j4
ctest --test-dir native/ginger_core/build --output-on-failure
# 100% tests passed

# Android
./gradlew :app:assembleDebug
# BUILD SUCCESSFUL; APK contains libginger.so, libginger_preloader.so,
# libginger_menu.so, and libginger_studio.so for arm64-v8a and armeabi-v7a.
```

The debug APK has been built and its JNI exports verified with `llvm-nm`.
On-device visual checks still need a physical phone/tablet (or an emulator with
an ARM image); that is the remaining integration step for the injected overlay
and the GL preview.

## Credits

- UI pack and ImGui menu: [GingerUI](https://github.com/Lynxifyy/GingerUI)
- [Dear ImGui](https://github.com/ocornut/imgui) (MIT)
- [Luau](https://luau-lang.org/) via [mlua](https://github.com/mlua-rs/mlua)
- Compose, AndroidX, Kotlin

## License

No license file is included yet. Add one before distributing binaries.

## Logs without a PC

The **Logs** tab is a full replacement for `adb logcat` on a device:

- **App** — an in-process ring buffer (1200 lines) written by the app and by
  native code, mirrored to `files/logs/ginger.log` (512 KB, rotated) so it
  survives a crash and a restart.
- **Device** — this process's own logcat, read with `logcat -d -t 400 --pid=<pid>`.
  Reading your own pid needs no `READ_LOGS`, so it works on a stock phone. The
  `-t` matters: an app uid asking for the whole buffer gets an empty stream, while
  a tailed dump is served normally (checked on Android 15). Older logcat builds
  without `--pid` are handled by tailing and filtering on the pid column. The
  reader only runs while the tab is open, so it costs nothing in the background.
- **Crash** — the last uncaught exception, also written to
  `files/logs/crash-<timestamp>.log`.
- **Host** — what the native module host sees from inside this process: pid, ABI,
  whether a `libroblox.so` copy is mapped here, whether its Luau anchors resolve,
  and whether the bridge is attached. Copy and Share send the whole report.
