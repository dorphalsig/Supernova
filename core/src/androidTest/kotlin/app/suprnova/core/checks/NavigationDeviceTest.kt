package app.suprnova.core.checks

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does the navigation test wait for an app on the emulator, which starts its own activity? `OwnActivityTest` does the same without one. */
@RunWith(AndroidJUnit4::class)
class NavigationDeviceTest {
    private var scenario: ActivityScenario<ComponentActivity>? = null

    private inner class App : AppUnderTest {
        override val content = null
        override fun calls() = null
        override fun answer(row: ActionRow) = Unit
        override fun arrange(row: ActionRow, hand: Hand) {
            if (row.condition.isNotEmpty()) throw NotPossible("the fake provider has no “${row.condition}”")
            scenario?.close()
            scenario = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
                activity.setContent {
                    var asked by remember { mutableStateOf(false) }
                    var done by remember { mutableStateOf(false) }
                    if (asked) LaunchedEffect(Unit) { delay(300); done = true }
                    Box(Modifier.fillMaxSize().testTag(if (done) "screen:loading" else "screen:setup_form")) {
                        if (!done) Box(Modifier.testTag("continue").size(100.dp, 48.dp).clickable { asked = true })
                    }
                }
            }
        }
    }

    @After
    fun close() { scenario?.close() }

    private fun row(id: String, action: String, part: String, next: String, condition: String = "") =
        ActionRow(id, "tablet", "setup_form", action, part, condition, "submit", "Finished", next, "", "T00")

    @Test
    fun anAppWithItsOwnActivityIsAwaited() {
        val rows = listOf(row("R1", "choose", "continue", "loading"), row("R2", "back", "", "app_closed"), row("R3", "choose", "continue", "stays", "Wrong login"))
        val report = playNavigation(Device.TABLET, "T00", null, { true }, 5.seconds, rows) { App() }
        assertEquals(emptyList<String>(), report.faults)
        assertEquals(listOf("R1", "R2"), report.played)
        assertEquals(mapOf("R3" to "the fake provider has no “Wrong login”"), report.leftOut)
        assertEquals(1, playNavigation(Device.TABLET, "T00", null, { it.id == "R1" }, ZERO, rows) { App() }.faults.size)
    }
}
