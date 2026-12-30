package app.suprnova.core.checks

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runEmptyComposeUiTest
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ScreenChecks")

/**
 * The app that a navigation test uses, new for each row.
 *
 * With fakes: [content] is `AppFrame` with the fakes of the view models, or one part of a screen. A part gets a stand-in for each
 * callback: an empty box with the tag of the next screen. On the emulator: [content] is null, and [arrange] starts the activity.
 */
interface AppUnderTest {
    val content: (@Composable () -> Unit)?

    /** Brings the app to the screen and the condition of the row. Throws [NotPossible] if it cannot. */
    fun arrange(row: ActionRow, hand: Hand)

    /** All calls of the view models so far, such as `PinViewModel.open(SETTINGS)` or `submit()`. Null if nothing records them. */
    fun calls(): List<String>?

    /** Sets the state that the column `then` names. The app on the emulator does it by itself, and the test waits for it. */
    fun answer(row: ActionRow)
}

/** Which rows were played. [leftOut] has the reason for each row that the app could not be brought to. */
class NavigationReport internal constructor(val played: List<String>, val faults: List<String>, val leftOut: Map<String, String>, val took: Duration)

/**
 * Plays each row of `actions.csv` for [task], or for all tasks if it is null, and only those of [screens] if they are given. It also
 * looks for actions that have no row. [only] picks single rows, for example those whose next screen is already drawn.
 *
 * [patience] is how long the test waits for the next screen. Fakes answer at once. An app on the emulator needs time.
 */
fun checkNavigation(
    device: Device, task: String?, screens: Set<String>? = null, only: (ActionRow) -> Boolean = { true }, patience: Duration = ZERO, start: () -> AppUnderTest,
): NavigationReport {
    val report = playNavigation(device, task, screens, only, patience, ScreenTables.actions, start)
    if (report.faults.isNotEmpty()) throw AssertionError("${report.faults.size} faults in the navigation:\n" + report.faults.joinToString("\n"))
    return report
}

/** The same as [checkNavigation], but returns the faults instead of failing. [table] is another one only in the tests of the checks. */
internal fun playNavigation(
    device: Device, task: String?, screens: Set<String>?, only: (ActionRow) -> Boolean, patience: Duration, table: List<ActionRow>, start: () -> AppUnderTest,
): NavigationReport {
    require(task != null || screens != null) { "Name a task or the screens" }
    val begin = TimeSource.Monotonic.markNow()
    val ofDevice = table.filter { it.device == device.column }
    val rows = ofDevice.filter { (task == null || it.task == task) && (screens == null || it.screen in screens) && it.waitsForFrame.isEmpty() && only(it) }
    val played = mutableListOf<String>()
    val faults = linkedSetOf<String>()
    val leftOut = linkedMapOf<String, String>()
    if (rows.isEmpty()) faults += "actions.csv has no row for $task and $screens"
    for (row in rows) {
        try {
            inApp(device, row, patience, start) { visit ->
                val (clicks, holds) = visit.actionsWithoutRow(ofDevice)
                faults += clicks + holds
                // Looking for a hold has carried it out, so the row would start from another state.
                if (holds.isEmpty()) {
                    visit.play()
                    played += row.id
                    log.debug("{}: as expected", row)
                }
            }
        } catch (e: OutOfReach) {
            leftOut[row.id] = e.message.orEmpty()
            // Only the real app may leave a row out. With fakes every condition can be set.
            if (e.withFakes) faults += "$row: ${e.message}"
        } catch (e: AssertionError) {
            faults += "$row: ${e.message}"
        }
    }
    if (device == Device.TV) {
        for (row in rows.distinctBy { it.screen to it.condition }.filter { it.id !in leftOut }) {
            val known = ofDevice.filter { it.screen == row.screen }.map { it.action }.toSet()
            for (key in (UNLISTED - known)) try {
                inApp(device, row, patience, start) { visit -> visit.press(key, ofDevice)?.let { faults += it } }
            } catch (_: OutOfReach) {
                // Reported with the row.
            } catch (e: AssertionError) {
                faults += "${row.screen}: $key: ${e.message}"
            }
        }
    }
    val report = NavigationReport(played, faults.toList(), leftOut, begin.elapsedNow())
    log.info("Navigation of {} {}: {} of {} rows as expected, {} left out, {} faults, {}", device, screens ?: task, played.size, rows.size, leftOut.size, faults.size, report.took)
    leftOut.forEach { (id, reason) -> log.debug("{} left out: {}", id, reason) }
    return report
}

/** What the test presses on each TV screen if no row names it. */
private val UNLISTED = listOf("back", "key_up", "key_down", "key_left", "key_right", "hold")

/** Calls that need no row: moving the focus, typing, scrolling, and what the frame or an answer of Android calls. */
private val NO_ACTION = setOf(
    "setAddress", "setUsername", "setPassword", "setAccountName", "showMore", "userMoved", "focus", "firstContentShown", "saveLogTo", "chooseGuide",
)

private class OutOfReach(message: String?, val withFakes: Boolean) : Exception(message)

/** Remembers that a screen asked Android for a dialog, and opens none. */
private class DialogRecorder : ActivityResultRegistryOwner {
    var opened = false
    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            opened = true
        }
    }
}

/** Starts the app, brings it to the screen of the row, and runs [use] there. */
@OptIn(ExperimentalTestApi::class)
private fun inApp(device: Device, row: ActionRow, patience: Duration, start: () -> AppUnderTest, use: (Visit) -> Unit) {
    // A failure inside the block would come out wrapped, so it is carried out by hand.
    var failure: Throwable? = null
    val dialogs = DialogRecorder()
    fun visit(compose: ComposeUiTest, app: AppUnderTest) = try {
        compose.waitForIdle()
        val hand = Hand(compose, device)
        try {
            app.arrange(row, hand)
        } catch (e: NotPossible) {
            throw OutOfReach(e.message, withFakes = app.content != null)
        }
        compose.waitForIdle()
        use(Visit(compose, hand, app, row, patience, dialogs))
    } catch (e: OutOfReach) {
        failure = e
    } catch (e: AssertionError) {
        failure = e
    }
    val app = start()
    val content = app.content
    if (content == null) {
        runEmptyComposeUiTest { visit(this, app) }
    } else {
        onScreenOf(device, sizeFor(row, device), 1.minutes, content = {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides dialogs) { content() }
        }) { visit(this, app) }
    }
    failure?.let { throw it }
}

/** The condition of a row can name the way the tablet is held, or a small tablet. */
internal fun sizeFor(row: ActionRow, device: Device) = when {
    device == Device.TV -> Area(960.0, 540.0)
    row.condition.startsWith("Below 812 dp") -> Area(600.0, 932.0)
    row.condition.startsWith("Upright") -> Area(800.0, 1252.0)
    else -> Area(1280.0, 772.0)
}

/** The app on the screen of one row. */
private class Visit(
    private val compose: ComposeUiTest, private val hand: Hand, private val app: AppUnderTest, private val row: ActionRow,
    private val patience: Duration, private val dialogs: DialogRecorder,
) {
    private val activity = hand.activity()
    private val isWide = if (app.content != null) !sizeFor(row, hand.device).isUpright else activity.window.decorView.let { it.width > it.height }

    init {
        await { it.whyNot(row.screen) }?.let { throw AssertionError("the test does not reach the screen: $it") }
    }

    fun play() {
        val before = app.calls()?.size ?: 0
        when {
            row.action == "choose" -> hand.choose(row.part)
            row.action == "hold" -> hand.hold(row.part)
            row.action == "back" -> hand.back()
            row.action == "drag" -> hand.drag(row.part)
            row.action.startsWith("swipe_") -> hand.swipe(row.action, row.screen)
            else -> hand.key(row.action)
        }
        settle()
        app.calls()?.drop(before)?.let { made ->
            missingCall(row.call, made)?.let { throw AssertionError("$it was not called. Called: ${made.ifEmpty { "nothing" }}") }
            val unnamed = made.filter(::isAction) - callsOf(row.call).flatMap { call -> made.filter { isSameCall(call, it) } }.toSet()
            if (unnamed.isNotEmpty()) throw AssertionError("calls $unnamed, which the row does not name")
        }
        if (row.then.isNotEmpty()) app.answer(row)
        settle()
        val fault = when (row.target) {
            "app_closed" -> awaitTrue("the app is still open") { hasClosed() }
            "android" -> awaitTrue("no dialog of Android opened") { dialogs.opened || state() < Lifecycle.State.RESUMED }
            else -> if (hasClosed()) "the app has closed" else await { it.whyNot(row.target) }
        }
        if (fault != null) throw AssertionError("should lead to ${row.target}: $fault")
    }

    /** Parts within reach that have an action, but no row: first those to choose, then those to hold. */
    fun actionsWithoutRow(rows: List<ActionRow>): Pair<List<String>, List<String>> {
        val nodes = hand.all()
        val visible = nodes.mapNotNull { it.screenName }.toSet()
        val clicks = mutableSetOf<String>()
        val holds = mutableSetOf<String>()
        for (node in nodes.filter { it.hasAction && !hand.isBehind(it) }) {
            val part = node.partOfAction()?.partName
            if (part == null) {
                clicks += "${row.screen}: ${describe(node)} has an action but no test tag"
                continue
            }
            val own = node.above.firstNotNullOfOrNull { it.screenName }
            // The rail stands outside of the screens, and the small picture is a screen of one part.
            val places = if (own != null) setOf(own, part) else visible.map(::pageOf).toSet().let { pages -> rows.map { it.screen }.filter { pageOf(it) in pages }.toSet() }
            val named = rows.filter { it.screen in places && kindOf(it.part) == kindOf(part) }.map { it.action }
            if (node.canClick && named.none { it == "choose" || it == "drag" }) clicks += "${own ?: row.screen}: choose `$part` has no row in actions.csv"
            // A long press on a text field is the system's, so it needs no row.
            val ownHold = node.canHold && SemanticsActions.SetText !in node.config
            if (ownHold && named.none { it == "hold" || it == "drag" } && hand.reactsToHold(node)) holds += "${own ?: row.screen}: hold `$part` has no row in actions.csv"
        }
        return clicks.toList() to holds.toList()
    }

    /** Presses a key that has no row for this screen. At the edge it must do nothing. Returns what it did. */
    fun press(key: String, rows: List<ActionRow>): String? {
        val before = calls()
        val screens = Places(hand).seen()
        fun effect(): String? {
            settle()
            val made = calls().drop(before.size)
            return when {
                hasClosed() -> "closes the app"
                made.isNotEmpty() -> "calls $made"
                Places(hand).seen() != screens -> "leads to ${Places(hand).seen()}"
                else -> null
            }
        }
        if (key == "hold") {
            // Without an own action for holding, a held OK does the same as a short one.
            val part = hand.focused()?.partOfAction()?.partName ?: return null
            if (rows.any { it.screen == row.screen && it.action == "choose" && kindOf(it.part) == kindOf(part) }) return null
            hand.holdOk()
            return effect()?.let { "${row.screen}: hold `$part` $it, but has no row in actions.csv" }
        }
        repeat(MOST_STEPS) {
            val focus = hand.focused()?.id
            if (key == "back") hand.back() else hand.key(key)
            effect()?.let { return "${row.screen}: $key $it, but has no row in actions.csv" }
            if (key == "back" || hand.focused()?.id == focus) return null
        }
        return null
    }

    private fun calls() = app.calls().orEmpty().filter(::isAction)
    private fun state() = activity.lifecycle.currentState

    // The start screen of an app goes to the background on Android 12 and later. It does not end.
    private fun hasClosed() = activity.isFinishing || state() < Lifecycle.State.STARTED

    private fun settle() { if (!hasClosed()) compose.waitForIdle() }

    /** Waits until [fault] finds nothing wrong, and returns what is still wrong at the end. */
    private fun await(fault: (Places) -> String?): String? {
        var last = fault(Places(hand))
        if (last == null || patience == ZERO) return last
        try {
            compose.waitUntil(timeoutMillis = patience.inWholeMilliseconds) { last = fault(Places(hand)); last == null }
        } catch (_: ComposeTimeoutException) {
            log.debug("{}: gave up after {}", row, patience)
        }
        return last
    }

    private fun awaitTrue(text: String, condition: () -> Boolean): String? {
        val end = TimeSource.Monotonic.markNow() + patience
        while (!condition()) {
            if (end.hasPassedNow()) return text
            Thread.sleep(50)
        }
        return null
    }

    /** What is on the screen now. */
    private inner class Places(hand: Hand) {
        private val nodes = hand.all()
        private val pages = nodes.mapNotNull { it.pageName }.toSet()
        private val screens = nodes.filter { it.screenName != null }
        private val names = screens.map { it.screenName!! }.toSet()
        private val focus = hand.focused()?.let { node -> (sequenceOf(node) + node.above).firstNotNullOfOrNull { it.screenName } }

        /** For comparing before and after. In Live TV on the TV, the area with the focus is part of it. */
        fun seen(): Set<String> = pages.map { "page $it" }.toSet() + names + setOfNotNull(focus?.takeIf { hand.device == Device.TV && pageOf(it) == "live_tv" }?.let { "focus in $it" })

        /** Null if [screen] is what the user sees, otherwise what is wrong. */
        fun whyNot(screen: String): String? {
            if (screen == "live_tv") return if (onPage("live_tv") && (names.isEmpty() || names.all { pageOf(it) == "live_tv" })) null else shown()
            // The side menu of the TV also opens over Home and Movies.
            if (screen == "live_menu" && (onPage("home") || onPage("movies"))) return if (screen in names) null else shown()
            val page = pageOf(screen)
            if (!onPage(page)) return shown()
            // The frame has the page already, but nobody has drawn the screen yet.
            if (pages.isNotEmpty() && names.none { pageOf(it) == page }) return null
            val node = screens.lastOrNull { it.screenName == screen } ?: return shown()
            // What lies around it, or behind its window.
            val around = (node.above + nodes.takeWhile { it.root !== node.root }).mapNotNull { it.screenName }.toSet()
            val beside = when {
                screen == "settings_sections" && !isWide -> emptySet()
                screen == "settings_sections" -> names.filter { it.startsWith("settings_") }.toSet()
                else -> BASE
            }
            val open = names.filter { pageOf(it) == page && it != screen && it !in around && it !in beside }
            if (open.isNotEmpty()) return "$open is open too"
            val focusCounts = hand.device == Device.TV && page in setOf("live_tv", "settings") && node.all().any { it.canTakeFocus() }
            return if (focusCounts && focus != screen && focus !in inside(node)) "the focus is in ${focus ?: "no screen"}" else null
        }

        private fun inside(node: SemanticsNode) = node.all().mapNotNull { it.screenName }.toSet() - names.filter { it in BASE }.toSet()

        /** A test of a part of a screen has no pages. The PIN prompt may lie over the settings. */
        private fun onPage(page: String): Boolean {
            val now = if (pages.isEmpty()) names.map(::pageOf).toSet() else pages
            return page in now && (now - page).all { page == "pin" && it == "settings" }
        }

        private fun shown() = "the screen shows ${(names.ifEmpty { pages.map { "page $it" } }).ifEmpty { listOf("nothing with a tag") }}"
    }
}

private const val MOST_STEPS = 40

/** Areas that stay on the screen beside or below others. All other screens replace each other. */
private val BASE = setOf(
    "live_menu", "live_topics", "live_time", "live_grid", "live_list", "live_empty", "small_picture", "settings_sections", "player", "schedule",
)

private fun SemanticsNode.canTakeFocus() = SemanticsActions.RequestFocus in config

private fun nameOf(call: String) = call.substringBefore('(').trim()
private fun isAction(call: String) = nameOf(call).substringAfterLast('.') !in NO_ACTION

/** The calls in one cell of the table. */
private fun callsOf(cell: String) = cell.split(Regex(",(?![^(]*\\))")).map { it.trim() }.filter { it.isNotEmpty() }

/** The table names a view model and values only where they matter. */
private fun isSameCall(wanted: String, made: String): Boolean {
    val sameName = if ('.' in nameOf(wanted)) nameOf(made) == nameOf(wanted) else nameOf(made).substringAfterLast('.') == nameOf(wanted)
    return sameName && ('(' !in wanted || wanted.substringAfter('(') == made.substringAfter('('))
}

/** The first call of the table that is not among those [made], or null. */
internal fun missingCall(wanted: String, made: List<String>): String? = callsOf(wanted).firstOrNull { call -> made.none { isSameCall(call, it) } }
