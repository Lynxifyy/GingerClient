package com.ginger.client

import android.view.MotionEvent

/**
 * Java half of `libginger_menu.so`, the Dear ImGui overlay compiled from
 * `native/ginger_core/src/menu`.
 *
 * The library is loaded lazily and independently of `libginger.so`: any process that
 * wants the menu can load it, forward touches with [handle], and read the open state.
 * Touches are queued natively, so [handle] is safe to call from the input thread while
 * the GL thread is rendering.
 */
object NativeMenu {
    val loaded: Boolean = runCatching {
        System.loadLibrary("ginger_menu")
        true
    }.getOrElse { false }

    private external fun nativeTouch(action: Int, pointer: Int, x: Float, y: Float)
    private external fun nativeSetOpen(open: Boolean)
    private external fun nativeIsOpen(): Boolean

    val isOpen: Boolean get() = loaded && nativeIsOpen()

    fun setOpen(open: Boolean) {
        if (loaded) nativeSetOpen(open)
    }

    /** Forwards every pointer of [event] in the form the native side expects. */
    fun handle(event: MotionEvent) {
        if (!loaded) return
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_MOVE) {
            for (i in 0 until event.pointerCount) {
                nativeTouch(action, event.getPointerId(i), event.getX(i), event.getY(i))
            }
            return
        }
        val index = event.actionIndex
        nativeTouch(action, event.getPointerId(index), event.getX(index), event.getY(index))
    }
}
