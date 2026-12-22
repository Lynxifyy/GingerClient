package com.ginger.client.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text has to stay readable on every surface the theme uses, including all four accents. */
class ContrastTest {
    private fun channel(v: Float): Double {
        val c = v.toDouble()
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    private fun luminance(c: Color): Double =
        0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    private fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    @Test
    fun bodyAndHintTextMeetAaOnEverySurface() {
        val surfaces = mapOf(
            "Bg" to GColor.Bg, "Surface" to GColor.Surface, "Card" to GColor.Card,
            "CardHi" to GColor.CardHi, "Field" to GColor.Field,
        )
        val text = mapOf("Text" to GColor.Text, "Mid" to GColor.Mid, "Low" to GColor.Low)
        for ((fgName, fg) in text) {
            for ((bgName, bg) in surfaces) {
                val r = ratio(fg, bg)
                assertTrue("$fgName on $bgName is $r:1, below 4.5:1", r >= 4.5)
            }
        }
    }

    @Test
    fun primaryButtonTextIsReadableOnEveryAccent() {
        val onAccent = Color(0xFF16100B)
        for (accent in Accents.all) {
            val r = ratio(onAccent, accent.color)
            assertTrue("${accent.name} button text is $r:1", r >= 4.5)
        }
    }
}
