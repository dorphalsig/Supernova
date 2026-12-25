package app.suprnova.core.checks

import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.time.Duration
import org.robolectric.RuntimeEnvironment

/** A window of the app: that of the activity, or that of a menu or dialog in front of it. */
internal class AppWindow(val root: SemanticsNode) {
    val view: View = (root.root as ViewRootForTest).view.rootView

    /** Whether it gets the keys, and all touches too. A hint, for example, leaves both to the window behind it. */
    val isModal = (view.layoutParams as? WindowManager.LayoutParams)?.let { it.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0 } ?: true

    fun holds(node: SemanticsNode) = node.root === root.root
}

/** The place of an element on the screen, also for one in the window of a menu. */
internal val SemanticsNode.boundsOnScreen: Rect get() = boundsInRoot.translate(windowPlace)

/** From the corner of the screen to the corner of the window. */
internal val SemanticsNode.windowPlace: Offset get() = positionOnScreen - positionInRoot

/**
 * Runs a test on a screen of exactly this size. A menu or dialog keeps itself inside the window and takes language and font size from it,
 * so an override inside the window is not enough.
 */
@OptIn(ExperimentalTestApi::class)
internal fun onScreenOf(
    device: Device, area: Area, timeout: Duration, language: String = "en-rUS", fontScale: Float = 1f, content: @Composable () -> Unit, test: ComposeUiTest.() -> Unit,
) {
    val held = if (area.isUpright) "port" else "land"
    RuntimeEnvironment.setQualifiers("$language-w${area.width.toInt()}dp-h${area.height.toInt()}dp-$held-xhdpi")
    RuntimeEnvironment.setFontScale(fontScale)
    runComposeUiTest(ComposeUiTestConfig(testTimeout = timeout, inputMode = device.inputMode)) {
        setContent(content)
        test()
    }
}
