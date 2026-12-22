package com.ginger.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSanitizeTest {
    @Test
    fun unknownQualityFallsBackToBalancedInsteadOfUltra() {
        val s = Settings(quality = "Potato ").sanitized()
        assertEquals("Balanced", s.quality)
        assertEquals(2, s.qualityTier)
    }

    @Test
    fun rangeValuesAreClamped() {
        val s = Settings(fpsCap = 5_000, resolutionScale = 4f, fontScale = 9f).sanitized()
        assertEquals(Settings.FPS_CAP_MAX, s.fpsCap)
        assertEquals(Settings.RESOLUTION_MAX, s.resolutionScale)
        assertEquals(Settings.FONT_SCALE_MAX, s.fontScale)
        val low = Settings(fpsCap = 1, resolutionScale = 0f, fontScale = 0f).sanitized()
        assertEquals(Settings.FPS_CAP_MIN, low.fpsCap)
        assertEquals(Settings.RESOLUTION_MIN, low.resolutionScale)
        assertEquals(Settings.FONT_SCALE_MIN, low.fontScale)
    }

    @Test
    fun enumeratedChoicesThatDoNotExistAreReplaced() {
        val s = Settings(
            launchMode = "shizuku", navPosition = "middle", density = "huge",
            background = "gradient2", accent = "teal", profiles = "  ", profileId = "",
        ).sanitized()
        assertEquals("inproc", s.launchMode)
        assertEquals("left", s.navPosition)
        assertEquals("comfortable", s.density)
        assertEquals("solid", s.background)
        assertEquals("ember", s.accent)
        assertEquals("main", s.profiles)
        assertEquals("main", s.profileId)
    }

    @Test
    fun validSettingsSurviveUntouched() {
        val good = Settings(
            fpsCap = 120, resolutionScale = 0.75f, quality = "Low", launchMode = "external",
            navPosition = "top", density = "compact", background = "gradient", accent = "mint",
            fontScale = 1.2f, profiles = "main,fast", profileId = "fast",
        )
        assertEquals(good, good.sanitized())
    }

    @Test
    fun effectiveCapIsUnlimitedOnlyWhenUnlockIsOn() {
        assertTrue(Settings(fpsUnlock = true, fpsCap = 60).effectiveCap == 0)
        assertTrue(Settings(fpsUnlock = false, fpsCap = 90).effectiveCap == 90)
    }
}
