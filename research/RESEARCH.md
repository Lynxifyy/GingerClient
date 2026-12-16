# GingerClient — Research Dossier

Scope: a low-end-device Android Roblox launcher that (a) hosts the game, (b) injects a
native preloader that runs Luau modules, (c) exposes performance modules (FPS unlock,
resolution scaling, draw/particle/shadow trimming), and (d) applies a GLES post-process
"RTX-lite" shader stack. The preloader is split ~50% Rust / ~50% C++.

This dossier is the evidence base for `PLAN.md`. Every non-obvious claim is tied to a
primary source. Facts that could not be verified here are marked **[unverified]** and are
treated as risks in the plan, not as assumptions baked into code.

---

## 1. Luau: the scripting runtime

**What it is.** Luau is Roblox's open-source, gradually-typed dialect of Lua 5.1 with a
rewritten bytecode interpreter and a fast type-inference/compiler toolchain. Roblox uses it
for game scripts *and* for large parts of the Roblox app itself.
Source: <https://github.com/luau-lang/luau> (README), <https://luau.org/getting-started/>.

**C API we depend on** (verified from `VM/include/lua.h`, `VM/include/lualib.h`,
`Compiler/include/luacode.h` at `master`, commit `d991dad`):

| Function | Signature (verified) | Use |
|---|---|---|
| `luaL_newstate` | `lua_State* luaL_newstate(void)` | create VM with default allocator |
| `lua_newstate` | `lua_State* lua_newstate(lua_Alloc, void* ud)` | create VM with custom allocator (we use this for a capped/budgeted heap) |
| `luau_compile` | `char* luau_compile(const char* source, size_t size, lua_CompileOptions*, size_t* outsize)` | source → bytecode; free with `free()` |
| `luau_load` | `int luau_load(lua_State*, const char* chunkname, const char* data, size_t size, int env)` | load bytecode into a state |
| `luau_loadlazy` | `int luau_loadlazy(lua_State*, chunkname, data, size, env, void* owner, void(*release)(void*))` | lazy function building — lower startup memory |
| `lua_pcall` | `int lua_pcall(lua_State*, int nargs, int nresults, int errfunc)` | protected call |
| `lua_resume` / `lua_yield` | `int lua_resume(lua_State*, lua_State* from, int narg)` | coroutines = the scheduler primitive |
| `lua_pushcclosurek` | `void lua_pushcclosurek(lua_State*, lua_CFunction, const char* debugname, int nup, lua_Continuation)` | register native modules with yieldable continuations |
| `lua_setsafeenv` / `lua_setreadonly` | `void lua_setsafeenv(lua_State*, int idx, int)` | sandboxing globals |

The standard Luau sandbox helpers `luaL_sandbox(L)` and `luaL_sandboxthread(L)` (in
`lualib.h`) freeze the global table and give each script a fresh, read-only-env thread —
that is exactly the isolation model a user-module system needs.

**Embedding from Rust.** The `mlua` crate supports Luau directly with `features =
["luau"]` (auto-vendored build) and also `luau-jit` / `luau-vector4`.
Source: <https://github.com/mlua-rs/mlua> (README, feature table). This lets the Rust half
own the VM and the module/scheduler layer with memory-safe code, while the C++ half owns
the process/graphics layer and talks to Rust through a small C ABI (`ginger_preloader.h`).

**Compiler options that matter for a low-end device** (from `luacode.h`): `optimizationLevel`
(default 1; 2 enables inlining), `debugLevel` (1 = line info only, cheapest backtraces),
`typeInfoLevel` (0 for non-native). We compile user modules at `optimizationLevel=2,
debugLevel=1` to keep bytecode small and fast without the memory cost of full debug info.

**Why this is the right core for "buttery smooth".** Luau is already ~2–3× faster than
stock Lua 5.1 on the same code (rewritten interpreter, fastcalls, vector type). Our job is
not to beat Luau; it is to (a) run modules off the game's hot thread, (b) cap their CPU
budget per frame, and (c) use Luau to drive the *game-side* optimizations (culling,
particle trimming, draw-distance) that the native side cannot know about.

---

## 2. How the Roblox Android app is structured (and the injection reality)

**Verified facts.**
- Roblox ships as a normal Android APK; the game engine lives in a large native library
  (`libroblox.so` for the app, plus `libroblox` variants) loaded at startup. The Luau VM is
  embedded inside that library. **[unverified specifics]** — exact symbol names/offsets are
  build-specific and not published.
- Luau state is a `lua_State*`; any code that can call `luau_load` on that state can run a
  script in the game's environment. That is the entire premise of every executor.

**The four practical injection routes** (each with a different feasibility ceiling):

| Route | Mechanism | Root? | Notes |
|---|---|---|---|
| **Root + ptrace attach** | `ptrace(PTRACE_ATTACH)` → remote `mmap` → write payload path → remote `dlopen` → `PTRACE_DETACH`. Then the payload scans `/proc/self/maps` for `libroblox.so`, finds `lua_State`, hooks `luaD_throw`/`luau_load`, runs scripts. | Yes | Classic executor path. SELinux on modern Android blocks `ptrace` of a different UID; needs permissive/root. |
| **Virtualized container** | Run Roblox as a *guest* inside our app's process using a VirtualApp-style framework: proxy every system service call so the guest thinks it is installed, redirect IO, and load its native libs in our process. | No | "Launch Roblox inside the app." Heavy, fights Android 12+ package visibility and native-lib extraction. |
| **Patched/bundled Roblox** | Ship a modified Roblox APK/lib with our loader pre-linked. | No | Distribution/legal/update nightmare; ToS violation; not shippable. |
| **In-process (only if we own the process)** | If Roblox is our guest, its `libroblox.so` is mapped in *our* address space, so we can `dlopen` a payload and resolve symbols directly — no ptrace. | No | The realistic "no-root" architecture, and what this project targets first. |

**Verified containerization facts** (VirtualApp, <https://github.com/asLody/VirtualApp>):
VirtualApp is a lightweight "Android VM" that runs guest APKs without installing them. It
works in three layers:
- **VA Space** — an isolated install space for guest apps.
- **VA Framework** — proxies every Android framework call from the guest and rewrites the
  package/uid parameters to the host's, then restores them on the way back; a `VAServer`
  process handles requests that must not reach the system (e.g. install).
- **VA Native** — IO redirection (rewrite hard-coded absolute paths into the VA space) plus
  native hooks for JNI functions the framework layer cannot intercept.

It runs multiple processes (host main, 64-bit host plugin, guest client, VA server) because
one APK can only be 32-bit *or* 64-bit, so 32- and 64-bit guests need two packages. This is
the concrete blueprint for "launch Roblox within the app" without root, and it is why our
native payload must be built for **both arm64-v8a and armeabi-v7a**.

**Decision for this codebase.** Build the *real* injection engine (ptrace/remote-dlopen for
rooted devices, in-process `dlopen` for a guest we host) and keep the target-specific
symbol/offset discovery behind a configurable **signature + offset** resolver
(`native/ginger_core/src/inject/signatures.*`). We cannot ship verified Roblox offsets
because the binary is not redistributable and is not present in this workspace; the plan
treats "find `lua_State` in a real build" as an integration task requiring the user's
device, not as something we can fake. This is the single biggest honest limitation of the
project and it is documented rather than hidden.

---

## 3. FPS unlocking and frame pacing

**What the cap is.** Roblox exposes an FPS cap (`SetFpsCap`, default ~60) enforced by the
engine's frame limiter, and mobile compositors also impose vsync. There are three distinct
levers and they are *not* interchangeable:
1. **Engine cap** — raise `SetFpsCap` / hook the limiter so the render loop runs more often.
2. **Swap interval** — `eglSwapInterval(display, 0)` disables vsync blocking, so frames are
   not quantized to the display refresh. On its own this does not raise throughput if the
   GPU is already saturated; it removes a *wait*, which lowers latency.
3. **Compositor frame rate** — Android's `Surface.setFrameRate()` / `ANativeWindow` frame
   rate APIs tell SurfaceFlinger the intended rate so it does not down-clock the panel.

**Honest expectation.** On a GPU-bound low-end device, unlocking the cap does not create
FPS — the GPU is the wall. FPS "boosting" on such devices comes from *reducing work*
(resolution scale, draw distance, shadows, particles, post-processing), not from removing
a limiter. Our product therefore pairs an FPS *unlock* (removes the artificial cap and
vsync wait) with a *work-reduction* stack; advertising unlock alone as "boost" would be
dishonest.

**APIs verified.**
- `PerformanceHintManager.createHintSession(int[] tids, long initialTargetWorkDurationNanos)`
  and `Session.updateTargetWorkDuration(long)` / `reportActualWorkDuration(long)`; also
  `getPreferredUpdateRateNanos()`. This is ADPF: it tells the scheduler the deadline so it
  can raise clocks for the render thread instead of guessing.
  Source: <https://developer.android.com/reference/android/os/PerformanceHintManager>.
- `eglSwapInterval(EGLDisplay, EGLint)` — 0 = no vsync block (EGL 1.4).
- `ANativeWindow_setBuffersGeometry(ANativeWindow*, int32_t w, int32_t h, int32_t format)` —
  resize the producer buffer, the native half of resolution scaling.

**Frame pacing.** Use `Choreographer`/`ASurfaceControl` timing on the Java side and a
native frame-time EWMA on the C++ side; a governor picks the resolution scale and FPS cap
so the 95th-percentile frame time stays under the deadline (e.g. 8.3 ms for 120 Hz).

---

## 4. Resolution scaling on Android

Render the scene into an off-screen framebuffer at `scale × native`, then upscale to the
surface with a cheap filter (bilinear or a sharpening pass). Two implementations:
- **Engine-side** (preferred when we can hook): set the render-target size / viewport before
  the game's main pass.
- **Surface-side** (no engine hook): `ANativeWindow_setBuffersGeometry(w*scale, h*scale,
  format)` on the `Surface`/`SurfaceTexture` producer, then let the compositor scale. This
  is the low-risk path and works even for a guest app we host.

Trade-off: scale < 1.0 is the single biggest GPU win on fill-rate-bound mobile GPUs
(quadratic in the scale), at a visible sharpness cost. We expose it as a slider (0.5–1.0)
with a sharpening post-pass to recover perceived detail.

---

## 5. Mobile GPU levers (low-end)

- **Tile-based deferred rendering (TBDR)** dominates mobile (Arm Mali, Qualcomm Adreno,
  Imagination PowerVR). Best practices: avoid unnecessary load/store of the tile buffer
  (`glInvalidateFramebuffer` after use), avoid MSAA where possible (resolve costs bandwidth),
  keep shaders short, use `mediump` where precision allows.
- **Fill rate** is usually the wall, not ALU → resolution scale, overdraw reduction, and
  disabling transparency-heavy effects (particles, glass, shadows) pay off most.
- **Draw calls / state changes** hurt on the CPU driver thread → culling and merging help.
- **Texture LOD** — cap anisotropy and mip bias on low-end GPUs.

These map directly to Luau modules (`particle_trim`, `shadow_kill`, `low_detail`,
`render_distance`) that call the `ginger` native API to apply the change.

---

## 6. "RTX-lite" shaders on low-end devices

You cannot run real ray tracing on a Mali-G52. What reads as "RTX-like" is a post-process
chain on the game frame, all GLES 3.0:
1. **Bloom** (bright-pass → downsample → blur → add) for neon/emissive pop.
2. **ACES tonemap + filmic contrast** for depth.
3. **SSAO-lite** (depth-aware screen-space darkening in creases) — optional, costs a pass.
4. **Sharpen / CAS** to counter resolution scaling.
5. **Color grade + vignette + subtle chromatic aberration**.
6. **FXAA** to clean the upscale.

Each pass is a full-screen triangle with a small fragment shader; on a low-end GPU we gate
passes by measured frame time (the governor drops SSAO and bloom first). This is the
honest, performant version of "RTX visuals without tanking performance": a curated,
budgeted post stack, not ray tracing.

---

## 7. Overlay / mod menu

Dear ImGui has a first-party Android backend: `ImGui_ImplAndroid_Init(ANativeWindow*)`,
`ImGui_ImplAndroid_HandleInputEvent(const AInputEvent*)`, `ImGui_ImplAndroid_NewFrame()`,
paired with the OpenGL ES3 renderer backend.
Source: <https://github.com/ocornut/imgui> (`backends/imgui_impl_android.*`, verified
signatures). Touch input arrives as `AInputEvent` from the `SurfaceView`/`NativeActivity`,
so the menu is a true in-game overlay when we own the GL context (guest-app case). When we
do not own the context, the menu is rendered by our own `GLSurfaceView` over the game via a
`TYPE_APPLICATION_OVERLAY` window (needs `SYSTEM_ALERT_WINDOW`, user-granted).

---

## 8. Legal / platform reality (must be stated)

- Injecting scripts into Roblox violates the Roblox Terms of Use and can get accounts
  banned. The launcher will ship a prominent first-run notice and keep all injection
  features **opt-in**, and it will not implement anything that targets other players'
  sessions or the Roblox backend.
- Non-root injection of a third-party app requires either a virtualized container (guest in
  our process) or a patched binary. Both are substantial; the container route is the only
  one compatible with "launch Roblox inside the app" without shipping a modified Roblox.
- Roblox ships Play Integrity / anti-tamper in some builds. **[unverified]** — a container
  may be detected. The plan keeps the injection layer modular so it can be disabled.

---

## 9. Design decisions distilled

| Question | Decision | Why |
|---|---|---|
| Script VM | Luau via `mlua` (Rust) | Native Roblox dialect, vendored, memory-safe host |
| VM ownership | Rust half | Scheduler, module registry, sandbox, budget live together |
| Process/graphics | C++ half | ptrace, ELF, GLES, ImGui, JNI are C++-native |
| Rust/C++ seam | small `extern "C"` ABI | one header, no C++ types across the boundary |
| Injection | ptrace + remote dlopen (root) / in-process dlopen (guest) | covers both deployment models |
| FPS unlock | cap hook + `eglSwapInterval(0)` + `setFrameRate` | three real levers, honestly labeled |
| Perf | governor + resolution scale + Luau trim modules | work reduction, not magic |
| Shaders | GLES3 post chain, budget-gated | "RTX-lite" that actually runs on low-end |
| UI | Compose, responsive phone/tablet | user requirement; one codebase, two layouts |
| ABIs | arm64-v8a + armeabi-v7a | 32- and 64-bit guests (VirtualApp-style) |

---

## Sources

- Luau README, `lua.h`, `lualib.h`, `luacode.h` — <https://github.com/luau-lang/luau>
- Luau docs — <https://luau.org/getting-started/>
- mlua (Luau feature) — <https://github.com/mlua-rs/mlua>
- Dear ImGui Android backend — <https://github.com/ocornut/imgui>
- VirtualApp architecture — <https://github.com/asLody/VirtualApp>
- Android `PerformanceHintManager` (ADPF) —
  <https://developer.android.com/reference/android/os/PerformanceHintManager>
- Android NDK `ANativeWindow` / native activity —
  <https://developer.android.com/ndk/reference/group/native-activity>
- EGL 1.4 `eglSwapInterval` — <https://registry.khronos.org/EGL/sdk/docs/man/>
