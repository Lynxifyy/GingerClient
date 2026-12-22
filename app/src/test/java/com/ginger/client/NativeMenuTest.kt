package com.ginger.client

import org.junit.Assert.assertFalse
import org.junit.Test

class NativeMenuTest {
    @Test
    fun withoutTheLibraryEveryCallIsANoOp() {
        assertFalse("libginger_menu.so cannot load in a JVM test", NativeMenu.loaded)
        NativeMenu.setOpen(true)
        assertFalse(NativeMenu.isOpen)
    }
}
