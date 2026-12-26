package app.suprnova

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.graph.AppParts
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The real app, with a handler that stands for the one of Android. */
class AppWithAnEarlierHandler : SuprnovaApp() {
    val handled = mutableListOf<Throwable>()

    override fun createParts(): AppParts {
        Thread.setDefaultUncaughtExceptionHandler { _, error -> handled += error }
        return super.createParts()
    }
}

/** Does a crash leave its classes and stack in the log file, and nothing that it says? */
@RunWith(AndroidJUnit4::class)
@Config(application = AppWithAnEarlierHandler::class)
class UncaughtErrorTest {
    private val app = ApplicationProvider.getApplicationContext<AppWithAnEarlierHandler>()
    private val before = Thread.getDefaultUncaughtExceptionHandler()

    // A test build keeps the file where a computer can fetch it.
    private fun logText() = listOf(File(app.filesDir, "log/log.txt"), File(app.getExternalFilesDir(null), "log.txt"))
        .filter { it.exists() }.joinToString("") { it.readText() }

    @After
    fun removeTheHandler() = Thread.setDefaultUncaughtExceptionHandler(null)

    @Test
    fun aStartWritesALineIntoTheLogFile() {
        assertTrue(logText().contains("app The app starts"))
    }

    @Test
    fun anUncaughtErrorIsLoggedWithoutItsMessagesAndGoesOn() {
        val error = IllegalStateException("secret words", IllegalArgumentException("more secret words"))

        checkNotNull(before).uncaughtException(Thread.currentThread(), error)

        val text = logText()
        assertTrue(text.contains("error java.lang.IllegalStateException"))
        assertTrue(text.contains("caused by java.lang.IllegalArgumentException"))
        assertTrue(text.contains("at app.suprnova.UncaughtErrorTest."))
        assertFalse(text.contains("secret"))
        assertEquals(listOf<Throwable>(error), app.handled)
    }
}
