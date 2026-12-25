package com.ginger.client.host

import com.ginger.client.host.inproc.RobloxFlavor
import com.ginger.client.host.inproc.RobloxFlavors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Both Roblox distributions share `com.roblox.client`, so the installer decides. */
class RobloxFlavorTest {
    @Test
    fun playInstallIsSplitAndRecognised() {
        assertEquals(RobloxFlavor.Play, RobloxFlavors.classify(RobloxFlavors.PLAY_INSTALLER, 3))
    }

    @Test
    fun amazonInstallIsUniversalAndRecognised() {
        for (installer in RobloxFlavors.AMAZON_INSTALLERS) {
            assertEquals(RobloxFlavor.Amazon, RobloxFlavors.classify(installer, 0))
        }
    }

    @Test
    fun sideloadedApkIsUniversalNotPlay() {
        assertEquals(RobloxFlavor.Universal, RobloxFlavors.classify(null, 0))
        assertEquals(RobloxFlavor.Universal, RobloxFlavors.classify("", 0))
        assertEquals(RobloxFlavor.Universal, RobloxFlavors.classify("com.example.sideload", 0))
    }

    @Test
    fun thirdPartyStoreWithSplitsIsOther() {
        assertEquals(RobloxFlavor.Other, RobloxFlavors.classify("com.huawei.appmarket", 2))
    }

    @Test
    fun abiChoicePrefersTheDeviceOrderAndFallsBackToWhatIsInstalled() {
        val phone = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        assertEquals("arm64-v8a", RobloxFlavors.chooseAbi(phone, setOf("arm64-v8a", "armeabi-v7a")))
        // Amazon Fire build on a 64-bit phone: only 32-bit code ships.
        assertEquals("armeabi-v7a", RobloxFlavors.chooseAbi(phone, setOf("armeabi-v7a")))
        val old = listOf("armeabi-v7a", "armeabi")
        assertEquals("armeabi-v7a", RobloxFlavors.chooseAbi(old, setOf("armeabi-v7a")))
        // Nothing installed for a device ABI: report the device's own first choice.
        assertEquals("arm64-v8a", RobloxFlavors.chooseAbi(phone, emptySet()))
        assertNull(RobloxFlavors.chooseAbi(listOf("mips"), emptySet()))
    }

    @Test
    fun descriptionNamesTheDistributionAndLayout() {
        assertEquals(
            "Amazon Appstore · armeabi-v7a · universal APK · com.amazon.venezia",
            RobloxFlavors.describe(RobloxFlavor.Amazon, "com.amazon.venezia", "armeabi-v7a", 0),
        )
        assertEquals(
            "Google Play · arm64-v8a · 3 split APKs · com.android.vending",
            RobloxFlavors.describe(RobloxFlavor.Play, "com.android.vending", "arm64-v8a", 3),
        )
    }
}
