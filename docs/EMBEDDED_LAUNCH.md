# Embedded launch: Roblox inside Ginger

Ginger can run Roblox inside its own window instead of switching to the Roblox app.
This is the second patch. The first patch (new UI) works without it.

## How it works

```
Ginger app process                        Shizuku service (shell or root)
┌───────────────────────────┐             ┌──────────────────────────────┐
│ Game page: SurfaceView    │             │ HostService                  │
│   ▲ frames                │  binder     │  am start --display N        │
│ VirtualDisplay (public)   │◄───────────►│  IInputManager.inject...     │
│ RobloxHost                │             │  pidof / force-stop          │
└───────────────────────────┘             └──────────────────────────────┘
              ▲ frames                                   │ launches
              └──────────────── Roblox (own process) ◄───┘ onto display N
```

1. `RobloxHost` creates a `VirtualDisplay` (public API) whose output is the Game page's `SurfaceView`.
2. A Shizuku user service starts Roblox on that display. Starting another app's activity on a display you own requires `START_ANY_ACTIVITY`, which Ginger does not have but the shell does.
3. Touches on the `SurfaceView` are scaled to display pixels and injected into that display by the same service, since injecting input needs `INJECT_EVENTS`.
4. If anything is missing, Ginger falls back to opening the Roblox app (Settings > Advanced > Launch mode).

Roblox is **not** modified, repackaged or loaded into Ginger's process.

## Native libraries

This path needs **no** Roblox `.so` files. Roblox stays installed; Android loads
its own ABI splits in Roblox's process, and Ginger only owns the display and the
input channel. `docs/ROBLOX_APK_ANALYSIS.md` inventories the current bundle
(`libroblox.so` + seven support libraries) and explains why in-process hosting
would be a different, non-shippable project.

## Requirements

- Shizuku running (wireless debugging, or root) and Ginger granted access. Shizuku needs re-starting after a reboot when it runs over wireless debugging.
- Android 10 or newer (multi-display launch). Tested design target: Android 13/14.
- Roblox installed.

## Known limits

- **60 Hz.** Virtual displays refresh at 60 Hz, so FPS unlock above 60 does not apply in embedded mode.
- **No text input yet.** Android does not attach an on-screen keyboard to a virtual display, so Roblox chat cannot be typed into.
- Gamepads and mouse are not forwarded, only touch and Back.
- Frame stats in the Perf panel measure Ginger's own display, not the Roblox display.
- The native engine still cannot hook the Roblox process. This patch changes where Roblox runs, not what Ginger can do to it.

## Not verified on a device

This was written without a device or the Roblox APK. Check, in this order:

1. `Shizuku.bindUserService` connects (Launch page shows the step "Connecting to Shizuku").
2. `createVirtualDisplay` succeeds and `am start --display N` prints `Status: ok`. If it prints a security or "not allowed" error, the OS build blocks launching on untrusted displays and the code falls back to external launch.
3. Roblox renders into the Game page and touches register.
4. Leaving and re-entering the Game page keeps the session alive.
5. Stop and "Roblox closed" detection (`pidof`, polled every 2 s).

Debug with `adb logcat | grep -i -E "ginger|shizuku|display"`.
