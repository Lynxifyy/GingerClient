package com.ginger.client.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged

fun Modifier.onWidthChanged(onWidth: (Int) -> Unit): Modifier = onSizeChanged { onWidth(it.width) }

/**
 * Tap plus horizontal drag, x in px.
 *
 * The callbacks are read through [rememberUpdatedState]: a slider inside a lazy list is
 * reused for a different row, and a `pointerInput(Unit)` block would otherwise keep
 * writing into the first row's state forever.
 */
fun Modifier.dragX(onTap: (Float) -> Unit, onStart: (Float) -> Unit, onDrag: (Float) -> Unit, onEnd: () -> Unit): Modifier = composed {
    val tap by rememberUpdatedState(onTap)
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    this
        .pointerInput(Unit) { detectTapGestures { tap(it.x) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { start(it.x) },
                onDragEnd = { end() },
                onDragCancel = { end() },
            ) { change, _ ->
                change.consume()
                drag(change.position.x)
            }
        }
}
