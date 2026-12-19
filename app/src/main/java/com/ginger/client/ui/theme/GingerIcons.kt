package com.ginger.client.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Ginger icon set: 24 grid, 1.6 stroke, round caps. Plain path data, tint with Icon(tint = ...). */
object GI {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { d ->
                addPath(
                    pathData = PathParser().parsePathString(d).toNodes(),
                    stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Launch: ImageVector by lazy { icon("Launch", "M4.5 16.5c-1.5 1.26-2 5-2 5s3.74-.5 5-2c.71-.84.7-2.13-.09-2.91a2.18 2.18 0 0 0-2.91-.09z", "M12 15l-3-3a22 22 0 0 1 2-3.95A12.88 12.88 0 0 1 22 2c0 2.72-.78 7.5-6 11a22.35 22.35 0 0 1-4 2z", "M9 12H4s.55-3.03 2-4c1.62-1.08 5 0 5 0", "M12 15v5s3.03-.55 4-2c1.08-1.62 0-5 0-5") }
    val Luau: ImageVector by lazy { icon("Luau", "M8 7l-5 5 5 5", "M16 7l5 5-5 5", "M13.5 5l-3 14") }
    val Studio: ImageVector by lazy { icon("Studio", "M12 2.5l8.5 4.5v10L12 21.5 3.5 17V7z", "M12 12l8.5-5", "M12 12v9.5", "M12 12L3.5 7") }
    val Account: ImageVector by lazy { icon("Account", "M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z", "M4 21v-2a4 4 0 0 1 4-4h8a4 4 0 0 1 4 4v2") }
    val Info: ImageVector by lazy { icon("Info", "M12 21a9 9 0 100-18 9 9 0 000 18z", "M12 11v5.5", "M12 7.6v.01") }
    val Settings: ImageVector by lazy { icon("Settings", "M4 7h9", "M17 7h3", "M4 17h3", "M11 17h9", "M15 4.5v5", "M9 14.5v5") }
    val Close: ImageVector by lazy { icon("Close", "M6 6l12 12", "M18 6L6 18") }
    val Check: ImageVector by lazy { icon("Check", "M5 12.5l4.5 4.5L19 7.5") }
    val Chevron: ImageVector by lazy { icon("Chevron", "M9 6l6 6-6 6") }
    val Search: ImageVector by lazy { icon("Search", "M11 18a7 7 0 100-14 7 7 0 000 14z", "M20.5 20.5L16 16") }
    val Bolt: ImageVector by lazy { icon("Bolt", "M13 2.5L5 13.5h6l-1 8 8-11h-6l1-8z") }
    val Plus: ImageVector by lazy { icon("Plus", "M12 5v14", "M5 12h14") }
    val Download: ImageVector by lazy { icon("Download", "M12 4v11", "M7 11l5 5 5-5", "M5 20h14") }
    val Folder: ImageVector by lazy { icon("Folder", "M3.5 7.5a2 2 0 012-2h4l2 2.5h7a2 2 0 012 2v7.5a2 2 0 01-2 2h-13a2 2 0 01-2-2z") }
    val Shield: ImageVector by lazy { icon("Shield", "M12 3l7.5 3v5.5c0 4.5-3.2 8.2-7.5 9.5-4.3-1.3-7.5-5-7.5-9.5V6z") }
    val Palette: ImageVector by lazy { icon("Palette", "M12 3a9 9 0 100 18c1.4 0 2-1 1.5-2.2-.6-1.4.2-2.8 1.7-2.8H17a4 4 0 004-4c0-4.4-4-9-9-9z", "M7.5 11.5v.01", "M10 7.5v.01", "M14.5 7.5v.01") }
    val Gauge: ImageVector by lazy { icon("Gauge", "M3.5 17a9 9 0 1117 0", "M12 17l4-6", "M12 17v.01") }
    val Terminal: ImageVector by lazy { icon("Terminal", "M4 5.5h16a1 1 0 011 1v11a1 1 0 01-1 1H4a1 1 0 01-1-1v-11a1 1 0 011-1z", "M7 10l3 2.5L7 15", "M12.5 15H17") }
    val Copy: ImageVector by lazy { icon("Copy", "M9 9h10a1 1 0 011 1v10a1 1 0 01-1 1H9a1 1 0 01-1-1V10a1 1 0 011-1z", "M5 15H4.5a1 1 0 01-1-1V4.5a1 1 0 011-1H14a1 1 0 011 1V5") }
    val Logout: ImageVector by lazy { icon("Logout", "M10 4H5.5a1 1 0 00-1 1v14a1 1 0 001 1H10", "M15 8l4 4-4 4", "M19 12H9.5") }
    val Edit: ImageVector by lazy { icon("Edit", "M4 20l1-4.5L16.5 4a2 2 0 013 3L8 18.5z", "M14.5 6l3.5 3.5") }
    val Play: ImageVector by lazy { icon("Play", "M7 4.5v15l12.5-7.5z") }
    val Refresh: ImageVector by lazy { icon("Refresh", "M20 12a8 8 0 10-2.4 5.7", "M20 5v5h-5") }
    val Cube: ImageVector by lazy { icon("Cube", "M12 2.5l8.5 4.5v10L12 21.5 3.5 17V7z") }
    val Layers: ImageVector by lazy { icon("Layers", "M12 3l9 5-9 5-9-5z", "M3 12.5l9 5 9-5", "M3 16.5l9 5 9-5") }
    val Back: ImageVector by lazy { icon("Back", "M15 6l-6 6 6 6") }
    val ChevronDown: ImageVector by lazy { icon("ChevronDown", "M6 9l6 6 6-6") }
    val Bell: ImageVector by lazy { icon("Bell", "M6 16.5V11a6 6 0 1112 0v5.5l1.5 2h-15z", "M10 21h4") }
    val Cursor: ImageVector by lazy { icon("Cursor", "M6 4l12 7-5.5 1.5L10 18z") }
    val Move: ImageVector by lazy { icon("Move", "M12 3v18", "M3 12h18", "M9 6l3-3 3 3", "M9 18l3 3 3-3", "M6 9l-3 3 3 3", "M18 9l3 3-3 3") }
    val Scale: ImageVector by lazy { icon("Scale", "M14 4h6v6", "M20 4l-7 7", "M10 20H4v-6", "M4 20l7-7") }
    val Stop: ImageVector by lazy { icon("Stop", "M7 7h10v10H7z") }
    val Verified: ImageVector by lazy { icon("Verified", "M12 21a9 9 0 100-18 9 9 0 000 18z", "M8.5 12.2l2.4 2.4 4.6-4.9") }
    val Logo: ImageVector by lazy { icon("Logo", "M18.6 7.4A8 8 0 1020 12h-7") }
    val GitHub: ImageVector by lazy {
        ImageVector.Builder("GitHub", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = PathParser().parsePathString(
                    "M12 .297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385.6.113.82-.258.82-.577 0-.285-.01-1.04-.015-2.04-3.338.724-4.042-1.61-4.042-1.61C4.422 18.07 3.633 17.7 3.633 17.7c-1.087-.744.084-.729.084-.729 1.205.084 1.838 1.236 1.838 1.236 1.07 1.835 2.809 1.305 3.495.998.108-.776.417-1.305.76-1.605-2.665-.3-5.466-1.332-5.466-5.93 0-1.31.465-2.38 1.235-3.22-.135-.303-.54-1.523.105-3.176 0 0 1.005-.322 3.3 1.23.96-.267 1.98-.399 3-.405 1.02.006 2.04.138 3 .405 2.28-1.552 3.285-1.23 3.285-1.23.645 1.653.24 2.873.12 3.176.765.84 1.23 1.91 1.23 3.22 0 4.61-2.805 5.625-5.475 5.92.42.36.81 1.096.81 2.22 0 1.606-.015 2.896-.015 3.286 0 .315.21.69.825.57C20.565 22.092 24 17.592 24 12.297c0-6.627-5.373-12-12-12",
                ).toNodes(),
                fill = SolidColor(Color.Black),
            )
        }.build()
    }
    val Sort: ImageVector by lazy { icon("Sort", "M4 7h9", "M4 12h6", "M4 17h3", "M17 6v12", "M14 15l3 3 3-3") }
    val Script: ImageVector by lazy { icon("Script", "M7 3h7l4 4v14H7z", "M14 3v4h4", "M10 12h5", "M10 16h5") }
    val Globe: ImageVector by lazy { icon("Globe", "M12 21a9 9 0 100-18 9 9 0 000 18z", "M3 12h18", "M12 3c2.5 2.6 3.7 5.6 3.7 9s-1.2 6.4-3.7 9c-2.5-2.6-3.7-5.6-3.7-9S9.5 5.6 12 3z") }
    val Trash: ImageVector by lazy { icon("Trash", "M4 7h16", "M10 11v6", "M14 11v6", "M6 7l1 13h10l1-13", "M9 7V4h6v3") }
    val Expand: ImageVector by lazy { icon("Expand", "M4 9V4h5", "M20 9V4h-5", "M4 15v5h5", "M20 15v5h-5") }
    val Wifi: ImageVector by lazy { icon("Wifi", "M5 12.5a10 10 0 0114 0", "M8.2 15.7a5.5 5.5 0 017.6 0", "M12 19v.01") }
    val Moon: ImageVector by lazy { icon("Moon", "M20 14.5A8.5 8.5 0 019.5 4 8.5 8.5 0 1020 14.5z") }
    val Sun: ImageVector by lazy { icon("Sun", "M12 16.5a4.5 4.5 0 100-9 4.5 4.5 0 000 9z", "M12 2.5v2", "M12 19.5v2", "M2.5 12h2", "M19.5 12h2", "M5 5l1.5 1.5", "M17.5 17.5L19 19", "M19 5l-1.5 1.5", "M6.5 17.5L5 19") }
    val Eye: ImageVector by lazy { icon("Eye", "M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z", "M12 15a3 3 0 100-6 3 3 0 000 6z") }
    val Sparkles: ImageVector by lazy { icon("Sparkles", "M12 3l1.5 4.5L18 9l-4.5 1.5L12 15l-1.5-4.5L6 9l4.5-1.5z", "M18 15l.8 2.2L21 18l-2.2.8L18 21l-.8-2.2L15 18l2.2-.8z") }
    val Camera: ImageVector by lazy { icon("Camera", "M4 8.5h3l1.5-2h7L17 8.5h3a1 1 0 011 1v8a1 1 0 01-1 1H4a1 1 0 01-1-1v-8a1 1 0 011-1z", "M12 16a3 3 0 100-6 3 3 0 000 6z") }
    val Code: ImageVector by lazy { icon("Code", "M8 7l-5 5 5 5", "M16 7l5 5-5 5") }
    val Save: ImageVector by lazy { icon("Save", "M5 4h11l3 3v13H5z", "M8 4v5h7V4", "M8 20v-6h8v6") }
    val Undo: ImageVector by lazy { icon("Undo", "M9 7L4 12l5 5", "M4 12h10a5 5 0 010 10h-3") }
    val Redo: ImageVector by lazy { icon("Redo", "M15 7l5 5-5 5", "M20 12H10a5 5 0 000 10h3") }
    val Rotate: ImageVector by lazy { icon("Rotate", "M20 12a8 8 0 11-2.4-5.7", "M20 5v5h-5") }
    val Light: ImageVector by lazy { icon("Light", "M9 18h6", "M10 21h4", "M12 3a6 6 0 00-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0012 3z") }
    val Sound: ImageVector by lazy { icon("Sound", "M4 9.5h4l5-4v13l-5-4H4z", "M16.5 8.5a5 5 0 010 7", "M19 6a8.5 8.5 0 010 12") }
    val Model: ImageVector by lazy { icon("Model", "M4 7l4-3 4 3-4 3z", "M12 7l4-3 4 3-4 3z", "M8 14l4-3 4 3-4 3z") }
    val Terrain: ImageVector by lazy { icon("Terrain", "M3 18l5-9 4 6 3-4 6 7z", "M3 20h18") }
    val Grid: ImageVector by lazy { icon("Grid", "M4 4h7v7H4z", "M13 4h7v7h-7z", "M4 13h7v7H4z", "M13 13h7v7h-7z") }
    val Wrench: ImageVector by lazy { icon("Wrench", "M14.5 6.5a4 4 0 105 5L21 10l-2.5-2.5z", "M13 11L4 20l-1-1 9-9") }
    val Rocket: ImageVector by lazy { icon("Rocket", "M12 3c3 2 4.5 5 4.5 8.5L14 15h-4l-2.5-3.5C7.5 8 9 5 12 3z", "M9.5 15L8 20l4-2", "M14.5 15L16 20l-4-2") }
    val Keyboard: ImageVector by lazy { icon("Keyboard", "M3 7h18a1 1 0 011 1v8a1 1 0 01-1 1H3a1 1 0 01-1-1V8a1 1 0 011-1z", "M6 11h.01", "M10 11h.01", "M14 11h.01", "M18 11h.01", "M7 15h10") }
    val Layout: ImageVector by lazy { icon("Layout", "M4 4h16v16H4z", "M9 4v16", "M9 10h11") }
    val Star: ImageVector by lazy { icon("Star", "M12 3l2.7 5.5 6 .9-4.3 4.2 1 6-5.4-2.8L6.6 19.6l1-6L3.3 9.4l6-.9z") }
    val Heart: ImageVector by lazy { icon("Heart", "M12 20s-7-4.5-7-9.5A4 4 0 0112 7a4 4 0 017 3.5C19 15.5 12 20 12 20z") }
    val PanelLeft: ImageVector by lazy { icon("PanelLeft", "M3 4h18v16H3z", "M9 4v16") }
    val PanelRight: ImageVector by lazy { icon("PanelRight", "M3 4h18v16H3z", "M15 4v16") }
    val PanelTop: ImageVector by lazy { icon("PanelTop", "M3 4h18v16H3z", "M3 9h18") }
    val PanelBottom: ImageVector by lazy { icon("PanelBottom", "M3 4h18v16H3z", "M3 15h18") }
}
