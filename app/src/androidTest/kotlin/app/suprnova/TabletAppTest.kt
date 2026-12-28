package app.suprnova

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.R
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.storage.AppDatabase
import app.suprnova.fakeprovider.FakeProvider
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description

private const val PATIENCE = 60_000L

/**
 * A test of the real app on a tablet: the real CoreGraph and a fake provider, worked by touch. It begins with a new
 * install, and it reads the screen as a screen reader does.
 */
// The on-screen keyboard is hidden with calls of Android 11. The tablet check runs on a newer one.
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
abstract class TabletAppTest {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val automation = instrumentation.uiAutomation
    private val app = ApplicationProvider.getApplicationContext<Context>() as SuprnovaApp
    protected val texts: Resources = app.resources
    protected val provider = FakeProvider()
    private var activity: ActivityScenario<Activity>? = null

    /** Says where the app stood when a test failed. scripts/device-test.sh prints this tag. */
    @get:Rule
    val report = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) {
            Log.i("TestResult", "${description.methodName}: ${e.message}")
            Log.i("TestResult", "requests: ${provider.requests}")
        }

        override fun finished(description: Description) = provider.close()
    }

    @Before
    fun newInstall() {
        assumeFalse("needs a tablet", app.isTelevision())
        app.deleteDatabase(AppDatabase.NAME)
        listOf(app.filesDir, app.noBackupFilesDir).flatMap { it.listFiles().orEmpty().toList() }
            // The database of WorkManager may be open, from another test.
            .filterNot { "workdb" in it.name }.forEach { it.deleteRecursively() }
        val graph = CoreGraph(app, publicHosts(app.assets)).also { it.logFile }
        SuprnovaApp::class.java.getDeclaredField("parts\$delegate").apply { isAccessible = true }.set(app, lazyOf(graph))
        // An emulator can have a hardware keyboard, which would keep the on-screen keyboard away.
        automation.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1").close()
        // No further dialogs about apps of the slow emulator that do not respond.
        automation.executeShellCommand("settings put global hide_error_dialogs 1").close()
    }

    @After
    fun end() {
        activity?.close()
        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        instrumentation.runOnMainSync {
            graph.tuner.stop()
            graph.playerHolder.player?.release()
            graph.scope.cancel()
        }
        graph.database.close()
    }

    /** The real parts of the app under test. */
    protected val graph get() = app.parts as CoreGraph

    /** A row of Live TV. Every channel of the fake provider has "Sample" in its name. */
    protected fun channel(): () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isClickable && it.texts().any { text -> "Sample" in text } } }

    /**
     * Starts the app with the intent of its launcher icon, which must lead a tablet to the tablet screens. It continues past
     * the notice about little memory if the device shows it.
     */
    protected fun start() {
        val icon = checkNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)) { "The app has no launcher icon" }
        activity = ActivityScenario.launch<Activity>(icon).also { it.onActivity { shown -> assertTrue("$shown", shown is TabletActivity) } }
        waitFor("the login or the notice about memory") { sees(R.string.setup_welcome) || sees(R.string.setup_low_memory_title) }
        if (sees(R.string.setup_low_memory_title)) tap(button(R.string.common_continue))
    }

    protected fun type(label: String, text: String, replacing: Int = 0) {
        hideKeyboard()
        tap(field(label))
        waitFor("the focus on $label") { focusedField()?.texts()?.contains(label) == true }
        if (replacing > 0) {
            press(KeyEvent.KEYCODE_MOVE_END)
            repeat(replacing) { press(KeyEvent.KEYCODE_DEL) }
        }
        instrumentation.sendStringSync(text)
    }

    protected fun tap(node: () -> AccessibilityNodeInfo?) {
        waitFor("something to tap") { node() != null }
        node()?.performAction(AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        val bounds = checkNotNull(steady { node()?.bounds() }) { "What was to be tapped went away" }
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        instrumentation.waitForIdleSync()
    }

    protected fun press(key: Int) = instrumentation.sendKeyDownUpSync(key)

    protected fun hideKeyboard() {
        window { view -> view.windowInsetsController?.hide(WindowInsets.Type.ime()) }
        waitFor("the keyboard to close") { keyboardTop() == null }
        steady { nodes().map { it.bounds() } }
    }

    /** The upper edge of the on-screen keyboard, or null if it is closed. */
    protected fun keyboardTop(): Int? = window { view ->
        val height = view.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom
        val place = IntArray(2).also(view::getLocationOnScreen)
        if (height > 0) place[1] + view.height - height else null
    }

    protected fun <T> window(read: (View) -> T): T {
        var result: Result<T>? = null
        checkNotNull(activity).onActivity { result = runCatching { read(it.window.decorView) } }
        return checkNotNull(result).getOrThrow()
    }

    protected fun text(id: Int): String = texts.getString(id)

    protected fun sees(id: Int): Boolean = nodes().any { text(id) in it.ownTexts() }

    protected fun field(label: String): () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isEditable && label in it.texts() } }

    protected fun button(id: Int) = button(text(id))

    protected fun button(label: String): () -> AccessibilityNodeInfo? = { nodes().lastOrNull { it.isClickable && label in it.texts() } }

    protected fun focusedField() = nodes().lastOrNull { it.isFocused && it.isEditable }

    protected fun nodes(): List<AccessibilityNodeInfo> = automation.rootInActiveWindow?.andBelow().orEmpty()

    private fun AccessibilityNodeInfo.andBelow(): List<AccessibilityNodeInfo> =
        if (!refresh()) emptyList() else listOf(this) + (0 until childCount).flatMap { getChild(it)?.andBelow().orEmpty() }

    protected fun AccessibilityNodeInfo.ownTexts(): List<String> = listOfNotNull(text, contentDescription).map { it.toString() }

    protected fun AccessibilityNodeInfo.texts(): List<String> = andBelow().flatMap { it.ownTexts() }

    protected fun AccessibilityNodeInfo.bounds() = Rect().also(::getBoundsInScreen)

    /** What [read] returns once it has been the same for a second, so that nothing slides or scrolls any more. */
    protected fun <T> steady(read: () -> T): T {
        var last = read()
        var since = SystemClock.uptimeMillis()
        val end = since + PATIENCE
        while (SystemClock.uptimeMillis() - since < 1_000) {
            if (SystemClock.uptimeMillis() > end) throw AssertionError("The screen does not come to rest: $last")
            SystemClock.sleep(100)
            val now = read()
            if (now != last) {
                last = now
                since = SystemClock.uptimeMillis()
            }
        }
        return last
    }

    protected fun waitFor(what: String, time: Long = PATIENCE, isThere: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + time
        while (!isThere()) {
            if (SystemClock.uptimeMillis() > end) {
                throw AssertionError("Waited in vain for $what. On the screen: ${nodes().flatMap { it.ownTexts() }}")
            }
            closeDialogsOfOtherApps()
            SystemClock.sleep(200)
        }
    }

    /**
     * A freshly started emulator of the check can be so slow that Android says that its own apps, such as the System UI
     * or the launcher, do not respond. Such a dialog lies over the app. It is told to wait, as a person would. A dialog
     * about Suprnova stays, and the test fails.
     */
    private fun closeDialogsOfOtherApps() {
        val shown = nodes()
        val title = shown.flatMap { it.ownTexts() }.firstOrNull { Regex("isn.t responding").containsMatchIn(it) } ?: return
        if (title.startsWith(text(R.string.app_name))) return
        Log.i("TestResult", "Told to wait: $title")
        shown.firstOrNull { "Wait" in it.ownTexts() && it.isClickable }?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }
}
