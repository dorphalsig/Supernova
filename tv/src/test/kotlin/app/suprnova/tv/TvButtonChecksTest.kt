package app.suprnova.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Do the checks measure a button of the TV library without its focus scale, and does the remote reach it? */
class TvButtonChecksTest : ScreenChecks() {
    private fun state(x: Int, pressed: MutableList<String>) = ScreenState("test", "settings_notice", longNames = null, open = { choose("retry"); hold("row_1") }) {
        val focus = remember { FocusRequester() }
        Box(Modifier.fillMaxSize().testTag("screen:settings_notice")) {
            Button({ pressed += "choose" }, Modifier.offset(x.dp, 100.dp).testTag("retry").focusRequester(focus).size(100.dp, 40.dp)) { Text("Retry") }
            Surface({ }, Modifier.offset(48.dp, 200.dp).testTag("row_1").size(200.dp, 48.dp), onLongClick = { pressed += "hold" }) { Text("Row", fontSize = 16.sp) }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }

    @Test
    fun theFocusScaleDoesNotCount() {
        val pressed = mutableListOf<String>()
        // At the very edge, the scale of a focused button of 100 dp would go 5 dp beyond the screen.
        checkLayout(Device.TV, null, setOf("settings_notice"), listOf(state(860, pressed)))
        assertEquals(listOf("choose", "hold"), pressed.take(2))
        val wrong = assertThrows(AssertionError::class.java) { checkLayout(Device.TV, null, setOf("settings_notice"), listOf(state(864, pressed))) }
        assertTrue(wrong.message, "`retry` goes over the right edge of the screen" in wrong.message!!)
    }
}
