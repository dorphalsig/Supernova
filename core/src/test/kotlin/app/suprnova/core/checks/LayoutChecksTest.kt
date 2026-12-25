package app.suprnova.core.checks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import android.graphics.BitmapFactory
import app.suprnova.core.R
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Do the layout checks pass a right screen, and do they name the part that is wrong? */
class LayoutChecksTest : ScreenChecks() {
    private val frameSize = Area(1280.0, 772.0)

    @Composable
    private fun Part(name: String, x: Double, y: Double, width: Double, height: Double, more: Modifier = Modifier, content: @Composable () -> Unit = {}) =
        Box(Modifier.offset(x.dp, y.dp).wrapFromCorner().testTag(name).size(width.dp, height.dp).then(more)) { content() }

    private fun screen(name: String, screen: String = "live_grid", long: (@Composable () -> Unit)? = null, open: Hand.() -> Unit = {}, content: @Composable () -> Unit) =
        ScreenState(name, screen, long?.let { { Screen(screen, it) } }, open) { Screen(screen, content) }

    @Composable
    private fun Screen(name: String, content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().testTag("screen:$name")) { content() }

    private fun row(frame: String, horizontal: String, vertical: String, box: Box, part: String = "part") = LayoutRow(
        frame, "tablet", "schedule", part, frameSize, box, horizontal, vertical, over = false, mayCut = false,
        otherSizes = listOf(Area(800.0, 1252.0), Area(600.0, 932.0)), task = "T00",
    )

    /** Place and width of a part on a screen of the given width, as each horizontal rule wants it. */
    private val rules: Map<String, (Double) -> Pair<Double, Double>> = mapOf(
        "start" to { _ -> 40.0 to 200.0 },
        "end" to { w -> w - 240 to 200.0 },
        "fill" to { w -> 40.0 to w - 80 },
        "center" to { w -> min(660.0, w).let { w / 2 - it / 2 to it } },
        "center_begin" to { w -> w / 2 - 200 to 120.0 },
        "begin" to { _ -> 40.0 to 120.0 },
        "start_half" to { w -> 0.0 to min(500.0, w / 2) },
        "end_half" to { w -> min(500.0, w / 2).let { w - it to it } },
        "in_panel" to { w -> 20.0 to min(500.0, w / 2) - 40 },
        "row" to { _ -> 100.0 to 150.0 },
    )

    private fun ruleState(rule: String, name: String, place: (Double) -> Pair<Double, Double>) = screen(name, "schedule") {
        BoxWithConstraints {
            val width = maxWidth.value.toDouble()
            val (x, w) = place(width)
            if (rule == "in_panel") Part("panel", 0.0, 0.0, min(500.0, width / 2), 300.0) { Part("part", x, 50.0, w, 40.0) }
            else Part("part", x, 50.0, w, 40.0)
        }
    }

    private fun frameOf(rule: String, name: String): List<LayoutRow> {
        val (x, w) = rules.getValue(rule)(frameSize.width)
        val panel = row(name, "start_half", "start", Box(0.0, 0.0, 500.0, 300.0), "panel")
        return listOfNotNull(row(name, rule, "start", Box(x, 50.0, w, 40.0)), panel.takeIf { rule == "in_panel" })
    }

    @Test
    fun eachHorizontalRulePassesARightScreenAndNamesThePartOnAWrongOne() {
        val states = rules.flatMap { (rule, place) ->
            listOf(
                ruleState(rule, "$rule right", place),
                // Right on the frame, but it grows and shrinks with the screen.
                ruleState(rule, "$rule shares") { w -> place(frameSize.width).let { (x, width) -> x * w / frameSize.width to width * w / frameSize.width } },
                // One step of 4 dp off.
                ruleState(rule, "$rule moved") { w -> place(w).let { (x, width) -> if (rule == "row") x to width + 4 else x + 4 to width } },
            )
        }
        val faults = measureLayout(Device.TABLET, "T00", null, states, table = states.flatMap { frameOf(it.name.substringBefore(' '), it.name) }).faults
        for (rule in rules.keys) {
            assertEquals("$rule right", emptyList<String>(), faults.filter { it.startsWith("$rule right") })
            val shares = faults.filter { it.startsWith("$rule shares") && "`part`" in it }
            assertTrue("$rule on another size: $shares", shares.isNotEmpty() && shares.none { "1280x772" in it })
            assertTrue("$rule moved: $faults", faults.any { it.startsWith("$rule moved") && "1280x772" in it && "`part`" in it })
        }
    }

    @Test
    fun eachVerticalRuleComparesItsEdge() {
        val box = Box(40.0, 50.0, 200.0, 40.0)
        fun differences(vertical: String, now: Box) = compareWithFrame(row("V", "start", vertical, box), now, hasAction = false, places = true)
        for (vertical in listOf("start", "end", "fill", "center", "begin", "row")) {
            assertEquals(vertical, emptyList<String>(), differences(vertical, box.copy(y = 53.0)))
            val moved = differences(vertical, box.copy(y = 54.0))
            assertEquals(vertical, if (vertical == "row") 0 else 1, moved.size)
            assertTrue(vertical, differences(vertical, box.copy(height = 44.0)).any { it.startsWith("height") })
        }
        val text = row("V", "begin", "end", box)
        assertEquals("a text decides its size", emptyList<String>(), compareWithFrame(text, box.copy(y = 30.0, width = 90.0, height = 60.0), hasAction = false, places = true))
        assertEquals("a button has the height of the frame", 1, compareWithFrame(text, box.copy(y = 30.0, height = 60.0), hasAction = true, places = true).size)
        assertEquals("a part of a screen has only sizes", emptyList<String>(), compareWithFrame(row("V", "start", "start", box), box.copy(x = 400.0), hasAction = false, places = false))
    }

    /** One right and one wrong screen for a check. [fault] is what the report says about the wrong one. */
    private class Example(val name: String, val fault: String, val device: Device, val right: ScreenState, val wrong: ScreenState)

    private fun example(name: String, fault: String, device: Device = Device.TABLET, screen: String = "live_grid", content: @Composable (wrong: Boolean) -> Unit) =
        Example(name, fault, device, screen("$name right", screen) { content(false) }, screen("$name wrong", screen) { content(true) })

    @Composable
    private fun Label(name: String, text: String, width: Int, more: Modifier = Modifier) = BasicText(
        text, Modifier.testTag(name).then(more).size(width.dp, 36.dp), style = TextStyle(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
    )

    @Composable
    private fun Menu(x: Double, y: Double, fits: Boolean = true, content: @Composable () -> Unit) = with(LocalDensity.current) {
        val place = object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val left = x.dp.roundToPx()
                return IntOffset(if (fits) minOf(left, windowSize.width - popupContentSize.width) else left, y.dp.roundToPx())
            }
        }
        Popup(place, properties = PopupProperties(focusable = true)) {
            Box(Modifier.size(100.dp, 96.dp)) { content() }
        }
    }

    private val examples = listOf(
        example("overlap", "`menu_a` and `menu_b` overlap by 10.0 x 40.0 dp") { wrong ->
            Part("menu_a", 0.0, 0.0, 100.0, 40.0)
            Part("menu_b", if (wrong) 90.0 else 99.0, 0.0, 100.0, 40.0)
        },
        example("text over button", "`menu_a` and `menu_b` overlap") { wrong ->
            // The button lies fully inside the box of the text. Only a child may do that.
            Part("menu_a", 0.0, 0.0, 300.0, 100.0) { if (!wrong) Part("menu_b", 10.0, 10.0, 80.0, 40.0) }
            if (wrong) Part("menu_b", 10.0, 10.0, 80.0, 40.0)
        },
        example("panel", "`title` and `watch` overlap", Device.TV, "live_details") { wrong ->
            Part("program_1_1", 500.0, 100.0, 300.0, 48.0)
            Part("panel", 572.0, 0.0, 388.0, 540.0) {
                Part("title", 32.0, 32.0, 308.0, if (wrong) 480.0 else 34.0)
                Part("watch", 32.0, 464.0, 100.0, 40.0)
            }
        },
        example("panel below the grid", "`panel` and `program_1_1` overlap", Device.TV, "live_details") { wrong ->
            if (!wrong) Part("program_1_1", 500.0, 100.0, 300.0, 48.0)
            Part("panel", 572.0, 0.0, 388.0, 540.0)
            if (wrong) Part("program_1_1", 500.0, 100.0, 300.0, 48.0)
        },
        example("menu", "`menu_a` and `menu_b` overlap by 100.0 x 8.0 dp") { wrong ->
            Part("program_1_1", 100.0, 100.0, 300.0, 64.0)
            Menu(120.0, 120.0) {
                Part("menu_a", 0.0, 0.0, 100.0, 48.0)
                Part("menu_b", 0.0, if (wrong) 40.0 else 48.0, 100.0, 48.0)
            }
        },
        // The right one moves to the left until it fits into the screen, as the menus of Material do.
        example("menu at the edge", "600x932, as drawn: `menu_a` goes over the right edge of the screen") { wrong ->
            BoxWithConstraints { Menu(maxWidth.value - 50.0, 100.0, fits = !wrong) { Part("menu_a", 0.0, 0.0, 100.0, 48.0) } }
        },
        example("dialog", "`cancel` and `remove` overlap by 10.0 x 48.0 dp") { wrong ->
            Part("program_1_1", 100.0, 100.0, 300.0, 64.0)
            Dialog({ }) {
                Box(Modifier.size(300.dp, 200.dp)) {
                    Part("cancel", 0.0, 100.0, 100.0, 48.0, Modifier.clickable { })
                    Part("remove", if (wrong) 90.0 else 100.0, 100.0, 100.0, 48.0, Modifier.clickable { })
                }
            }
        },
        example("small picture on the tablet", "`small_picture` covers `button_now`") { wrong ->
            Part("channel_1", 0.0, 100.0, 208.0, 64.0)
            Part("program_1_1", 212.0, 100.0, 300.0, 64.0)
            Part("button_now", 0.0, 40.0, 61.0, 48.0)
            Part("small_picture", 20.0, if (wrong) 60.0 else 100.0, 280.0, 157.5)
        },
        example("small picture on the TV", "`small_picture` covers `program_1_1`", Device.TV) { wrong ->
            Part("program_1_1", 236.0, if (wrong) 100.0 else 200.0, 600.0, 48.0)
            Part("small_picture", 752.0, 24.0, 160.0, 90.0)
        },
        example("off the screen", "`part` goes over the right edge of the screen") { wrong ->
            BoxWithConstraints { Part("part", maxWidth.value - if (wrong) 95.0 else 100.0, 0.0, 100.0, 40.0) }
        },
        example("scrolling", "`row_1` goes over the lower edge of the screen", screen = "live_list") { wrong ->
            Column(if (wrong) Modifier.wrapFromCorner() else Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.testTag("row_1").size(200.dp, 1300.dp))
                Box(Modifier.testTag("row_2").size(200.dp, 48.dp))
            }
        },
        example("cut part", "`part` is cut off: 100.0 x 30.0 of 100.0 x 40.0 dp is visible") { wrong ->
            Box(Modifier.size(200.dp, if (wrong) 30.dp else 40.dp).clipToBounds()) { Part("part", 0.0, 0.0, 100.0, 40.0) }
        },
        example("cut text", "the text “Watch this channel now” in `watch` is cut off", screen = "schedule") { wrong ->
            Label("watch", "Watch this channel now", if (wrong) 60 else 400)
        },
        example("text that may end with dots", "the text “Canal Brisa and the harbor” in `date` is cut off") { wrong ->
            Label(if (wrong) "date" else "channel_7", "Canal Brisa and the harbor", 60)
        },
        example("text without a font size", "the text “Watch” in `watch` has no font size", screen = "schedule") { wrong ->
            BasicText("Watch", Modifier.testTag("watch"), if (wrong) TextStyle.Default else TextStyle(fontSize = 16.sp))
        },
        example("wrapped text", "the text “Watch this channel now” in `watch` is cut off", screen = "schedule") { wrong ->
            BasicText("Watch this channel now", Modifier.testTag("watch").size(60.dp, if (wrong) 48.dp else 240.dp), TextStyle(fontSize = 16.sp))
        },
        example("touch target", "`key_1` can be touched on 48.0 x 44.0 dp, not on 48 x 48 dp", screen = "pin") { wrong ->
            // A finger reaches 4 dp more on each side, but not beyond the edge of the screen.
            Part("key_1", 100.0, if (wrong) 0.0 else 4.0, 48.0, 40.0, Modifier.clickable { })
        },
        example("no name", "an element “Retry” in `screen:player_problem` has an action but no test tag", Device.TV, "player_problem") { wrong ->
            val focus = remember { FocusRequester() }
            Box((if (wrong) Modifier else Modifier.testTag("retry")).focusRequester(focus).clickable { }) { BasicText("Retry", style = TextStyle(fontSize = 14.sp)) }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        example("room for the guide", "the guide beside `channel_1` has only 184.0 dp, not 212 dp") { wrong ->
            BoxWithConstraints { Part("channel_1", maxWidth.value - (if (wrong) 184.0 else 212.0) - 208.0, 0.0, 208.0, 64.0) }
        },
        example("room for the picture", "`panel` covers 490.0 dp, more than half of the picture", Device.TV, "player_channels") { wrong ->
            Part("picture", 0.0, 0.0, 960.0, 540.0)
            Part("panel", 0.0, 0.0, if (wrong) 490.0 else 480.0, 540.0)
        },
    )

    @Test
    fun eachCheckPassesARightScreenAndNamesThePartOnAWrongOne() {
        for (device in Device.entries) {
            val own = examples.filter { it.device == device }
            val faults = measureLayout(device, null, setOf("settings_notice"), own.flatMap { listOf(it.right, it.wrong) }).faults
            for (example in own) {
                assertEquals(example.name, emptyList<String>(), faults.filter { it.startsWith(example.right.name) })
                val found = faults.filter { it.startsWith("${example.wrong.name} ") }
                assertTrue("${example.name}: $found", found.any { example.fault in it })
            }
        }
    }

    @Test
    fun aLongLanguageALongNameAndALargeFontAreTriedToo() {
        val faults = measureLayout(Device.TABLET, null, setOf("settings_notice"), listOf(
            screen("language", "schedule") { Label("date", stringResource(R.string.common_today), 80) },
            screen("name", "schedule", long = { Label("date", LONG_NAME, 60) }) { Label("date", "Nor", 60) },
            screen("font", "schedule") { Label("date", "Nordaa", 60) },
            screen("language in a menu", "schedule") { Menu(0.0, 0.0) { Label("date", stringResource(R.string.common_today), 80) } },
            screen("font in a menu", "schedule") { Menu(0.0, 0.0) { Label("date", "Nordaa", 60) } },
        )).faults
        fun formsOf(name: String) = faults.filter { it.startsWith("$name (") }.map { it.substringBefore(": ").substringAfterLast(", ") }.toSet()
        assertEquals(setOf("long language"), formsOf("language"))
        assertEquals(setOf("long names"), formsOf("name"))
        assertEquals(setOf("font 1.5"), formsOf("font"))
        assertEquals(setOf("long language"), formsOf("language in a menu"))
        assertEquals(setOf("font 1.5"), formsOf("font in a menu"))
    }

    @Test
    fun aMissingStateAMissingPartAndAWrongScreenAreNamed() {
        val table = listOf(row("A", "start", "start", Box(0.0, 0.0, 10.0, 10.0)), row("B", "start", "start", Box(0.0, 0.0, 10.0, 10.0)))
        val faults = measureLayout(Device.TABLET, "T00", null, listOf(screen("A", "live_grid") { }), table = table).faults
        assertTrue("$faults", "B (schedule): no example state" in faults)
        assertTrue("$faults", "A: the frame shows schedule, not live_grid" in faults)
        assertTrue("$faults", "A (live_grid), 1280x772, as drawn: `part` is missing" in faults)
    }

    @Test
    fun aStateCanBeOpenedWithAnActionAndItsPictureIsSaved() {
        val open = androidx.compose.runtime.mutableStateOf(false)
        val report = measureLayout(Device.TV, null, setOf("settings_notice"), listOf(screen("picture test", "schedule", open = { choose("menu_a") }) {
            Box(Modifier.testTag("menu_a").size(100.dp, 48.dp).clickable { open.value = true })
            if (open.value) Box(Modifier.offset(0.dp, 100.dp).testTag("menu_b").size(960.dp, 440.dp).background(Color.Red))
            if (open.value) Menu(400.0, 200.0) { Box(Modifier.fillMaxSize().background(Color.Blue)) }
        }))
        val picture = BitmapFactory.decodeFile(report.pictures.single().path)
        assertEquals(listOf(1920, 1080), listOf(picture.width, picture.height))
        assertEquals(android.graphics.Color.RED, picture.getPixel(1000, 700))
        assertEquals("a menu is in the picture too", android.graphics.Color.BLUE, picture.getPixel(900, 500))
        assertTrue(picture.getPixel(1000, 100) != android.graphics.Color.RED)
    }

    /** How long does one full screen take in all four forms and all four sizes? The grid is the screen with the most elements. */
    @Test
    fun aFullGridReportsItsTime() {
        @Composable
        fun Grid(name: String) {
            for (row in 1..8) {
                Part("channel_$row", 0.0, 60.0 * row, 208.0, 56.0) { BasicText(name, style = TextStyle(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                for (cell in 1..5) Part("program_${row}_$cell", 212.0 + 70 * (cell - 1), 60.0 * row, 66.0, 56.0, Modifier.clickable { }) {
                    BasicText(name, style = TextStyle(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val report = measureLayout(Device.TABLET, null, setOf("settings_notice"), listOf(screen("grid", long = { Grid(LONG_NAME) }) { Grid("Norda News") }))
        assertTrue("${report.faults}", report.faults.isEmpty())
        assertEquals(16, report.drawn)
        println("A grid of 48 parts in ${report.drawn} drawings and 1 picture: ${report.took}")
    }
}

/** Lets a part be larger than the place it gets, and keeps its corner. */
private fun Modifier.wrapFromCorner() = wrapContentSize(Alignment.TopStart, unbounded = true)
