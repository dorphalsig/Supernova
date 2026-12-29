package app.suprnova.core.checks

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp

/** A test cannot do what a row or a state asks for. The message says why, with the name of the part. */
class NotPossible(message: String) : AssertionError(message)

/** Uses the screen as a person does: with the remote on the TV, with a finger on the tablet. Parts have the names of the tables. */
class Hand internal constructor(val compose: ComposeUiTest, val device: Device) {
    private val keys = mapOf(
        "key_up" to Key.DirectionUp, "key_down" to Key.DirectionDown, "key_left" to Key.DirectionLeft, "key_right" to Key.DirectionRight,
        "key_channel_up" to Key.ChannelUp, "key_channel_down" to Key.ChannelDown, "key_digit" to Key.One,
        "key_ok" to Key.DirectionCenter, "key_play_pause" to Key.MediaPlayPause, "key_rewind" to Key.MediaRewind, "key_forward" to Key.MediaFastForward,
    )

    /** OK on the TV, a tap on the tablet. */
    fun choose(part: String) {
        if (device == Device.TV) {
            focus(part)
            input().performKeyInput { pressKey(Key.DirectionCenter) }
        } else {
            val node = find(part)
            val place = if (part in BEHIND) freePlace(node) else null
            if (!isBehind(node)) interaction(node).performTouchInput { if (place == null) click() else click(place) }
            else tapBehind(node, place)
        }
    }

    /** OK held on the TV, a long press on the tablet. */
    fun hold(part: String) {
        if (device == Device.TV) {
            focus(part)
            holdOk()
        } else {
            interaction(find(part)).performTouchInput { longClick() }
        }
    }

    /**
     * Holds an element and says if it has an own action for that. Each clickable part of the TV library declares one, also
     * without any, so only its answer tells.
     */
    internal fun reactsToHold(node: SemanticsNode): Boolean =
        compose.runOnIdle { node.config.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke() == true }

    /** Gives the focus to a part. That the remote can reach it is a question for the test of the screen. */
    fun focus(part: String) {
        val node = find(part)
        val target = node.all().firstOrNull { SemanticsActions.RequestFocus in it.config } ?: throw NotPossible("`$part` cannot have the focus")
        focusOn(target)
        if (find(part).all().none { it.isFocused }) throw NotPossible("`$part` does not take the focus")
    }

    internal fun focusOn(node: SemanticsNode) {
        if (!node.isFocused) interaction(node).requestFocus()
        compose.waitForIdle()
    }

    /** A key by its name in `actions.csv`, such as `key_left`. */
    fun key(name: String) {
        val key = keys[name] ?: throw NotPossible("Unknown key $name")
        input().performKeyInput { pressKey(key) }
    }

    /** The Back key on the TV, the gesture on the tablet. */
    fun back() {
        val activity = activity()
        compose.runOnUiThread {
            val keys = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { KeyEvent(it, KeyEvent.KEYCODE_BACK) }
            val window = front().view
            if (window !== activity.window.decorView) {
                keys.forEach { window.dispatchKeyEvent(it) }
            } else {
                // As in Android: the screen gets the key first, and the activity only what the screen leaves.
                val used = device == Device.TV && keys.map { activity.window.superDispatchKeyEvent(it) }.any { it }
                if (!used) activity.onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    /** A swipe by its name in `actions.csv`, over the whole [screen]. */
    fun swipe(name: String, screen: String) {
        val node = all().firstOrNull { it.screenName == screen } ?: throw NotPossible("The screen $screen is not there")
        interaction(node).performTouchInput {
            when (name) {
                "swipe_left" -> swipeLeft()
                "swipe_right" -> swipeRight()
                "swipe_up" -> swipeUp()
                "swipe_down" -> swipeDown()
                else -> throw NotPossible("Unknown swipe $name")
            }
        }
    }

    /** Holds a part, moves it one and a half of its height up, and lets go. */
    fun drag(part: String) {
        interaction(find(part)).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy(Offset(0f, -height * 0.15f)) }
            up()
        }
    }

    /** The windows of the app, the front one last. A later window has a higher id, while Compose returns them in any order. */
    internal fun windows(): List<AppWindow> =
        compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).sortedBy { it.id }.map(::AppWindow)

    /** The window that gets the keys and the touches. */
    private fun front(): AppWindow = windows().run { lastOrNull { it.isModal } ?: lastOrNull() } ?: throw NotPossible("Nothing is on the screen")

    /** Whether an open menu or dialog keeps keys and touches away from this element. */
    internal fun isBehind(node: SemanticsNode) = windows().dropWhile { !it.holds(node) }.drop(1).any { it.isModal }

    /** All elements of all windows, in the order in which they are drawn. */
    internal fun all(): List<SemanticsNode> = windows().flatMap { it.root.all() }

    internal fun focused(): SemanticsNode? = if (windows().isEmpty()) null else front().root.all().lastOrNull { it.isFocused }

    internal fun activity(): ComponentActivity {
        val root = all().firstOrNull()?.root as? ViewRootForTest ?: throw NotPossible("Nothing is on the screen")
        return generateSequence(root.view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<ComponentActivity>().firstOrNull() ?: throw NotPossible("The screen has no activity")
    }

    internal fun holdOk() = input().performKeyInput {
        keyDown(Key.DirectionCenter)
        // Beyond every waiting time for a long press, and with the repeated events of a held key.
        advanceEventTime(1_000)
        keyUp(Key.DirectionCenter)
    }

    /** `program_1_1` as it stands. A name without a number, such as `remove_address`, is also found with one. */
    private fun find(part: String): SemanticsNode {
        val parts = all().filter { it.isPart }
        val found = parts.firstOrNull { it.partName == part } ?: parts.firstOrNull { kindOf(it.partName!!) == part } ?: throw NotPossible("`$part` is not on the screen")
        return found.actionOfPart() ?: found
    }

    private fun interaction(node: SemanticsNode): SemanticsNodeInteraction {
        if (isBehind(node)) throw NotPossible("`${node.tag}` lies behind an open menu or dialog")
        val found = compose.onNode(SemanticsMatcher("element ${node.id} (${node.tag})") { it.id == node.id }, useUnmergedTree = true)
        if (node.above.any { it.config.getOrNull(SemanticsActions.ScrollBy) != null }) found.performScrollTo()
        return found
    }

    /** A tap beside an open menu or dialog. The window in front gets it, not the element behind. */
    private fun tapBehind(node: SemanticsNode, place: Offset?) {
        val window = front()
        val point = node.boundsOnScreen.let { bounds -> place?.plus(bounds.topLeft) ?: bounds.center }
        if (window.root.boundsOnScreen.contains(point)) throw NotPossible("`${node.partName}` is covered by an open window")
        compose.runOnUiThread {
            val corner = IntArray(2).also(window.view::getLocationOnScreen)
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time, time, action, point.x - corner[0], point.y - corner[1], 0)
                window.view.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    // A key goes to the element with the focus. Without one, the front window gets it.
    private fun input(): SemanticsNodeInteraction = focused()?.let { node ->
        compose.onNode(SemanticsMatcher("element with the focus") { it.id == node.id }, useUnmergedTree = true)
    } ?: front().root.let { root -> compose.onNode(SemanticsMatcher("the front window") { it.id == root.id }, useUnmergedTree = true) }

    /** A place of a part that no other part covers, from its corner. */
    private fun freePlace(node: SemanticsNode): Offset {
        val own = node.boundsOnScreen
        val others = all().filter { other -> other.isPart && other.partName !in BEHIND && node.above.none { it.id == other.id } }.map { it.boundsOnScreen }
        val steps = listOf(0.5f, 0.1f, 0.3f, 0.7f, 0.9f)
        return steps.flatMap { x -> steps.map { y -> Offset(own.width * x, own.height * y) } }
            .firstOrNull { place -> others.none { it.contains(place + own.topLeft) } } ?: throw NotPossible("`${node.partName}` is covered")
    }
}

internal fun describe(node: SemanticsNode): String {
    val text = node.all().firstNotNullOfOrNull { it.textLayout() }?.layoutInput?.text?.text ?: node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull()
    val near = node.above.firstNotNullOfOrNull { it.tag }
    return "an element" + (text?.let { " “${it.take(30)}”" } ?: "") + (near?.let { " in `$it`" } ?: "")
}
