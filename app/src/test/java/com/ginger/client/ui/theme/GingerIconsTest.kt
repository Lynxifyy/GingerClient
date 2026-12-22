package com.ginger.client.ui.theme

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The icon set is authored as raw SVG path data, and a compact arc such as
 * `a9 9 0 1117 0` is read by Compose as one number instead of two flags plus a
 * coordinate. That draws a stray stroke instead of an icon, so both the parse
 * and the spelling are pinned here.
 */
class GingerIconsTest {

    private val icons: Map<String, ImageVector> = GI::class.java.methods
        .filter { it.parameterCount == 0 && it.returnType == ImageVector::class.java }
        .associate { it.name to (it.invoke(GI) as ImageVector) }

    @Test
    fun everyIconParsesIntoPaths() {
        assertTrue("expected the full icon set", icons.size >= 40)
        icons.forEach { (name, vector) ->
            val nodes = countNodes(vector.root)
            assertTrue("$name has no path nodes", nodes >= 2)
            assertEquals("$name viewport width", 24f, vector.defaultWidth.value, 0.001f)
            assertEquals("$name viewport height", 24f, vector.defaultHeight.value, 0.001f)
        }
    }

    private fun countNodes(group: VectorGroup): Int = group.sumOf { node ->
        when (node) {
            is VectorPath -> node.pathData.size
            is VectorGroup -> countNodes(node)
            else -> 0
        }
    }

    @Test
    fun arcFlagsAreSeparated() {
        val source = File("src/main/java/com/ginger/client/ui/theme/GingerIcons.kt")
        assertTrue("run the test from the app module", source.isFile)
        // An arc whose flags are glued to a coordinate, e.g. "0 1117 0" or "0 100-18".
        val compact = Regex("""[aA]\s*-?[\d.]+\s+-?[\d.]+\s+-?[\d.]+\s*[01]{2}""")
        val offenders = source.readLines().filter { compact.containsMatchIn(it) }
        assertFalse("compact arc flags in:\n" + offenders.joinToString("\n"), offenders.isNotEmpty())
    }
}
