package com.ginger.client.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged

fun Modifier.onWidthChanged(onWidth: (Int) -> Unit): Modifier = onSizeChanged { onWidth(it.width) }

/** Tap plus horizontal drag, x in px. */
fun Modifier.dragX(onTap: (Float) -> Unit, onStart: (Float) -> Unit, onDrag: (Float) -> Unit, onEnd: () -> Unit): Modifier = this
    .pointerInput(Unit) { detectTapGestures { onTap(it.x) } }
    .pointerInput(Unit) {
        detectDragGestures(onDragStart = { onStart(it.x) }, onDragEnd = onEnd, onDragCancel = onEnd) { c, _ -> c.consume(); onDrag(c.position.x) }
    }
