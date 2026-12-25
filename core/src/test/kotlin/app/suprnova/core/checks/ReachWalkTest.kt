package app.suprnova.core.checks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.time.measureTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does the walk find each part that the direction keys of the remote never reach? */
class ReachWalkTest : ScreenChecks() {
    @Composable
    private fun Button(name: String, more: Modifier = Modifier, first: Boolean = false) {
        val focus = remember { FocusRequester() }
        Box(more.testTag(name).focusRequester(focus).size(60.dp, 40.dp).clickable { })
        if (first) LaunchedEffect(Unit) { focus.requestFocus() }
    }

    private fun faults(screen: String, content: @Composable () -> Unit) =
        measureLayout(Device.TV, null, setOf("settings_notice"), listOf(ScreenState("state", screen, null) { content() })).faults.map { it.substringAfter("as drawn: ") }

    @Composable
    private fun Screen(name: String, content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().testTag("screen:$name")) { content() }

    @Composable
    private fun Settings(downWorks: Boolean = true, saveTakesFocus: Boolean = true, first: Boolean = true) = Screen("settings_form") {
        Column {
            Row(Modifier.onPreviewKeyEvent { !downWorks && it.key == Key.DirectionDown }) {
                Button("username", first = first)
                Button("password")
            }
            Row {
                Button("save", Modifier.focusProperties { canFocus = saveTakesFocus })
                Button("cancel")
            }
        }
    }

    @Test
    fun aScreenPassesWhoseButtonsAreAllReached() = assertEquals(emptyList<String>(), faults("settings_form") { Settings() })

    @Test
    fun aButtonThatTheRemoteDoesNotReachIsNamed() {
        val never = "the direction keys never reach"
        assertEquals(listOf("$never `save`"), faults("settings_form") { Settings(saveTakesFocus = false) })
        assertEquals(listOf("$never `save`", "$never `cancel`"), faults("settings_form") { Settings(downWorks = false) })
        assertEquals(
            listOf("nothing has the focus at first, so the remote reaches none of [`username`, `password`, `save`, `cancel`]"),
            faults("settings_form") { Settings(first = false) },
        )
    }

    @Test
    fun aTextFieldThatTheRemoteDoesNotReachIsNamed() = assertEquals(
        listOf("the direction keys never reach `password`", "the direction keys never reach `server_address`"),
        faults("settings_form") {
            Screen("settings_form") {
                Column {
                    Button("save", first = true)
                    val out = Modifier.focusProperties { canFocus = false }
                    BasicSecureTextField(rememberTextFieldState(), out.testTag("password").size(200.dp, 40.dp))
                    BasicTextField(rememberTextFieldState(), out.testTag("server_address").size(200.dp, 40.dp))
                }
            }
        },
    )

    @Test
    fun theWalkGoesOnThroughAnElementWithoutAName() = assertEquals(emptyList<String>(), faults("settings_form") {
        Screen("settings_form") {
            Column {
                Button("username", first = true)
                Box(Modifier.size(60.dp, 40.dp).focusable())
                Button("save")
            }
        }
    })

    /** The parts below an open panel have their own state. In the state of the panel nobody has to reach them. */
    @Test
    fun onlyThePartsOfTheOpenPanelCount() = assertEquals(emptyList<String>(), faults("live_details") {
        Screen("live_grid") { Button("program_1_1", Modifier.focusProperties { canFocus = false }) }
        Box(Modifier.offset(600.dp, 0.dp).testTag("screen:live_details")) {
            Column { Button("watch", first = true); Button("schedule") }
        }
    })

    @Test
    fun aKeyThatOpensAnotherScreenDoesNotEndTheWalk() {
        assertEquals(emptyList<String>(), faults("live_topics") {
            var menu by remember { mutableStateOf(false) }
            if (menu) Screen("live_menu") { Button("menu_live_tv", first = true) }
            else Screen("live_topics") {
                Column(Modifier.onPreviewKeyEvent { event -> (event.key == Key.DirectionRight).also { if (it) menu = true } }) {
                    Button("region", first = true)
                    Button("topic_sports")
                    Button("topic_radio")
                }
            }
        })
    }

    /** Live TV has the most parts: 10 topics, 8 chips, and 7 channels with 6 programs each. */
    @Test
    fun theLargestScreenReportsItsTime() {
        val took = measureTime {
            val found = faults("live_grid") {
                Box(Modifier.testTag("screen:live_topics")) { Column { for (topic in 1..10) Button("topic_$topic", first = topic == 1) } }
                Box(Modifier.offset(100.dp, 0.dp).testTag("screen:live_time")) { Row { for (chip in 1..8) Button("chip_$chip") } }
                Box(Modifier.offset(100.dp, 60.dp).testTag("screen:live_grid")) {
                    Column {
                        for (row in 1..7) Row {
                            Box(Modifier.testTag("channel_$row").size(120.dp, 40.dp))
                            for (cell in 1..6) Button("program_${row}_$cell", if (row == 7 && cell == 6) Modifier.focusProperties { canFocus = false } else Modifier)
                        }
                    }
                }
            }
            // One part out of reach makes the walk try every key on every part.
            assertTrue("$found", found == listOf("the direction keys never reach `program_7_6`"))
        }
        println("Live TV with 60 parts, each with four keys: $took")
    }
}
