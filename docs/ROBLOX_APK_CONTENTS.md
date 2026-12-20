# Roblox APK inventory used by the in-process host

This is the APK that was installed on the x86_64 API 35 emulator while bringing
up `RobloxGuestActivity`. The extracted tree is **not committed**; native
libraries alone are 304 MB. Reproduce it with:

```bash
scripts/inspect-roblox-apk.sh /path/to/roblox.apk /workspace/roblox-apk
```

## Package

| Field | Value |
|---|---|
| package | `com.roblox.client` |
| version | `2.748.1527` (versionCode `22294`) |
| minSdk / targetSdk | 26 / 35 |
| APK SHA-256 | `6674ca356ed366c3b30f03112c859422e22cb436c850a48a04b6598f35fad786` |
| source used here | Aptoide full APK (`/tmp/roblox_full.apk`) |

The APK contains one `AndroidManifest.xml`, `classes.dex`, `classes2.dex`,
`classes3.dex`, 605 asset files, 1,401 resource files, and three native ABIs.

## Native libraries

`MainGameActivity` declares `android.app.lib_name=roblox`, so the engine entry
point is `libroblox.so`. The full APK ships these libraries for each ABI:

| ABI | `libroblox.so` | helper libraries |
|---|---:|---|
| `arm64-v8a` | 108,843,056 B | `libbacktrace-native.so`, `libdatastore_shared_counter.so`, `libimage_processing_util_jni.so`, `librenderscript-toolkit.so`, `libsurface_util_jni.so`, `libtrampoline.so`, `libzstd-jni-1.5.7-6.so` |
| `armeabi-v7a` | 72,751,332 B | same seven names |
| `x86_64` | 118,268,784 B | same seven names |

There is no `libc++_shared.so` in the APK. The seven helpers are mapped globally
first (in dependency order) and `libroblox.so` is loaded by `GameActivity`; that
is exactly what `RobloxNativeLoader` does. On a split install the same files
live in the ABI config APK instead of the base APK, so the loader reads every
`pkg.apks` entry.

## Activities and services that matter to the host

- `com.roblox.client.startup.MainGameActivity` — game activity, `lib_name=roblox`,
  theme `@style/Theme.Roblox` (`0x7f13029f`), `exported=false`.
- `com.roblox.client.startup.ActivitySplash` — exported splash entry.
- `com.roblox.client.ActivityNativeMain` — native main activity.
- `com.roblox.client.RobloxWebActivity`, `NotificationStreamActivity`,
  `captcha.ActivityFunCaptcha`, `IncomingCallActivity` — secondary UI.
- `com.roblox.client.RobloxApplication` (or the startup variant) — application
  class created by `Instrumentation.newApplication` before the activity.
- Widget receiver and `androidx.work` services run in the same process and call
  `AppWidgetManager` / `JobScheduler` with Roblox's package name. The guest UID
  is Ginger's, so those calls throw `SecurityException`; they are nonessential
  and are ignored in `GingerApplication` instead of killing the game.

## Permissions the guest lifecycle actually needs

The manifest declares the same normal permissions as Roblox for the host
activity. The two that caused real failures during bring-up were:

- `android.permission.DETECT_SCREEN_CAPTURE` — Roblox registers a screen-capture
  observer from the activity; without it `onCreate` throws `SecurityException`
  on Android 14+.
- `android.permission.READ_BASIC_PHONE_STATE` / `USE_FULL_SCREEN_INTENT` /
  `DISABLE_KEYGUARD` / `RECEIVE_BOOT_COMPLETED` — lifecycle and notification
  paths that Roblox calls during startup.

Camera, microphone, contacts and billing remain runtime/user permissions; the
guest can start and reach the sign-in screen without granting them.

## What “in-process” means here

The host attaches Roblox's `MainGameActivity` to a window token owned by
`RobloxGuestActivity`, using Roblox's dex, resources and application object.
`libroblox.so` is extracted and `dlopen`ed inside the Ginger process. This is an
activity host, not code injection into a running Roblox process and not an
anti-cheat bypass. The guest still uses Roblox's own login, rendering and
networking; Ginger only supplies the process, window and lifecycle.
