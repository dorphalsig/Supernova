package app.suprnova.core.checks

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.graphics.withTranslation
import app.suprnova.core.R
import java.io.File
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ScreenChecks")

/**
 * The settings that the checks need. A test class of a screen extends this class and has no Robolectric setting of its own.
 * The checks set size, language and font size of the screen for each drawing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h772dp-land-xhdpi")
abstract class ScreenChecks

/** 105 characters. 99% of the channel names in the provider's export are no longer than that. */
const val LONG_NAME = "Norda International News and Documentary Channel for the whole Region of Ostholm, Velm and Tarnau HD 1080"

/**
 * An example state of a screen. [name] is the name of its Figma frame, such as `15g`, or an own one if it has no frame.
 * [longNames] draws the same with [LONG_NAME] as every channel name and program title. It is null only if the screen shows neither.
 * [open] leads to the state after the first drawing, for example to an open panel.
 */
class ScreenState(
    val name: String,
    val screen: String,
    val longNames: (@Composable () -> Unit)?,
    val open: Hand.() -> Unit = {},
    val content: @Composable () -> Unit,
)

/** What a layout test has measured. */
class LayoutReport internal constructor(val faults: List<String>, val drawn: Int, val compared: Int, val pictures: List<File>, val took: Duration)

private enum class Form(val text: String, val language: String = "en-rUS", val fontScale: Float = 1f) {
    AS_DRAWN("as drawn"), LONG_LANGUAGE("long language", language = "en-rXA"), LONG_NAMES("long names"), LARGE_FONT("font 1.5", fontScale = 1.5f)
}

private data class Drawing(val state: ScreenState, val area: Area, val form: Form) {
    override fun toString() = "${state.name} (${state.screen}), $area, ${form.text}"
}

private val TV_SIZE = Area(960.0, 540.0)
private val TABLET_SIZES = listOf(Area(1280.0, 772.0), Area(800.0, 1252.0), Area(960.0, 572.0), Area(600.0, 932.0))

/**
 * Draws all [states] in all sizes and forms of `screen-tests.md`, does the six checks on each, and compares each with its frame.
 * On the TV it also walks each state with the direction keys, see [ReachWalk]. For that a state gives the focus to a part, as the app does.
 *
 * It compares all rows of `layout.csv` for [task], or for all tasks if it is null, and only those of [screens] if they are given. Each of
 * their frames needs a state with its name. [places] is false for a part of a screen: then only sizes are compared.
 * A picture of each state is saved in `build/screen-pictures/`.
 */
fun checkLayout(device: Device, task: String?, screens: Set<String>? = null, states: List<ScreenState>, places: Boolean = true): LayoutReport {
    val report = measureLayout(device, task, screens, states, places)
    if (report.faults.isNotEmpty()) throw AssertionError("${report.faults.size} faults in the layout:\n" + report.faults.joinToString("\n"))
    return report
}

/** The same as [checkLayout], but returns the faults instead of failing. [table] is another one only in the tests of the checks. */
@OptIn(ExperimentalTestApi::class)
internal fun measureLayout(
    device: Device, task: String?, screens: Set<String>?, states: List<ScreenState>, places: Boolean = true, table: List<LayoutRow> = ScreenTables.layout,
): LayoutReport {
    require(task != null || screens != null) { "Name a task or the screens" }
    val start = TimeSource.Monotonic.markNow()
    val ofDevice = table.filter { it.device == device.column }
    val rows = ofDevice.filter { (task == null || it.task == task) && (screens == null || it.screen in screens) }
    val faults = faultsOfStates(task, screens, states, ofDevice, rows).toMutableList()
    val drawings = states.flatMap { state -> drawingsOf(state, device, ofDevice) }
    val pictures = mutableListOf<File>()
    var compared = 0
    val words = mutableMapOf<Form, String>()
    // One window for all states of the same size and form, because a new one takes the most time.
    for ((screen, group) in drawings.groupBy { it.area to it.form }) {
        val (area, form) = screen
        var shown by mutableStateOf<Drawing?>(null)
        onScreenOf(device, area, 10.minutes, form.language, form.fontScale, content = {
            words[form] = stringResource(R.string.common_today)
            shown?.let { key(it) { Draw(it) } }
        }) {
            for (drawing in group) {
                val hand = Hand(this, device)
                val draw = {
                    shown = null
                    waitForIdle()
                    shown = drawing
                    waitForIdle()
                    hand.run(drawing.state.open)
                    waitForIdle()
                }
                try {
                    draw()
                    val measured = runOnIdle { measure(hand, device, drawing, rows, ofDevice, places) }
                    compared += measured.compared
                    measured.faults.mapTo(faults) { "$drawing: $it" }
                    if (form == Form.AS_DRAWN && area == sizeOfFrame(drawing.state, device, ofDevice)) pictures += picture(hand, device, drawing.state)
                    // Last, because the walk moves the focus and may scroll.
                    if (form == Form.AS_DRAWN && device == Device.TV) ReachWalk(hand, drawing.state.screen, draw).faults().mapTo(faults) { "$drawing: $it" }
                } catch (e: NotPossible) {
                    faults += "$drawing: ${e.message}"
                }
            }
        }
    }
    if (Form.LONG_LANGUAGE in words && words[Form.LONG_LANGUAGE] == words[Form.AS_DRAWN]) {
        faults += "en-XA shows the plain English text. The module of the test needs isPseudoLocalesEnabled for its debug build"
    }
    val report = LayoutReport(faults, drawings.size, compared, pictures, start.elapsedNow())
    log.info("Layout of {} {}: {} drawings, {} comparisons, {} faults, {}", device, screens ?: task, report.drawn, compared, faults.size, report.took)
    return report
}

/** Whether each frame has its state, and each state the screen of its frame. [ofDevice] are all rows of the device, [rows] those to compare. */
private fun faultsOfStates(task: String?, screens: Set<String>?, states: List<ScreenState>, ofDevice: List<LayoutRow>, rows: List<LayoutRow>): List<String> {
    val faults = mutableListOf<String>()
    if (states.map { it.name }.toSet().size != states.size) faults += "Two states have the same name"
    // Some screens have no frame. For them only the six checks run.
    if (rows.isEmpty() && screens == null) faults += "layout.csv has no row for $task"
    screens.orEmpty().filter { screen -> ofDevice.none { it.screen == screen } && ScreenTables.actions.none { it.screen == screen } }.forEach { faults += "Unknown screen $it" }
    rows.distinctBy { it.frame }.filter { row -> states.none { it.name == row.frame } }.forEach { faults += "${it.frame} (${it.screen}): no example state" }
    for (state in states) {
        val screen = ofDevice.find { it.frame == state.name }?.screen
        if (screen != null && screen != state.screen) faults += "${state.name}: the frame shows $screen, not ${state.screen}"
    }
    return faults
}

internal val Device.inputMode get() = if (this == Device.TV) androidx.compose.ui.input.InputMode.Keyboard else androidx.compose.ui.input.InputMode.Touch

private fun sizeOfFrame(state: ScreenState, device: Device, rows: List<LayoutRow>) =
    rows.find { it.frame == state.name }?.area ?: if (device == Device.TV) TV_SIZE else TABLET_SIZES.first()

private fun drawingsOf(state: ScreenState, device: Device, rows: List<LayoutRow>): List<Drawing> {
    val sizes = (listOf(sizeOfFrame(state, device, rows)) + if (device == Device.TV) emptyList() else TABLET_SIZES).distinct()
    val forms = Form.entries.filter { (it != Form.LONG_NAMES || state.longNames != null) && (it != Form.LARGE_FONT || device == Device.TABLET) }
    return sizes.flatMap { size -> forms.map { Drawing(state, size, it) } }
}

@Composable
private fun Draw(drawing: Drawing) = Box(Modifier.fillMaxSize().testTag(AREA)) {
    if (drawing.form == Form.LONG_NAMES) checkNotNull(drawing.state.longNames)() else drawing.state.content()
}

private class Measured(val faults: List<String>, val compared: Int)

private fun measure(hand: Hand, device: Device, drawing: Drawing, rows: List<LayoutRow>, allRows: List<LayoutRow>, places: Boolean): Measured {
    val everything = hand.all()
    val corner = everything.first { it.tag == AREA }
    val density = corner.layoutInfo.density.density
    check(abs(corner.size.width / density - drawing.area.width) < 1 && density == hand.compose.density.density) {
        "The window of the test does not have the size ${drawing.area} or has another density. The test class must extend ScreenChecks"
    }
    // The screen, and the menus and dialogs in windows in front of it.
    val nodes = corner.all() + everything.filter { it.root !== corner.root }
    val parts = nodes.filter { it.isPart }.map { Part(it, corner, density) }
    val rules = ScreenRules(device, drawing.state.screen, drawing.area, parts)
    val faults = mutableListOf<String>()
    if (drawing.state.screen !in nodes.mapNotNull { it.screenName }) faults += "no element has the tag screen:${drawing.state.screen}"
    faults += rules.overlaps() + rules.offScreen() + rules.cutParts() + rules.cutTexts(nodes) + rules.touchTargets() + rules.actionsWithoutName(nodes) + rules.roomForContent()

    var compared = 0
    if (drawing.form == Form.AS_DRAWN) for (row in rows.filter { it.frame == drawing.state.name }) {
        val ownSize = row.area == drawing.area
        if (!ownSize && drawing.area !in row.otherSizes) continue
        // Below an open panel, the screen may have a part of the same name, such as `title`. Then the one of the row's screen counts.
        val named = parts.filter { it.name == row.part }
        val found = named.filter { part -> part.node.above.any { it.screenName == row.screen } }.ifEmpty { named }
        if (found.size != 1) {
            faults += if (found.isEmpty()) "`${row.part}` is missing" else "`${row.part}` is there ${found.size} times"
            continue
        }
        compared++
        val part = found.single()
        val differences = if (ownSize) compareWithFrame(row, part.box, part.action != null, places) else compareOnOtherSize(
            row, part.box, drawing.area, places, allRows.find { it.frame == row.frame && it.part == "panel" }, parts.find { it.name == "panel" }?.box,
        )
        differences.mapTo(faults) { "`${row.part}`: $it" }
    }
    return Measured(faults, compared)
}

/** Saves what the screen shows. A picture of an element has only its own window, so those of menus and dialogs are drawn over it. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.picture(hand: Hand, device: Device, state: ScreenState): File {
    val file = File("build/screen-pictures/${device.column}-${state.name}.png")
    file.parentFile?.mkdirs()
    val bitmap = onNodeWithTag(AREA, useUnmergedTree = true).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
    runOnIdle {
        val canvas = Canvas(bitmap)
        for (window in hand.windows().drop(1)) {
            val corner = IntArray(2).also(window.view::getLocationOnScreen)
            canvas.withTranslation(corner[0].toFloat(), corner[1].toFloat()) { window.view.draw(this) }
        }
    }
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return file
}
