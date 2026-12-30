package app.suprnova

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.content.res.Resources
import android.graphics.Color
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
import app.suprnova.core.common.TitleId
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.playback.PlayerState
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
 *
 * @param installedPort null for a new install. For an app that is set up already, the port of the fake provider that it knows.
 * Its data stays then, and the test runs on the parts that the app itself made.
 */
// The on-screen keyboard is hidden with calls of Android 11. The tablet check runs on a newer one.
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
abstract class TabletAppTest(private val installedPort: Int? = null) {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val automation = instrumentation.uiAutomation
    private val app = ApplicationProvider.getApplicationContext<Context>() as SuprnovaApp
    protected val texts: Resources = app.resources
    protected val provider = FakeProvider(installedPort ?: 0)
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
    fun prepare() {
        assumeFalse("needs a tablet", app.isTelevision())
        if (installedPort == null) newInstall()
        // An emulator can have a hardware keyboard, which would keep the on-screen keyboard away.
        automation.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1").close()
        // No further dialogs about apps of the slow emulator that do not respond.
        automation.executeShellCommand("settings put global hide_error_dialogs 1").close()
        // Android explains full screen the first time, in a window that lies over the app.
        automation.executeShellCommand("settings put secure immersive_mode_confirmations confirmed").close()
    }

    /** Deletes the data of the app and gives it new parts. */
    private fun newInstall() {
        app.deleteDatabase(AppDatabase.NAME)
        listOf(app.filesDir, app.noBackupFilesDir).flatMap { it.listFiles().orEmpty().toList() }
            // The database of WorkManager may be open, from another test.
            .filterNot { "workdb" in it.name }.forEach { it.deleteRecursively() }
        useNewGraph()
    }

    private fun useNewGraph() {
        val graph = CoreGraph(app, publicHosts(app.assets)).also { it.logFile }
        SuprnovaApp::class.java.getDeclaredField("parts\$delegate").apply { isAccessible = true }.set(app, lazyOf(graph))
    }

    @After
    fun end() {
        closeApp()
        automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        endParts()
    }

    /** Closes the activity. The parts of the app live on, as its process does. */
    protected fun closeApp() {
        activity?.close()
        activity = null
    }

    /** What the end of the process and a new start of the app do, on the stored files. Call [closeApp] before. */
    protected fun startAgain() {
        endParts()
        useNewGraph()
        open()
    }

    private fun endParts() {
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

    /** The card of a movie on the wall. */
    protected fun card(title: String): () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isClickable && title in it.texts() } }

    /**
     * Starts the app with the intent of its launcher icon, which must lead a tablet to the tablet screens. It continues past
     * the notice about little memory if the device shows it.
     */
    protected fun start() {
        open()
        waitFor("the login or the notice about memory") { sees(R.string.setup_welcome) || sees(R.string.setup_low_memory_title) }
        if (sees(R.string.setup_low_memory_title)) tap(button(R.string.common_continue))
    }

    /** Opens the app with the intent of its launcher icon and waits for nothing. */
    protected fun open() {
        val icon = checkNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName)) { "The app has no launcher icon" }
        activity = ActivityScenario.launch<Activity>(icon).also { it.onActivity { shown -> assertTrue("$shown", shown is TabletActivity) } }
    }

    /** From the login over the PIN, Home and the first load to the channels of Live TV. */
    protected fun setUp() {
        logIn()
        // The topics show on Home once the channels are sorted, so Live TV has them at once.
        waitFor("the topics on Home", LONG) { sees(R.string.home_topics) }
        openLiveTv()
    }

    /** The login and the PIN. Home opens at once and fills by itself. */
    protected fun logIn() {
        type(text(R.string.common_server_address), provider.address)
        type(text(R.string.common_username), FakeProvider.USER)
        type(text(R.string.common_password), FakeProvider.PASSWORD)
        hideKeyboard()
        tap(button(R.string.common_continue))
        for (title in listOf(R.string.setup_choose_pin_title, R.string.setup_repeat_pin_title)) {
            waitFor("\"${text(title)}\"") { sees(title) }
            enterPin()
        }
        waitForHome()
    }

    /** A PIN, on the number pad of the setup and of the PIN prompt. */
    protected fun enterPin(pin: String = "1234") = pin.forEach { tap(button(it.toString())) }

    /** Home shows, with a row or with what it says while there is none. */
    protected fun waitForHome() = waitFor("Home", LONG) { onHome() }

    /** Whether Home shows. Its title is no sign, because the entry of the menu has the same name on every main page. */
    protected fun onHome(): Boolean = listOf(
        R.string.home_recent, R.string.home_favorites, R.string.home_topics, R.string.home_movies,
        R.string.home_loading_title, R.string.home_none,
    ).any(::sees)

    /** Chooses Live TV in the menu of a main page. */
    protected fun openLiveTv() {
        tap(button(R.string.common_live_tv))
        waitFor("the channels of Live TV", LONG) { channel()() != null }
    }

    /** The channel that the player shows, or null. */
    protected fun playing(): TitleId? {
        var channel: TitleId? = null
        instrumentation.runOnMainSync { channel = (graph.tuner.state.value as? PlayerState.Playing)?.channel?.card?.title }
        return channel
    }

    /** Waits until a channel other than [not] plays and its picture is on the screen. */
    protected fun waitForPicture(not: TitleId? = null): TitleId {
        var channel: TitleId? = null
        waitFor("a playing channel other than $not", LONG) {
            channel = playing()
            channel != null && channel != not
        }
        waitFor("the picture of the channel", LONG) { showsPicture() }
        Log.i("TestResult", "Channel ${channel?.value} plays, and its picture is on the screen")
        return checkNotNull(channel)
    }

    /** Is the middle of the screen a picture? Without one it is black, but for the small progress ring. */
    protected fun showsPicture(): Boolean {
        val screen = automation.takeScreenshot() ?: return false
        val middle = Rect(screen.width / 4, screen.height / 4, screen.width * 3 / 4, screen.height * 3 / 4)
        val points = (0 until 400).map { screen.getPixel(middle.left + it % 20 * middle.width() / 20, middle.top + it / 20 * middle.height() / 20) }
        return points.count { maxOf(Color.red(it), Color.green(it), Color.blue(it)) > 60 } > points.size / 4
    }

    /** Shows the controls of a player anew, so that there is time to use them. The tap keeps clear of the button in the middle. */
    protected fun showControls() {
        waitForNoControls()
        tapThePicture(down = 0.25f)
        waitFor("the controls and the system bars") { button(R.string.common_back)() != null && visibleBars() == 2 }
    }

    /** Shows the controls of a player and taps the one with the name [id]. */
    protected fun tapControl(id: Int) {
        showControls()
        tapAtOnce(button(id))
    }

    /** The finger takes the bar of the movie player and leaves it in the middle of the movie. */
    protected fun dragToTheMiddle() {
        showControls()
        var bar: AccessibilityNodeInfo? = null
        waitFor("the bar") { nodes().firstOrNull { text(R.string.movie_player_time_bar) in it.ownTexts() }.also { bar = it } != null }
        val bounds = checkNotNull(bar).bounds()
        move(bounds.left + bounds.width() * 0.2f, bounds.exactCenterY(), bounds.exactCenterX(), bounds.exactCenterY())
    }

    protected fun standsUpright(): Boolean = window { view -> view.height > view.width }

    /** Turns the tablet and waits until the screen has come to rest. */
    protected fun turn(upright: Boolean) {
        // Which rotation is upright depends on the natural orientation of the device, so both are tried.
        automation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        if (!showsUpright(upright)) automation.setRotation(UiAutomation.ROTATION_FREEZE_0)
        waitFor("the screen to turn") { standsUpright() == upright }
        steady { window { it.width to it.height } }
    }

    /** Whether the screen is, or gets within a few seconds, [upright]. */
    private fun showsUpright(upright: Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) {
            if (standsUpright() == upright) return true
            SystemClock.sleep(200)
        }
        return false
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

    /** Both players hide the system bars with their controls. */
    protected fun waitForNoControls() = waitFor("the controls and the system bars to hide") {
        button(R.string.common_back)() == null && visibleBars() == 0
    }

    /** How many of the status bar and the navigation bar are visible. */
    protected fun visibleBars(): Int = window { view ->
        listOf(WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars()).count { view.rootWindowInsets.isVisible(it) }
    }

    /** Taps in the middle of the width, at the part [down] of the height. */
    protected fun tapThePicture(down: Float = 0.5f) {
        val (width, height) = window { it.width to it.height }
        move(width / 2f, height * down, width / 2f, height * down, steps = 0)
    }

    /**
     * Taps [node] as soon as it is there. [tap] waits a second for the screen to come to rest, which is long for controls
     * that hide after a few seconds, and they do not move.
     */
    protected fun tapAtOnce(node: () -> AccessibilityNodeInfo?) {
        var found: AccessibilityNodeInfo? = null
        waitFor("something to tap") {
            found = node()
            found != null
        }
        val bounds = checkNotNull(found).bounds()
        move(bounds.exactCenterX(), bounds.exactCenterY(), bounds.exactCenterX(), bounds.exactCenterY(), steps = 0)
    }

    /** A finger that goes down, moves in [steps] and is lifted. Without steps it is a tap. */
    protected fun move(fromX: Float, fromY: Float, toX: Float, toY: Float, steps: Int = 10) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY)
        for (step in 1..steps) {
            // The system takes a gesture from the edge by its speed, so the finger takes its time.
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / steps, fromY + (toY - fromY) * step / steps)
        }
        send(MotionEvent.ACTION_UP, toX, toY)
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
