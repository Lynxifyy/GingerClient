package com.ginger.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RobloxApiTest {
    @Test
    fun cookiePrefixAndAttributesAreStripped() {
        assertEquals("A1B2C3", RobloxApi.cleanCookie(".ROBLOSECURITY=A1B2C3"))
        assertEquals("A1B2C3", RobloxApi.cleanCookie("  .ROBLOSECURITY=A1B2C3; Path=/; Secure  "))
        assertEquals("A1B2C3", RobloxApi.cleanCookie("A1B2C3"))
        assertEquals("abc==", RobloxApi.cleanCookie(".ROBLOSECURITY=abc==; Domain=.roblox.com"))
        assertEquals("", RobloxApi.cleanCookie("   "))
    }

    @Test
    fun placeIdIsReadFromIdsAndLinks() {
        assertEquals(9205878776L, ExperienceStore.parsePlaceId("9205878776"))
        assertEquals(1818L, ExperienceStore.parsePlaceId("https://www.roblox.com/games/1818/Classic-Crossroads"))
        assertEquals(4483381587L, ExperienceStore.parsePlaceId("roblox://placeId=4483381587"))
        assertNull(ExperienceStore.parsePlaceId("not a place"))
        assertNull(ExperienceStore.parsePlaceId(""))
    }
}
