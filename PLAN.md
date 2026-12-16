# GingerClient — Build Plan

> Goal: a genuinely functional low-end-device Roblox launcher with an in-process
> preloader (Rust + C++), a Luau module system, performance modules (FPS unlock,
> resolution scaling, draw/particle/shadow trimming), a budgeted GLES post-process
> shader stack, and a responsive, handmade phone/tablet UI.

## 0. Honest scope boundary

Two things cannot be produced from this workspace alone, and the plan isolates them
instead of faking them:

1. **Verified Roblox offsets / `lua_State` discovery.** The Roblox binary is not
   redistributable and is not present here. The injection engine ships real and
   host-tested, with a configurable **signature + offset resolver**; discovering the
   live `lua_State` on a specific Roblox build is a device integration task.
2. **On-device verification of GL/overlay.** No GPU/device in this container. GL code
   is compiled (NDK) and host-syntax-checked; visual verification is a device task.

Everything else — the launcher app, the Luau runtime, the scheduler, the module
registry, the performance governor, the injection *engine*, the shader pipeline, the
mod-menu — is real code with tests.

## 1. Repository layout

```
GingerClient/
├─ app/                          Android app (Kotlin + Jetpack Compose)
│  └─ src/main/
│     ├─ java/com/ginger/client/
│     │  ├─ MainActivity.kt
│     │  ├─ core/                NativeBridge (JNI contract), Engine, ClientBridge
│     │  ├─ data/                SettingsRepository, ModuleStore, LuauModule
│     │  ├─ service/             LaunchService (foreground + wake lock)
│     │  └─ ui/                  responsive shell + screens + components + theme
│     └─ assets/modules/         bundled .luau modules + manifests
├─ native/
│  ├─ ginger_preloader/          Rust (~44% of native code) — VM, scheduler, governor
│  │  └─ src/{vm,scheduler,module,perf,ipc,ffi,config,log,host}.rs
│  ├─ ginger_core/               C++ (~56% of native code) — process, GLES, ImGui
│  │  └─ src/{jni,inject,gfx,menu,log,engine}.cpp
│  └─ third_party/imgui/         Dear ImGui (committed source)
├─ research/                     sourced research dossier
├─ scripts/                      build/test helpers
└─ .github/workflows/            CI (host tests + Android assemble)
```

## 2. The Rust/C++ seam (the single most important design choice)

One header, `native/ginger_core/include/ginger_preloader.h`, defines a pure C ABI.
Rust owns the VM and everything that reasons about scripts; C++ owns the process,
graphics and platform. Neither leaks its types across the boundary.

```c
// Rust exports (called by C++ / JNI):
ginger_ctx* ginger_create(const ginger_host_ops* ops);      // ops = callbacks into C++
void        ginger_destroy(ginger_ctx*);
int         ginger_tick(ginger_ctx*, double dt);            // run due tasks, budgeted
int         ginger_run_script(ginger_ctx*, const char* name, const char* src, size_t len);
int         ginger_set_module(ginger_ctx*, const char* id, int enabled);
int         ginger_reload(ginger_ctx*);
void        ginger_set_target_fps(ginger_ctx*, int fps);
ginger_stats ginger_get_stats(const ginger_ctx*);           // plain-old-data snapshot
```

```c
// C++ host ops the Rust VM calls back into (the "hands"):
typedef struct ginger_host_ops {
  void* user;
  void (*apply_quality)(void* user, const char* key, double value);  // graphics knobs
  void (*log)(void* user, int level, const char* msg);
  double (*frame_time_ms)(void* user);
  int  (*thermal_status)(void* user);          // 0 none … 3 severe
  void (*inject_payload)(void* user, const char* path);
} ginger_host_ops;
```

## 3. Milestones

### M0 — Foundation (this pass)
- Monorepo scaffold, build scripts, CI.
- `ginger_preloader` Rust crate: VM host (mlua/luau), cooperative scheduler,
  module registry + manifest, perf governor, IPC ring, C ABI. Host tests.
- `ginger_core` C++: JNI shim, logging, injection engine (ptrace/remote dlopen),
  ELF/proc-maps parser, arm64 trampoline logic, GLES post-process pipeline,
  ImGui overlay, ADPF/thermal bridge. Host tests for the testable parts.
- Bundled Luau modules + `ginger` API namespace.
- Android app: responsive shell (phone bottom-nav / tablet side-rail), redesigned
  Launch, Performance dashboard, Luau mods + editor, Studio, Account, Settings.
- Wire `GingerBridge` to the native libs.

### M1 — Injection integration (needs a device)
- Signature/offset resolver for a target Roblox build.
- `lua_State` discovery, hook install, first script executed in-game.
- Guest-container (VirtualApp-style) spike for no-root hosting.

### M2 — Performance
- Governor closed-loop against real frame times; ADPF sessions; thermal-aware
  resolution scaling; FPS cap hook verification; `setFrameRate` integration.

### M3 — Shaders
- Post chain tuning per GPU tier; budget gating; sharpening calibration; presets.

### M4 — Product
- Script hub, profiles, import/export, safe mode, logs, crash reporting,
  localization, release signing, CI artifacts.

## 4. Performance model

The governor is a small PID-ish controller over the 95th-percentile frame time:

```
error      = p95_frame_ms - target_ms          (target = 1000 / target_fps)
scale     += k_p * error / target_ms           (clamped 0.5 … 1.0)
fps_cap    = clamp(target_fps, 30, panel_hz)
quality    = tier(scale, thermal)              (drops SSAO, then bloom, then shadows)
```

Every knob it touches is also exposed to Luau via `ginger.perf.*` so modules can react
(e.g. `particle_trim` lowers rate when the governor drops a quality tier).

## 5. Test strategy

| Layer | Gate | Runs here? |
|---|---|---|
| Rust preloader | `cargo test` (VM, scheduler, registry, governor, C ABI) | yes |
| C++ core | host `cmake` build + `ginger_core_tests` (ELF, maps, trampoline, governor) | yes |
| C++ Android | NDK `clang++ -fsyntax-only` for each TU | yes (if NDK) |
| Android app | `./gradlew :app:assembleDebug` + unit tests | yes (if SDK) |
| Injection | device integration against a real build | device only |
| GL/overlay | device visual verification | device only |

## 6. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| No real Roblox offsets | cannot inject out of the box | configurable resolver + documented integration |
| Anti-tamper / Play Integrity | container detected | modular injection, graceful fallback, notice |
| 32/64-bit split | guest ABI mismatch | build both ABIs; host-plugin pattern |
| Low-end GPU can't run post stack | worse FPS | budget gating; every pass toggleable |
| Legal / ToS | account bans | opt-in, first-run notice, no targeting other players |

## 7. Definition of done (v1)

- App builds (debug) and runs on a phone and a tablet layout without layout breakage.
- Preloader runs bundled + user Luau modules off the game thread with a per-frame budget.
- Governor demonstrably holds a frame-time target on a synthetic load (unit-tested).
- Injection engine attaches, maps a payload, and calls a symbol on a host test process.
- Shader stack compiles for GLES3 and is budget-gated.
- All commits authored `Lynxifyy <Lynxifyy@proton.me>`, no co-authors, no PRs.


## 10. Build status (2026-12-16)

| Area | State |
|---|---|
| Rust preloader | `cargo test`: 30 pass; NDK build produces arm64 + armv7 `.so` |
| C++ core | host tests pass (`ginger_core_pure`, `ginger_engine`); NDK builds `libginger.so` + `libginger_menu.so` |
| JNI | 17 symbols verified against `NativeBridge.kt` |
| Android app | debug + minified release APK assemble cleanly; manifest verified |
| Modules | 8 bundled modules load and tick with zero VM errors |
| Shaders | GLES 3.1 post stack implemented for bloom, SSAO, ACES, FXAA, sharpen, vignette; device visual test pending |
| Injection | real ptrace + ELF resolver; live Roblox offset/signature resolver is a device task |
