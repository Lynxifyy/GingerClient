# Performance: what is real, what is requested, what is impossible

Ginger is a performance companion. It does not patch Roblox, does not inject
code into Roblox's Luau state, and does not bypass anti-cheat. That boundary
decides what "FPS boost", "FPS unlock", and "shaders" can honestly mean.

## The three levers

### 1. Ginger's own CPU cost

The preloader runs modules in its own Luau VM on its own tick thread. That work
is real and measurable:

- Idle tick: ~0.11 µs on an x86_64 host (Rust release, LTO).
- 256 live coroutine tasks: ~119 µs per tick, about 0.7% of one core at 60 Hz.
- The execution budget aborts a runaway module at 6 ms instead of letting it
  stall the frame.

This lever removes overhead Ginger would otherwise add. It cannot make Roblox
faster than Roblox.

### 2. Render cost requests

The governor computes a resolution scale, a quality tier, and an FPS cap from
measured frame times and Android thermal status. The C++ side consumes them:

- `QualityState` in `ginger_core` exposes `render_scale`, `fps_cap`,
  `quality_tier`.
- The GLES post-process stack (`src/gfx/post_process.cpp`) has real passes:
  bloom, SSAO, ACES tonemap, FXAA, sharpen, vignette. Each pass is budget-gated
  by the tier.
- Modules can toggle passes with `ginger.perf.set("bloom", 0)`, `"ssao"`,
  `"sharpen"`, `"fxaa"`, and `"shaders"`.

These are real effects on Ginger's own output. They do not change Roblox's
internal renderer.

### 3. Display pacing

`ginger::perf::FramePacer` is the part of "FPS unlock" that the platform
actually honors:

- `swap_interval()` returns 0 when unlocked, 1 when vsync-locked.
- `apply_frame_pacing(egl_display, native_window, display_hz)` calls
  `eglSwapInterval` and, on API 30+, `ANativeWindow_setFrameRate`.
- `effective_fps(display_hz)` never asks for more than the panel can show, and
  never asks for more than the cap when locked.

Call it on the render thread with the EGL context current. If the platform
rejects the request, the previous pacing stays. On non-Android hosts the call is
a no-op that still updates the state, which is what the host tests exercise.

## What "guaranteed FPS boost" would require

A guarantee would mean controlling Roblox's frame time. That means one of:

1. Hooking Roblox's render loop and changing its work — injection. Out of scope,
   and the reason this project is not a cheat client.
2. Running Roblox inside Ginger's process and replacing its EGL surface. That is
   the VirtualApp route: it needs every Roblox native library, its Java runtime,
   and signature/offset discovery for a Luau VM with no exported symbols. See
   `docs/ROBLOX_APK_ANALYSIS.md`.
3. Shipping a modified Roblox build. Not redistributable.

None of those are done here. What Ginger does guarantee is narrower and true:
the preloader will not add unbounded work to a frame, a bad module cannot hang
the tick, and every quality knob the UI shows is wired to code that reads it.

## Measuring on a device

1. Launch Roblox through Ginger with the `Balanced` profile.
2. Open **Perf** and record FPS, p95 frame time, resolution scale, and thermal
   status for 60 seconds in a fixed scene.
3. Switch to `Potato` and repeat.
4. Compare p95, not average FPS. A profile that raises the average while making
   the 95th percentile worse has made the experience worse.

The frame graph in the app reads `ginger_copy_frames`, which is a real
180-sample ring of reported frame times, not a synthetic animation.
