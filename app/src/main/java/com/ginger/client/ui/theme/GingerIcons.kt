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

    val Launch: ImageVector by lazy { icon("Launch", "M 4.5 16.5 c -1.5 1.26 -2 5 -2 5 s 3.74 -0.5 5 -2 c 0.71 -0.84 0.7 -2.13 -0.09 -2.91 a 2.18 2.18 0 0 0 -2.91 -0.09 z", "M 12 15 l -3 -3 a 22 22 0 0 1 2 -3.95 A 12.88 12.88 0 0 1 22 2 c 0 2.72 -0.78 7.5 -6 11 a 22.35 22.35 0 0 1 -4 2 z", "M 9 12 H 4 s 0.55 -3.03 2 -4 c 1.62 -1.08 5 0 5 0", "M 12 15 v 5 s 3.03 -0.55 4 -2 c 1.08 -1.62 0 -5 0 -5") }
    val Luau: ImageVector by lazy { icon("Luau", "M 8 7 l -5 5 l 5 5", "M 16 7 l 5 5 l -5 5", "M 13.5 5 l -3 14") }
    val Studio: ImageVector by lazy { icon("Studio", "M 12 2.5 l 8.5 4.5 v 10 L 12 21.5 L 3.5 17 V 7 z", "M 12 12 l 8.5 -5", "M 12 12 v 9.5", "M 12 12 L 3.5 7") }
    val Account: ImageVector by lazy { icon("Account", "M 12 11 a 4 4 0 1 0 0 -8 a 4 4 0 0 0 0 8 z", "M 4 21 v -2 a 4 4 0 0 1 4 -4 h 8 a 4 4 0 0 1 4 4 v 2") }
    val Info: ImageVector by lazy { icon("Info", "M 12 21 a 9 9 0 1 0 0 -18 a 9 9 0 0 0 0 18 z", "M 12 11 v 5.5", "M 12 7.6 v 0.01") }
    val Settings: ImageVector by lazy { icon("Settings", "M 4 7 h 9", "M 17 7 h 3", "M 4 17 h 3", "M 11 17 h 9", "M 15 4.5 v 5", "M 9 14.5 v 5") }
    val Close: ImageVector by lazy { icon("Close", "M 6 6 l 12 12", "M 18 6 L 6 18") }
    val Check: ImageVector by lazy { icon("Check", "M 5 12.5 l 4.5 4.5 L 19 7.5") }
    val Chevron: ImageVector by lazy { icon("Chevron", "M 9 6 l 6 6 l -6 6") }
    val Search: ImageVector by lazy { icon("Search", "M 11 18 a 7 7 0 1 0 0 -14 a 7 7 0 0 0 0 14 z", "M 20.5 20.5 L 16 16") }
    val Bolt: ImageVector by lazy { icon("Bolt", "M 13 2.5 L 5 13.5 h 6 l -1 8 l 8 -11 h -6 l 1 -8 z") }
    val Plus: ImageVector by lazy { icon("Plus", "M 12 5 v 14", "M 5 12 h 14") }
    val Download: ImageVector by lazy { icon("Download", "M 12 4 v 11", "M 7 11 l 5 5 l 5 -5", "M 5 20 h 14") }
    val Folder: ImageVector by lazy { icon("Folder", "M 3.5 7.5 a 2 2 0 0 1 2 -2 h 4 l 2 2.5 h 7 a 2 2 0 0 1 2 2 v 7.5 a 2 2 0 0 1 -2 2 h -13 a 2 2 0 0 1 -2 -2 z") }
    val Shield: ImageVector by lazy { icon("Shield", "M 12 3 l 7.5 3 v 5.5 c 0 4.5 -3.2 8.2 -7.5 9.5 c -4.3 -1.3 -7.5 -5 -7.5 -9.5 V 6 z") }
    val Palette: ImageVector by lazy { icon("Palette", "M 12 3 a 9 9 0 1 0 0 18 c 1.4 0 2 -1 1.5 -2.2 c -0.6 -1.4 0.2 -2.8 1.7 -2.8 H 17 a 4 4 0 0 0 4 -4 c 0 -4.4 -4 -9 -9 -9 z", "M 7.5 11.5 v 0.01", "M 10 7.5 v 0.01", "M 14.5 7.5 v 0.01") }
    val Gauge: ImageVector by lazy { icon("Gauge", "M 3.5 17 a 9 9 0 1 1 17 0", "M 12 17 l 4 -6", "M 12 17 v 0.01") }
    val Terminal: ImageVector by lazy { icon("Terminal", "M 4 5.5 h 16 a 1 1 0 0 1 1 1 v 11 a 1 1 0 0 1 -1 1 H 4 a 1 1 0 0 1 -1 -1 v -11 a 1 1 0 0 1 1 -1 z", "M 7 10 l 3 2.5 L 7 15", "M 12.5 15 H 17") }
    val Copy: ImageVector by lazy { icon("Copy", "M 9 9 h 10 a 1 1 0 0 1 1 1 v 10 a 1 1 0 0 1 -1 1 H 9 a 1 1 0 0 1 -1 -1 V 10 a 1 1 0 0 1 1 -1 z", "M 5 15 H 4.5 a 1 1 0 0 1 -1 -1 V 4.5 a 1 1 0 0 1 1 -1 H 14 a 1 1 0 0 1 1 1 V 5") }
    val Logout: ImageVector by lazy { icon("Logout", "M 10 4 H 5.5 a 1 1 0 0 0 -1 1 v 14 a 1 1 0 0 0 1 1 H 10", "M 15 8 l 4 4 l -4 4", "M 19 12 H 9.5") }
    val Edit: ImageVector by lazy { icon("Edit", "M 4 20 l 1 -4.5 L 16.5 4 a 2 2 0 0 1 3 3 L 8 18.5 z", "M 14.5 6 l 3.5 3.5") }
    val Play: ImageVector by lazy { icon("Play", "M 7 4.5 v 15 l 12.5 -7.5 z") }
    val Refresh: ImageVector by lazy { icon("Refresh", "M 20 12 a 8 8 0 1 0 -2.4 5.7", "M 20 5 v 5 h -5") }
    val Cube: ImageVector by lazy { icon("Cube", "M 12 2.5 l 8.5 4.5 v 10 L 12 21.5 L 3.5 17 V 7 z") }
    val Layers: ImageVector by lazy { icon("Layers", "M 12 3 l 9 5 l -9 5 l -9 -5 z", "M 3 12.5 l 9 5 l 9 -5", "M 3 16.5 l 9 5 l 9 -5") }
    val Back: ImageVector by lazy { icon("Back", "M 15 6 l -6 6 l 6 6") }
    val ChevronDown: ImageVector by lazy { icon("ChevronDown", "M 6 9 l 6 6 l 6 -6") }
    val Bell: ImageVector by lazy { icon("Bell", "M 6 16.5 V 11 a 6 6 0 1 1 12 0 v 5.5 l 1.5 2 h -15 z", "M 10 21 h 4") }
    val Cursor: ImageVector by lazy { icon("Cursor", "M 6 4 l 12 7 l -5.5 1.5 L 10 18 z") }
    val Move: ImageVector by lazy { icon("Move", "M 12 3 v 18", "M 3 12 h 18", "M 9 6 l 3 -3 l 3 3", "M 9 18 l 3 3 l 3 -3", "M 6 9 l -3 3 l 3 3", "M 18 9 l 3 3 l -3 3") }
    val Scale: ImageVector by lazy { icon("Scale", "M 14 4 h 6 v 6", "M 20 4 l -7 7", "M 10 20 H 4 v -6", "M 4 20 l 7 -7") }
    val Stop: ImageVector by lazy { icon("Stop", "M 7 7 h 10 v 10 H 7 z") }
    val Verified: ImageVector by lazy { icon("Verified", "M 12 21 a 9 9 0 1 0 0 -18 a 9 9 0 0 0 0 18 z", "M 8.5 12.2 l 2.4 2.4 l 4.6 -4.9") }
    val Logo: ImageVector by lazy { icon("Logo", "M 18.6 7.4 A 8 8 0 1 0 20 12 h -7") }
    val GitHub: ImageVector by lazy {
        ImageVector.Builder("GitHub", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = PathParser().parsePathString(
                    "M 12 0.297 c -6.63 0 -12 5.373 -12 12 c 0 5.303 3.438 9.8 8.205 11.385 c 0.6 0.113 0.82 -0.258 0.82 -0.577 c 0 -0.285 -0.01 -1.04 -0.015 -2.04 c -3.338 0.724 -4.042 -1.61 -4.042 -1.61 C 4.422 18.07 3.633 17.7 3.633 17.7 c -1.087 -0.744 0.084 -0.729 0.084 -0.729 c 1.205 0.084 1.838 1.236 1.838 1.236 c 1.07 1.835 2.809 1.305 3.495 0.998 c 0.108 -0.776 0.417 -1.305 0.76 -1.605 c -2.665 -0.3 -5.466 -1.332 -5.466 -5.93 c 0 -1.31 0.465 -2.38 1.235 -3.22 c -0.135 -0.303 -0.54 -1.523 0.105 -3.176 c 0 0 1.005 -0.322 3.3 1.23 c 0.96 -0.267 1.98 -0.399 3 -0.405 c 1.02 0.006 2.04 0.138 3 0.405 c 2.28 -1.552 3.285 -1.23 3.285 -1.23 c 0.645 1.653 0.24 2.873 0.12 3.176 c 0.765 0.84 1.23 1.91 1.23 3.22 c 0 4.61 -2.805 5.625 -5.475 5.92 c 0.42 0.36 0.81 1.096 0.81 2.22 c 0 1.606 -0.015 2.896 -0.015 3.286 c 0 0.315 0.21 0.69 0.825 0.57 C 20.565 22.092 24 17.592 24 12.297 c 0 -6.627 -5.373 -12 -12 -12",
                ).toNodes(),
                fill = SolidColor(Color.Black),
            )
        }.build()
    }
    val Sort: ImageVector by lazy { icon("Sort", "M 4 7 h 9", "M 4 12 h 6", "M 4 17 h 3", "M 17 6 v 12", "M 14 15 l 3 3 l 3 -3") }
    val Script: ImageVector by lazy { icon("Script", "M 7 3 h 7 l 4 4 v 14 H 7 z", "M 14 3 v 4 h 4", "M 10 12 h 5", "M 10 16 h 5") }
    val Globe: ImageVector by lazy { icon("Globe", "M 12 21 a 9 9 0 1 0 0 -18 a 9 9 0 0 0 0 18 z", "M 3 12 h 18", "M 12 3 c 2.5 2.6 3.7 5.6 3.7 9 s -1.2 6.4 -3.7 9 c -2.5 -2.6 -3.7 -5.6 -3.7 -9 S 9.5 5.6 12 3 z") }
    val Trash: ImageVector by lazy { icon("Trash", "M 4 7 h 16", "M 10 11 v 6", "M 14 11 v 6", "M 6 7 l 1 13 h 10 l 1 -13", "M 9 7 V 4 h 6 v 3") }
    val Expand: ImageVector by lazy { icon("Expand", "M 4 9 V 4 h 5", "M 20 9 V 4 h -5", "M 4 15 v 5 h 5", "M 20 15 v 5 h -5") }
    val Wifi: ImageVector by lazy { icon("Wifi", "M 5 12.5 a 10 10 0 0 1 14 0", "M 8.2 15.7 a 5.5 5.5 0 0 1 7.6 0", "M 12 19 v 0.01") }
    val Moon: ImageVector by lazy { icon("Moon", "M 20 14.5 A 8.5 8.5 0 0 1 9.5 4 A 8.5 8.5 0 1 0 20 14.5 z") }
    val Sun: ImageVector by lazy { icon("Sun", "M 12 16.5 a 4.5 4.5 0 1 0 0 -9 a 4.5 4.5 0 0 0 0 9 z", "M 12 2.5 v 2", "M 12 19.5 v 2", "M 2.5 12 h 2", "M 19.5 12 h 2", "M 5 5 l 1.5 1.5", "M 17.5 17.5 L 19 19", "M 19 5 l -1.5 1.5", "M 6.5 17.5 L 5 19") }
    val Eye: ImageVector by lazy { icon("Eye", "M 2.5 12 S 6 5.5 12 5.5 S 21.5 12 21.5 12 S 18 18.5 12 18.5 S 2.5 12 2.5 12 z", "M 12 15 a 3 3 0 1 0 0 -6 a 3 3 0 0 0 0 6 z") }
    val Sparkles: ImageVector by lazy { icon("Sparkles", "M 12 3 l 1.5 4.5 L 18 9 l -4.5 1.5 L 12 15 l -1.5 -4.5 L 6 9 l 4.5 -1.5 z", "M 18 15 l 0.8 2.2 L 21 18 l -2.2 0.8 L 18 21 l -0.8 -2.2 L 15 18 l 2.2 -0.8 z") }
    val Camera: ImageVector by lazy { icon("Camera", "M 4 8.5 h 3 l 1.5 -2 h 7 L 17 8.5 h 3 a 1 1 0 0 1 1 1 v 8 a 1 1 0 0 1 -1 1 H 4 a 1 1 0 0 1 -1 -1 v -8 a 1 1 0 0 1 1 -1 z", "M 12 16 a 3 3 0 1 0 0 -6 a 3 3 0 0 0 0 6 z") }
    val Code: ImageVector by lazy { icon("Code", "M 8 7 l -5 5 l 5 5", "M 16 7 l 5 5 l -5 5") }
    val Save: ImageVector by lazy { icon("Save", "M 5 4 h 11 l 3 3 v 13 H 5 z", "M 8 4 v 5 h 7 V 4", "M 8 20 v -6 h 8 v 6") }
    val Undo: ImageVector by lazy { icon("Undo", "M 9 7 L 4 12 l 5 5", "M 4 12 h 10 a 5 5 0 0 1 0 10 h -3") }
    val Redo: ImageVector by lazy { icon("Redo", "M 15 7 l 5 5 l -5 5", "M 20 12 H 10 a 5 5 0 0 0 0 10 h 3") }
    val Rotate: ImageVector by lazy { icon("Rotate", "M 20 12 a 8 8 0 1 1 -2.4 -5.7", "M 20 5 v 5 h -5") }
    val Light: ImageVector by lazy { icon("Light", "M 9 18 h 6", "M 10 21 h 4", "M 12 3 a 6 6 0 0 0 -3.5 10.9 c 0.6 0.5 1 1.2 1 2.1 h 5 c 0 -0.9 0.4 -1.6 1 -2.1 A 6 6 0 0 0 12 3 z") }
    val Sound: ImageVector by lazy { icon("Sound", "M 4 9.5 h 4 l 5 -4 v 13 l -5 -4 H 4 z", "M 16.5 8.5 a 5 5 0 0 1 0 7", "M 19 6 a 8.5 8.5 0 0 1 0 12") }
    val Model: ImageVector by lazy { icon("Model", "M 4 7 l 4 -3 l 4 3 l -4 3 z", "M 12 7 l 4 -3 l 4 3 l -4 3 z", "M 8 14 l 4 -3 l 4 3 l -4 3 z") }
    val Terrain: ImageVector by lazy { icon("Terrain", "M 3 18 l 5 -9 l 4 6 l 3 -4 l 6 7 z", "M 3 20 h 18") }
    val Grid: ImageVector by lazy { icon("Grid", "M 4 4 h 7 v 7 H 4 z", "M 13 4 h 7 v 7 h -7 z", "M 4 13 h 7 v 7 H 4 z", "M 13 13 h 7 v 7 h -7 z") }
    val Wrench: ImageVector by lazy { icon("Wrench", "M 14.5 6.5 a 4 4 0 1 0 5 5 L 21 10 l -2.5 -2.5 z", "M 13 11 L 4 20 l -1 -1 l 9 -9") }
    val Rocket: ImageVector by lazy { icon("Rocket", "M 12 3 c 3 2 4.5 5 4.5 8.5 L 14 15 h -4 l -2.5 -3.5 C 7.5 8 9 5 12 3 z", "M 9.5 15 L 8 20 l 4 -2", "M 14.5 15 L 16 20 l -4 -2") }
    val Keyboard: ImageVector by lazy { icon("Keyboard", "M 3 7 h 18 a 1 1 0 0 1 1 1 v 8 a 1 1 0 0 1 -1 1 H 3 a 1 1 0 0 1 -1 -1 V 8 a 1 1 0 0 1 1 -1 z", "M 6 11 h 0.01", "M 10 11 h 0.01", "M 14 11 h 0.01", "M 18 11 h 0.01", "M 7 15 h 10") }
    val Layout: ImageVector by lazy { icon("Layout", "M 4 4 h 16 v 16 H 4 z", "M 9 4 v 16", "M 9 10 h 11") }
    val Star: ImageVector by lazy { icon("Star", "M 12 3 l 2.7 5.5 l 6 0.9 l -4.3 4.2 l 1 6 l -5.4 -2.8 L 6.6 19.6 l 1 -6 L 3.3 9.4 l 6 -0.9 z") }
    val Heart: ImageVector by lazy { icon("Heart", "M 12 20 s -7 -4.5 -7 -9.5 A 4 4 0 0 1 12 7 a 4 4 0 0 1 7 3.5 C 19 15.5 12 20 12 20 z") }
    val PanelLeft: ImageVector by lazy { icon("PanelLeft", "M 3 4 h 18 v 16 H 3 z", "M 9 4 v 16") }
    val PanelRight: ImageVector by lazy { icon("PanelRight", "M 3 4 h 18 v 16 H 3 z", "M 15 4 v 16") }
    val PanelTop: ImageVector by lazy { icon("PanelTop", "M 3 4 h 18 v 16 H 3 z", "M 3 9 h 18") }
    val PanelBottom: ImageVector by lazy { icon("PanelBottom", "M 3 4 h 18 v 16 H 3 z", "M 3 15 h 18") }
}
