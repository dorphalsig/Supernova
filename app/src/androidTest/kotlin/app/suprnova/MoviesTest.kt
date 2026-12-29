package app.suprnova

import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.Window
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.storage.MovieCatalog
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Android calls a frame that takes longer a frozen frame. */
private const val FROZEN_NANOS = 700_000_000L
private const val COLUMNS = 6
private const val PRESSES = 20

/** The movie wall of a TV with as many movies as a large provider has. */
@RunWith(AndroidJUnit4::class)
class MoviesTest : TvAppTest() {
    @Test
    fun twentyPressesOfDownReachRow21WithoutAFrozenFrame() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { parts.hasReadTheMovies() }
        parts.addMovies(MovieCatalog.MOVIES)

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the topics") { node -> node.texts().none { "Sample" in it } }
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the menu") { text(R.string.common_live_tv) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("the movies of the menu") { text(R.string.common_movies) in it.texts() }

        val durations = CopyOnWriteArrayList<Long>()
        val thread = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ -> durations += metrics.getMetric(FrameMetrics.TOTAL_DURATION) }
        onActivity { it.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
        try {
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFocus("a movie") { node -> node.texts().any { it.startsWith("Movie ") } }
            repeat(PRESSES) { press(KeyEvent.KEYCODE_DPAD_DOWN) }

            val expected = titleAt(PRESSES * COLUMNS)
            waitForFocus("\"$expected\", the first card of row ${PRESSES + 1}") { expected in it.texts() }
        } finally {
            onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
        }

        val shown = nodes().filter { it.isClickable }.mapNotNull { card -> card.texts().firstOrNull { it.startsWith("Movie ") } }
        assertTrue("$shown", shown.size > COLUMNS)
        assertEquals("a movie shows twice", shown.distinct(), shown)

        assertTrue("no frame was measured", durations.isNotEmpty())
        Log.i("TestResult", "${durations.size} frames, the longest took ${durations.max() / 1_000_000} ms")
        assertEquals("frozen frames, in ns", emptyList<Long>(), durations.filter { it > FROZEN_NANOS })
    }

    /** The title of the movie at this place of "newest first", as the store of the app gives it. */
    private fun titleAt(index: Int): String = runBlocking {
        val filter = parts.gate.filter(ProfileId(1))
        parts.movieStore.newest(filter, AccountId(1), language = "en", after = null, index + 1).movies[index].name.title
    }
}
