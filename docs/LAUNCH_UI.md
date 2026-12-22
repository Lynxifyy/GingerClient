# Launch UI (in-process host)

Three independent screens in `app/src/main/java/com/ginger/client/host/inproc/launch/`.
`RobloxGuestActivity` only coordinates them.

| File | What it is |
|---|---|
| `LaunchLoadingScreen.kt` | Loading screen. `GingerFillView` draws the transparent, outlined ginger and fills it from the bottom (liquid, clipped to the silhouette). Percent, one status line, two quick links. Failed and done states recolour it. |
| `LaunchLogScreen.kt` + `LaunchLogModel.kt` | Log screen: level and stage-tag rows, All/Info/Warnings/Errors filters, result summary, root cause block, session facts, Open Roblox / Copy / Share / Save / Logcat / Close. Two panes on wide screens, stacked on narrow ones. |
| `MiniLogcat.kt` | Floating live logcat: level chips, text filter, pause, clear, copy, expand. Falls back to the launch log when the device hides logcat. |
| `LaunchUi.kt` | Shared tokens (match `GColor`), drawn glyphs, button helpers. |

Assets (generated from `GingerIcon/source/ginger_512_transparent.png`, same canvas size so they align):
`drawable-nodpi/ginger_silhouette.png`, `ginger_outline.png`, `ginger_glow.png`.

The old loading screen tinted `ginger_mark.png`, which has an opaque dark disc behind the icon, so it rendered as a flat grey circle.
