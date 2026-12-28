package app.suprnova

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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.R
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.storage.AppDatabase
import app.suprnova.fakeprovider.FakeProvider
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

private const val PATIENCE = 60_000L

/**
 * The login on a tablet with the real app, the real CoreGraph and a fake provider, by touch, with the on-screen keyboard
 * of the device, held sideways and upright.
 */
@RunWith(AndroidJUnit4::class)
// The height of the keyboard is read with calls of Android 11. The tablet check runs on a newer one.
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletLoginTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private val app = ApplicationProvider.getApplicationContext<Context>() as SuprnovaApp
    private val texts: Resources = app.resources
    private val provider = FakeProvider()
    private var activity: ActivityScenario<TabletActivity>? = null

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
        val graph = app.parts as CoreGraph
        instrumentation.runOnMainSync { graph.scope.cancel() }
        graph.database.close()
    }

    @Test
    fun theKeyboardNeverCoversTheFieldAndTheLoginLeadsToThePin() {
        activity = ActivityScenario.launch(TabletActivity::class.java)
        waitFor("the login or the notice about memory") { sees(R.string.setup_welcome) || sees(R.string.setup_low_memory_title) }
        if (sees(R.string.setup_low_memory_title)) tap(button(R.string.common_continue))

        // A second address makes the form as long as it gets without a message.
        tap(button(R.string.common_add_address))
        val second = texts.getString(R.string.common_server_address_number, "2")
        val labels = listOf(
            text(R.string.common_server_address), second, text(R.string.common_username),
            text(R.string.common_password), text(R.string.setup_account_name),
        )
        val typed = "sample"
        for (upright in listOf(false, true)) {
            hideKeyboard()
            hold(upright)
            // A tap into each field while the keyboard is closed.
            for (label in labels) {
                hideKeyboard()
                tap(field(label))
                assertAboveKeyboard(label, upright)
            }
            // From field to field while the keyboard stays open.
            hideKeyboard()
            tap(field(labels.first()))
            for (label in labels.drop(1)) {
                press(KeyEvent.KEYCODE_ENTER)
                assertAboveKeyboard(label, upright)
            }
        }

        // What is typed stays when the tablet is turned, here with the open keyboard.
        type(text(R.string.common_username), typed)
        hold(upright = false)
        waitFor("the typed name after turning") { typed in field(text(R.string.common_username))()?.texts().orEmpty() }

        hideKeyboard()
        tap(button(texts.getString(R.string.common_remove_address, "2")))
        type(text(R.string.common_server_address), provider.address)
        type(text(R.string.common_username), FakeProvider.USER, replacing = typed.length)
        val wrong = "wrong"
        type(text(R.string.common_password), wrong)
        hideKeyboard()
        tap(button(R.string.common_continue))
        waitFor("the message of a wrong login") { sees(R.string.common_login_wrong) }

        type(text(R.string.common_password), FakeProvider.PASSWORD, replacing = wrong.length)
        hideKeyboard()
        tap(button(R.string.common_continue))
        waitFor("the step of the PIN") { sees(R.string.common_not_built) }
    }

    // The steps of the person

    private fun type(label: String, text: String, replacing: Int = 0) {
        hideKeyboard()
        tap(field(label))
        waitFor("the focus on $label") { focusedField()?.texts()?.contains(label) == true }
        if (replacing > 0) {
            press(KeyEvent.KEYCODE_MOVE_END)
            repeat(replacing) { press(KeyEvent.KEYCODE_DEL) }
        }
        instrumentation.sendStringSync(text)
    }

    private fun tap(node: () -> AccessibilityNodeInfo?) {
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

    private fun press(key: Int) = instrumentation.sendKeyDownUpSync(key)

    /** Turns the tablet and waits for the window to follow. */
    private fun hold(upright: Boolean) {
        if (isUpright() != upright) {
            automation.setRotation(UiAutomation.ROTATION_FREEZE_0)
            SystemClock.sleep(2_000)
            if (isUpright() != upright) automation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        }
        waitFor(if (upright) "the upright screen" else "the sideways screen") { isUpright() == upright }
        steady { nodes().map { it.bounds() } }
    }

    private fun isUpright(): Boolean = window { view -> view.height > view.width }

    private fun hideKeyboard() {
        window { view -> view.windowInsetsController?.hide(WindowInsets.Type.ime()) }
        waitFor("the keyboard to close") { keyboardTop() == null }
        steady { nodes().map { it.bounds() } }
    }

    /** The upper edge of the on-screen keyboard, or null if it is closed. */
    private fun keyboardTop(): Int? = window { view ->
        val height = view.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom
        val place = IntArray(2).also(view::getLocationOnScreen)
        if (height > 0) place[1] + view.height - height else null
    }

    /** The field with the focus is the one with [label], and all of it is above the keyboard. */
    private fun assertAboveKeyboard(label: String, upright: Boolean) {
        waitFor("the keyboard and the focus on $label") { keyboardTop() != null && focusedField()?.texts()?.contains(label) == true }
        // The keyboard slides in, and then the form scrolls.
        val (top, bounds) = steady { keyboardTop() to focusedField()?.bounds() }
        if (top == null || bounds == null) throw AssertionError("The keyboard or the focus on \"$label\" went away")
        val whole = 55 * texts.displayMetrics.density
        Log.i("TestResult", "${if (upright) "upright" else "sideways"}, $label: field $bounds, keyboard from $top")
        // Android hears only the visible part of a field. If that is lower than a touch target, Compose reports 48 dp
        // from the upper edge instead, which can reach below the keyboard. So a whole field also has its full height.
        if (bounds.bottom > top || bounds.height() < whole) {
            throw AssertionError("The keyboard covers \"$label\": field $bounds, keyboard from $top")
        }
    }

    // What is on the screen

    private fun <T> window(read: (View) -> T): T {
        var result: Result<T>? = null
        checkNotNull(activity).onActivity { result = runCatching { read(it.window.decorView) } }
        return checkNotNull(result).getOrThrow()
    }

    private fun text(id: Int): String = texts.getString(id)

    private fun sees(id: Int): Boolean = nodes().any { text(id) in it.ownTexts() }

    private fun field(label: String): () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isEditable && label in it.texts() } }

    private fun button(id: Int) = button(text(id))

    private fun button(label: String): () -> AccessibilityNodeInfo? = { nodes().lastOrNull { it.isClickable && label in it.texts() } }

    private fun focusedField() = nodes().lastOrNull { it.isFocused && it.isEditable }

    private fun nodes(): List<AccessibilityNodeInfo> = automation.rootInActiveWindow?.andBelow().orEmpty()

    private fun AccessibilityNodeInfo.andBelow(): List<AccessibilityNodeInfo> =
        if (!refresh()) emptyList() else listOf(this) + (0 until childCount).flatMap { getChild(it)?.andBelow().orEmpty() }

    private fun AccessibilityNodeInfo.ownTexts(): List<String> = listOfNotNull(text, contentDescription).map { it.toString() }

    private fun AccessibilityNodeInfo.texts(): List<String> = andBelow().flatMap { it.ownTexts() }

    private fun AccessibilityNodeInfo.bounds() = Rect().also(::getBoundsInScreen)

    /** What [read] returns once it has been the same for a second, so that nothing slides or scrolls any more. */
    private fun <T> steady(read: () -> T): T {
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

    private fun waitFor(what: String, isThere: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + PATIENCE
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
