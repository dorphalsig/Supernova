package app.suprnova.core.checks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does the measurement give the size and place that the screen has? */
class PartsTest : ScreenChecks() {
    private fun measured(content: @androidx.compose.runtime.Composable () -> Unit): Map<String, Part> {
        var parts = emptyMap<String, Part>()
        runComposeUiTest {
            setContent { Box(Modifier.testTag(AREA)) { content() } }
            waitForIdle()
            parts = runOnIdle {
                val all = onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().single().all()
                all.filter { it.isPart }.map { Part(it, all.first { it.tag == AREA }, density.density) }.associateBy { it.name }
            }
        }
        return parts
    }

    @Test
    fun aBoxHasItsPlaceAndSizeAndTheScaleInsideDoesNotCount() {
        val parts = measured {
            Box(Modifier.absoluteOffset(40.dp, 60.dp).testTag("plain").size(200.dp, 48.dp))
            Box(Modifier.absoluteOffset(300.dp, 60.dp).testTag("scaled").scale(1.1f).size(100.dp, 40.dp).clickable { })
        }
        assertEquals(Box(40.0, 60.0, 200.0, 48.0), parts.getValue("plain").box)
        assertEquals(Box(300.0, 60.0, 100.0, 40.0), parts.getValue("scaled").box)
        assertEquals(null, parts.getValue("plain").action)
        assertTrue(parts.getValue("scaled").action != null)
    }

    /** With graphics that only guess, every letter would be as wide as the font is high, or 1 pixel. */
    @Test
    fun aTextHasTheWidthOfItsLetters() {
        val style = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
        val parts = measured {
            BasicText("iiiiiiiiii", Modifier.testTag("narrow"), style)
            BasicText("mmmmmmmmmm", Modifier.padding(top = 100.dp).testTag("wide"), style)
        }
        assertEquals(26.0, parts.getValue("wide").box.height, 0.5)
        // Roboto: i is 0.243 of the font size wide, m is 0.876.
        assertEquals(48.5, parts.getValue("narrow").box.width, 2.0)
        assertEquals(175.0, parts.getValue("wide").box.width, 3.0)
    }

    /**
     * Five texts of layout.csv with the font of their Figma frame. Is a text as large in Compose as in the frame, so that the tolerance of
     * 3 dp is enough? The largest difference on 2026-12-25 was MEASURED dp.
     */
    @Test
    fun textsAreAsLargeAsInFigma() {
        val texts = listOf(
            Triple("15", "title", "Welcome to Suprnova"), Triple("16", "title", "Loading your catalog"), Triple("16", "line_channels", "Channels"),
            Triple("09c", "title", "Forgot PIN"), Triple("17q", "version", "Version 1.0"),
        )
        fun style(part: String) = when (part) {
            "title" -> TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium)
            "version" -> TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
            else -> TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        }.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
        val parts = measured { for ((frame, part, text) in texts) BasicText(text, Modifier.testTag("$frame $part"), style(part)) }
        val differences = texts.map { (frame, part, text) ->
            val now = parts.getValue("$frame $part").box
            val figma = ScreenTables.layout.first { it.frame == frame && it.part == part && it.device == "tv" }.box
            println("$text: ${dp(now.width)} x ${dp(now.height)} dp, in Figma ${dp(figma.width)} x ${dp(figma.height)} dp")
            maxOf(kotlin.math.abs(now.width - figma.width), kotlin.math.abs(now.height - figma.height))
        }
        assertTrue("$differences", differences.all { it <= 1.0 })
    }
}
