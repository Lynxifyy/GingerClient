package com.ginger.client.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `nativeStats` grew two trailing doubles (shaders, sharpen) so the host compositor can
 * follow a Luau module toggle. Decoding must keep working against a preloader that only
 * sends the original fifteen, because a stale `.so` must not blank the HUD.
 */
class StatsDecodeTest {

    private fun row(size: Int): DoubleArray {
        val raw = DoubleArray(size) { it.toDouble() }
        if (size > 2) raw[2] = 14.5 // frame_ms
        if (size > 4) raw[4] = 61.0 // fps
        if (size > 5) raw[5] = 0.75 // resolution_scale
        return raw
    }

    @Test
    fun reads_governor_output() {
        val s = NativeBridge.Stats.from(row(17))
        assertEquals(0.75f, s.resolutionScale, 0.0001f)
        assertEquals(6, s.fpsCap)
        assertEquals(14.5, s.frameMs, 0.0001)
        assertEquals(14, s.smoothness)
        assertTrue(s.shaders)
        assertTrue(s.sharpen)
    }

    @Test
    fun shader_toggles_decode_as_booleans() {
        val raw = row(17)
        raw[15] = 0.0
        raw[16] = 1.0
        val s = NativeBridge.Stats.from(raw)
        assertFalse(s.shaders)
        assertTrue(s.sharpen)
    }

    @Test
    fun old_payload_defaults_to_shaders_on() {
        val s = NativeBridge.Stats.from(row(15))
        assertEquals(0.75f, s.resolutionScale, 0.0001f)
        assertTrue(s.shaders)
        assertTrue(s.sharpen)
    }

    @Test
    fun short_payload_is_defaults() {
        val s = NativeBridge.Stats.from(row(5))
        assertEquals(NativeBridge.Stats(), s)
        assertEquals(NativeBridge.Stats(), NativeBridge.Stats.from(null))
    }
}
