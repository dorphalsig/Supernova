package app.suprnova.core.checks

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Three screens: the settings with About, the schedule with its days, and the loading screen. */
private enum class Fault { NONE, WRONG_NEXT, NO_CALL, NO_ROW, NO_ROW_FOR_KEY, NO_TAG, STAYS_OPEN, OTHER_CALL }

private class SmallApp(private val device: Device, private val fault: Fault = Fault.NONE, private val delayed: Boolean = false) : AppUnderTest {
    private var screen by mutableStateOf("schedule")
    private val made = mutableListOf<String>()

    override fun calls() = made.takeUnless { delayed }

    override fun arrange(row: ActionRow, hand: Hand) {
        if (row.condition == "No provider") throw NotPossible("nobody can set up “${row.condition}”")
        hand.compose.runOnUiThread { screen = row.screen }
        hand.compose.waitForIdle()
    }

    override fun answer(row: ActionRow) {
        if (delayed) return
        check(row.then == "Loading")
        screen = "loading"
    }

    override val content: @Composable () -> Unit = {
        when (screen) {
            "schedule", "schedule_details" -> Page("schedule") {
                Part("program_1", hold = { made += "ScheduleViewModel.watch()" }) { 
                    if (fault == Fault.OTHER_CALL) made += "SettingsViewModel.deleteAccount()"
                    screen = if (fault == Fault.WRONG_NEXT) "loading" else "schedule_details"
                }
                var asked by remember { mutableStateOf(false) }
                if (asked) LaunchedEffect(Unit) { delay(500); screen = "loading" }
                Part("retry") {
                    if (fault != Fault.NO_CALL) made += "retry(CHANNELS)"
                    asked = delayed
                }
                if (fault == Fault.NO_ROW) Part("favorite") { }
                if (screen == "schedule_details" || fault == Fault.STAYS_OPEN) {
                    Box(Modifier.testTag("screen:schedule_details")) { Part("watch") { made += "watch(TitleId(1), null)"; screen = "loading" } }
                    BackHandler { if (fault != Fault.STAYS_OPEN) screen = "schedule" }
                }
            }
            "loading" -> Page("loading") {
                val activity = LocalActivity.current
                val dialog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { }
                Part("save_log") { dialog.launch("log.txt") }
                BackHandler { activity?.finish() }
            }
        }
    }

    @Composable
    private fun Page(name: String, content: @Composable () -> Unit) {
        val leftKey = Modifier.onKeyEvent { event ->
            (fault == Fault.NO_ROW_FOR_KEY && event.key == Key.DirectionLeft).also { if (it && event.type == KeyEventType.KeyDown) made += "chooseDay(1)" }
        }
        Box(Modifier.fillMaxSize().testTag("page:$name")) { Column(leftKey.testTag("screen:$name")) { content() } }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Part(name: String, hold: (() -> Unit)? = null, choose: () -> Unit) {
        val focus = remember { FocusRequester() }
        val tag = if (fault == Fault.NO_TAG && name == "retry") Modifier else Modifier.testTag(name)
        Box(tag.focusRequester(focus).size(200.dp, 48.dp).combinedClickable(onLongClick = hold, onClick = choose))
        if (device == Device.TV) LaunchedEffect(Unit) { if (name in setOf("program_1", "watch", "save_log")) focus.requestFocus() }
    }
}

class NavigationChecksTest : ScreenChecks() {
    private fun row(id: String, screen: String, action: String, part: String, next: String, call: String = "", then: String = "", condition: String = "") =
        listOf("tv", "tablet").map { ActionRow(id, it, screen, action, part, condition, call, then, next, "", "T00") }

    private val rows = listOf(
        row("R1", "schedule", "choose", "program_1", "schedule_details"),
        row("R2", "schedule", "hold", "program_1", "stays", call = "ScheduleViewModel.watch"),
        row("R3", "schedule", "choose", "retry", "loading", call = "retry(CHANNELS)", then = "Loading"),
        row("R4", "schedule", "back", "", "app_closed"),
        row("R5", "schedule_details", "choose", "watch", "loading", call = "watch"),
        row("R6", "schedule_details", "back", "", "schedule"),
        row("R7", "loading", "choose", "save_log", "android"),
        row("R8", "loading", "back", "", "app_closed"),
    ).flatten()

    private fun play(device: Device, fault: Fault, table: List<ActionRow> = rows) =
        playNavigation(device, "T00", null, { true }, ZERO, table) { SmallApp(device, fault) }

    @Test
    fun aRightAppPasses() {
        for (device in Device.entries) {
            val report = play(device, Fault.NONE)
            assertEquals("$device", emptyList<String>(), report.faults)
            assertEquals("$device", 8, report.played.size)
        }
    }

    private fun assertFaults(fault: Fault, vararg expected: String, device: Device = Device.TV, table: List<ActionRow> = rows) {
        val faults = play(device, fault, table).faults
        assertTrue("$faults", faults.size == expected.size && expected.all { text -> faults.any { it.startsWith(text) } })
    }

    @Test
    fun aWrongNextScreenFails() = assertFaults(Fault.WRONG_NEXT, "R1 schedule: choose program_1: should lead to schedule_details: the screen shows [loading]")

    @Test
    fun aMissingCallFails() = assertFaults(Fault.NO_CALL, "R3 schedule: choose retry: retry(CHANNELS) was not called. Called: nothing")

    @Test
    fun aCallThatTheRowDoesNotNameFails() = assertFaults(Fault.OTHER_CALL, "R1 schedule: choose program_1: calls [SettingsViewModel.deleteAccount()], which the row does not name")

    @Test
    fun anActionWithoutARowFails() {
        assertFaults(Fault.NO_ROW, "schedule: choose `favorite` has no row in actions.csv")
        assertFaults(Fault.NO_ROW, "schedule: choose `favorite` has no row in actions.csv", device = Device.TABLET)
        assertFaults(
            Fault.NO_ROW_FOR_KEY, "schedule: key_left calls [chooseDay(1)], but has no row", "schedule_details: key_left calls [chooseDay(1)], but has no row",
            "loading: key_left calls [chooseDay(1)], but has no row",
        )
        assertFaults(Fault.NONE, "schedule: hold `program_1` has no row in actions.csv", device = Device.TABLET, table = rows.filter { it.id != "R2" })
    }

    @Test
    fun anActionWithoutATagFails() = assertFaults(
        Fault.NO_TAG, "schedule: an element in `screen:schedule` has an action but no test tag",
        "schedule_details: an element in `screen:schedule` has an action but no test tag", "R3 schedule: choose retry: `retry` is not on the screen",
    )

    @Test
    fun aRowThatNothingReachesFails() = assertFaults(
        Fault.NONE, "R9 schedule: choose old_button: `old_button` is not on the screen", "R10 schedule: choose program_1, No provider: nobody can set up “No provider”",
        table = rows + row("R9", "schedule", "choose", "old_button", "stays") + row("R10", "schedule", "choose", "program_1", "stays", condition = "No provider"),
    )

    @Test
    fun anOpenPanelInFrontOfTheNextScreenFails() = assertFaults(
        Fault.STAYS_OPEN, "R1", "R2", "R3", "R4", "R6 schedule_details: back: should lead to schedule: [schedule_details] is open too",
        table = rows.filter { it.device == "tablet" }, device = Device.TABLET,
    )

    /** An app that answers by itself after a while, as on the emulator. */
    @Test
    fun theTestWaitsForAnAppThatNeedsTime() {
        val only = { row: ActionRow -> row.id == "R3" }
        assertEquals(listOf("R3"), playNavigation(Device.TV, "T00", null, only, 5.seconds, rows) { SmallApp(Device.TV, delayed = true) }.played)
    }

    @Test
    fun callsAreComparedByNameAndByValuesWhereTheTableHasSome() {
        val made = listOf("LiveTvViewModel.leave()", "PinViewModel.open(SETTINGS)", "finishMove(true)")
        assertEquals(null, missingCall("leave, PinViewModel.open", made))
        assertEquals(null, missingCall("finishMove(true)", made))
        assertEquals("finishMove(false)", missingCall("leave, finishMove(false)", made))
        assertEquals("SettingsViewModel.open", missingCall("SettingsViewModel.open", made))
    }
}
