package app.suprnova

import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.R
import app.suprnova.core.common.TitleId
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.storage.AppDatabase
import app.suprnova.fakeprovider.FakeProvider
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description

internal const val SECOND = 1_000L

/** For steps that wait for the provider, the store or a decoder of a slow emulator. */
internal const val LONG = 120 * SECOND

/** More cards than a row of Home shows side by side here. */
private const val MOST_CARDS = 12

/** One of these stands on Home, whatever it shows. */
private val HOME_TEXTS = listOf(
    R.string.home_recent, R.string.home_favorites, R.string.home_topics, R.string.home_movies, R.string.home_loading_title, R.string.home_none,
)

/**
 * The real TV app with the real CoreGraph and a fake provider, used with the keys of a remote only. The test sees what
 * the accessibility service of Android sees: the texts, the focus and the picture of the screen.
 *
 * This class has the steps of a person. The classes of the single stories extend it.
 *
 * An instrumented test cannot end its own process. So a start is a new CoreGraph on the stored files, and a new activity.
 */
abstract class TvAppTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = ApplicationProvider.getApplicationContext<Context>() as SuprnovaApp
    protected val texts: Resources = app.resources
    protected val provider = FakeProvider()
    private var activity: ActivityScenario<TvActivity>? = null

    private val graph get() = app.parts as CoreGraph

    /** Says where the app stood when a test failed. scripts/device-test.sh prints this tag. */
    @get:Rule
    val report = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) {
            Log.i("TestResult", "${description.methodName}: ${e.message}")
            Log.i("TestResult", "requests: ${provider.requests}")
            Log.i("TestResult", "player: ${onMain { graph.tuner.state.value::class.simpleName }}")
            File(app.filesDir, "log").walk().filter { it.isFile }.forEach { file ->
                file.readLines().takeLast(150).forEach { Log.i("TestResult", it) }
            }
            end()
            provider.close()
        }

        override fun succeeded(description: Description) {
            end()
            provider.close()
        }
    }

    @Before
    fun newInstall() {
        assumeTrue("needs a TV", app.isTelevision())
        end()
        app.deleteDatabase(AppDatabase.NAME)
        listOf(app.filesDir, app.noBackupFilesDir).flatMap { it.listFiles().orEmpty().toList() }
            // The database of WorkManager may be open, from another test.
            .filterNot { "workdb" in it.name }.forEach { it.deleteRecursively() }
        useNewGraph()
    }

    // The steps of the person

    /**
     * The login, the PIN and the first load, then from Home to the list of the channels.
     *
     * @param withAddress what the person does after typing the address. It must leave the focus on that field
     */
    protected fun setUp(withAddress: () -> Unit = {}) {
        logIn(withAddress)
        // The topics show on Home once the channels are sorted, so Live TV has them at once.
        waitForText(R.string.home_topics)
        openLiveTv()
    }

    /** The login and the PIN. Home opens at once and fills by itself. */
    protected fun logIn(withAddress: () -> Unit = {}) {
        waitFor("the login or the notice about memory") { sees(R.string.setup_welcome) || sees(R.string.setup_low_memory_title) }
        if (sees(R.string.setup_low_memory_title)) press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForFocus("the address") { it.isEditable }
        type(provider.address)
        withAddress()
        moveDownTo(R.string.common_username)
        type(FakeProvider.USER)
        moveDownTo(R.string.common_password)
        type(FakeProvider.PASSWORD)
        moveDownTo(R.string.common_continue)
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        waitForText(R.string.setup_choose_pin_title)
        enterPin()
        waitForText(R.string.setup_repeat_pin_title)
        enterPin()
        waitForHome()
    }

    /**
     * A PIN, in the setup and in the PIN prompt: its 1 with OK on the number pad, the rest with the number keys.
     *
     * @param pin four digits that start with 1, the key that has the focus
     */
    protected fun enterPin(pin: String = "1234") {
        require(pin.startsWith("1"))
        waitForFocus("the 1 of the number pad") { "1" in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        pin.drop(1).forEach { press(KeyEvent.KEYCODE_0 + it.digitToInt()) }
    }

    /** Home shows, with a row or with what it says while there is none, and something on it has the focus. */
    protected fun waitForHome() = waitFor("Home with the focus", LONG) { onHome() && focused() != null }

    /** Whether Home shows. Its title is no sign, because the entry of the side menu has the same name on every main page. */
    protected fun onHome(): Boolean = HOME_TEXTS.any(::sees)

    /** From a card of Home or from its progress place: Left until the side menu is open, with the focus on its entry Home. */
    protected fun openMenuOfHome() = moveTo(KeyEvent.KEYCODE_DPAD_LEFT, R.string.common_home, presses = MOST_CARDS)

    /** From Home over the side menu to the page of the entry [name]. */
    protected fun openFromHome(name: Int) {
        waitForHome()
        openMenuOfHome()
        moveDownTo(name)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    /** From Home to the list of the channels. */
    protected fun openLiveTv() {
        openFromHome(R.string.common_live_tv)
        waitForChannelList()
    }

    /** A row has the focus, so OK plays a channel. Every channel of the fake provider has "Sample" in its name. */
    protected fun waitForChannelList() = waitForFocus("a channel", LONG) { node -> node.texts().any { "Sample" in it } }

    /** From the list of the channels over the menu to the wall of the movies. */
    protected fun openMovies() {
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the topics") { node -> node.texts().none { "Sample" in it } }
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the menu") { text(R.string.common_live_tv) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("the movies of the menu") { text(R.string.common_movies) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    protected fun waitForCard(title: String) = waitForFocus("the card of $title") { title in it.texts() }

    /** Plays the channel with the focus and returns it. */
    protected fun playFocusedChannel(not: TitleId? = null): TitleId {
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        return waitForPicture(not)
    }

    /** Waits until a channel other than [not] plays and its picture is on the screen. */
    protected fun waitForPicture(not: TitleId? = null): TitleId {
        var channel: TitleId? = null
        waitFor("a playing channel other than $not", LONG) {
            channel = onMain { (graph.tuner.state.value as? PlayerState.Playing)?.channel?.card?.title }
            channel != null && channel != not
        }
        waitFor("the picture of the channel", LONG) { showsPicture() }
        Log.i("TestResult", "Channel ${channel?.value} plays, and its picture is on the screen")
        return checkNotNull(channel)
    }

    // Start and end of the app

    protected fun start() {
        activity = ActivityScenario.launch(TvActivity::class.java)
    }

    /** Closes the activity. The parts of the app live on, as its process does. */
    protected fun closeApp() {
        activity?.moveToState(Lifecycle.State.DESTROYED)
        activity = null
    }

    /** Leaves the app and ends what its process would end. */
    protected fun end() {
        closeApp()
        onMain {
            graph.tuner.stop()
            graph.playerHolder.player?.release()
            graph.scope.cancel()
        }
        graph.database.close()
    }

    protected fun useNewGraph() {
        val graph = CoreGraph(app, publicHosts(app.assets)).also { it.logFile }
        SuprnovaApp::class.java.getDeclaredField("parts\$delegate").apply { isAccessible = true }.set(app, lazyOf(graph))
    }

    // What a test needs beside the steps of a person

    /** The real parts of the app under test. */
    protected val parts get() = graph

    /** Runs [use] with the activity, on the main thread. */
    protected fun onActivity(use: (TvActivity) -> Unit) = checkNotNull(activity).onActivity(use)

    // Keys and what is on the screen

    protected fun press(key: Int) = instrumentation.sendKeyDownUpSync(key)

    protected fun type(text: String) = instrumentation.sendStringSync(text)

    /** Presses Down until the control with the text [id] has the focus. */
    protected fun moveDownTo(id: Int) = moveTo(KeyEvent.KEYCODE_DPAD_DOWN, id, presses = 6)

    /** Presses [key], at most [presses] times, until the control with the text [id] has the focus. */
    private fun moveTo(key: Int, id: Int, presses: Int) {
        repeat(presses) {
            press(key)
            val end = SystemClock.uptimeMillis() + 2 * SECOND
            while (SystemClock.uptimeMillis() < end) {
                if (focused()?.texts().orEmpty().contains(text(id))) return
                SystemClock.sleep(100)
            }
        }
        throw AssertionError("The key $key does not lead to \"${text(id)}\". ${onScreen()}")
    }

    protected fun text(id: Int): String = texts.getString(id)

    protected fun sees(id: Int): Boolean = text(id) in nodes().flatMap { it.ownTexts() }

    protected fun waitForText(id: Int) = waitFor("\"${text(id)}\"", LONG) { sees(id) }

    protected fun waitForFocus(what: String, time: Long = 60 * SECOND, isRight: (AccessibilityNodeInfo) -> Boolean) =
        waitFor("the focus on $what", time) { focused()?.let(isRight) == true }

    protected fun waitFor(what: String, time: Long = 60 * SECOND, isThere: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + time
        while (!isThere()) {
            if (SystemClock.uptimeMillis() > end) throw AssertionError("Waited in vain for $what. ${onScreen()}")
            SystemClock.sleep(200)
        }
    }

    private fun onScreen() = "Focus: ${focused()?.texts()}. On the screen: ${nodes().flatMap { it.ownTexts() }}"

    protected fun focused(): AccessibilityNodeInfo? = nodes().lastOrNull { it.isFocused }

    protected fun nodes(): List<AccessibilityNodeInfo> = instrumentation.uiAutomation.rootInActiveWindow?.andBelow().orEmpty()

    /**
     * This element and all below it, as they are now. Android keeps the elements that it has read. When the focus moved in the topics,
     * it still named the old one after two seconds, so each element is read again.
     */
    private fun AccessibilityNodeInfo.andBelow(): List<AccessibilityNodeInfo> =
        if (!refresh()) emptyList() else listOf(this) + (0 until childCount).flatMap { getChild(it)?.andBelow().orEmpty() }

    private fun AccessibilityNodeInfo.ownTexts(): List<String> = listOfNotNull(text, contentDescription).map { it.toString() }

    protected fun AccessibilityNodeInfo.texts(): List<String> = andBelow().flatMap { it.ownTexts() }

    /** Is the middle of the screen a picture? Without one it is black, but for the small progress ring. */
    protected fun showsPicture(): Boolean {
        val screen = instrumentation.uiAutomation.takeScreenshot() ?: return false
        val middle = Rect(screen.width / 4, screen.height / 4, screen.width * 3 / 4, screen.height * 3 / 4)
        val points = (0 until 400).map { screen.getPixel(middle.left + it % 20 * middle.width() / 20, middle.top + it / 20 * middle.height() / 20) }
        return points.count { maxOf(Color.red(it), Color.green(it), Color.blue(it)) > 60 } > points.size / 4
    }

    private fun <T> onMain(work: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(work) }
        return checkNotNull(result).getOrThrow()
    }
}
