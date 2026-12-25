package app.suprnova.core.checks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.time.Duration.Companion.ZERO
import org.junit.Assert.assertEquals
import org.junit.Test

/** Do keys and touches reach a menu or dialog that stands in a window of its own, and not what lies behind it? */
class MenuWindowTest : ScreenChecks() {
    /** A schedule with an open menu, whose only entry leads to the loading screen. */
    private inner class App(private val device: Device, private val dialog: Boolean) : AppUnderTest {
        private var screen by mutableStateOf("schedule_menu")

        override fun arrange(row: ActionRow, hand: Hand) = Unit
        override fun calls() = null
        override fun answer(row: ActionRow) = Unit

        override val content: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize().testTag(if (screen == "loading") "screen:loading" else "screen:schedule")) {
                if (screen != "loading") Box(Modifier.offset(0.dp, 400.dp).testTag("beside").size(200.dp, 100.dp).clickable { screen = "loading" })
                when {
                    screen != "schedule_menu" -> Unit
                    dialog -> Dialog({ screen = "schedule" }) { Menu() }
                    else -> Popup(offset = IntOffset(200, 100), onDismissRequest = { screen = "schedule" }, properties = PopupProperties(focusable = true)) { Menu() }
                }
            }
        }

        @Composable
        private fun Menu() = Box(Modifier.testTag("screen:schedule_menu")) {
            val focus = remember { FocusRequester() }
            Box(Modifier.testTag("menu_a").focusRequester(focus).size(200.dp, 48.dp).clickable { screen = "loading" })
            if (device == Device.TV) LaunchedEffect(Unit) { focus.requestFocus() }
        }
    }

    private fun row(id: String, action: String, part: String, next: String) = listOf("tv", "tablet").map { ActionRow(id, it, "schedule_menu", action, part, "", "", "", next, "", "T00") }

    private val rows = row("R1", "choose", "menu_a", "loading") + row("R2", "back", "", "schedule") + row("R3", "choose", "beside", "schedule").filter { it.device == "tablet" }

    private fun faults(device: Device, dialog: Boolean, table: List<ActionRow> = rows) = playNavigation(device, "T00", null, { true }, ZERO, table) { App(device, dialog) }.faults

    @Test
    fun backAndATapBesideCloseTheMenuAndTheScreenBehindGetsNeither() {
        for (device in Device.entries) for (dialog in listOf(false, true)) {
            assertEquals("$device, dialog: $dialog", emptyList<String>(), faults(device, dialog))
        }
    }

    @Test
    fun aMenuThatStaysOpenIsNamed() {
        val wrong = row("R2", "back", "", "loading") + rows.filter { it.id != "R2" }
        assertEquals(
            listOf("R2 schedule_menu: back: should lead to loading: the screen shows [schedule]"), faults(Device.TABLET, dialog = false, table = wrong),
        )
    }
}
