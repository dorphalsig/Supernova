package app.suprnova

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.playback.TitleState
import app.suprnova.fakeprovider.FakeProvider
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A movie plays on a tablet held upright, then the log is saved from Settings and tells what happened to its picture. The
 * request for Android's dialog is answered with a file of the test, because the dialog differs from device to device.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class SaveLogTest : TabletAppTest() {
    private val file = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "saved-log.txt")

    /** The name that the app offered to the dialog. */
    @Volatile private var offered: String? = null

    private val dialog = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_CREATE_DOCUMENT) return null
            offered = intent.getStringExtra(Intent.EXTRA_TITLE)
            return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        }
    }

    @Test
    fun theSavedLogTellsWhatHappenedToThePictureOfAMovie() {
        file.delete()
        start()
        logIn()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        turn(upright = true)
        tap(button(R.string.common_movies))
        val title = graph.englishTitles().first()
        waitFor("the card of $title", LONG) { card(title)() != null }
        tap(card(title))
        tap(button(R.string.common_play))
        val movie = PlayedMovie(graph.titlePlayer, provider, { what, isThere -> waitFor(what, LONG, isThere) }, ::showsPicture)
        movie.waitForPicture()
        var number = 0L
        instrumentation.runOnMainSync { number = (graph.titlePlayer.state.value as TitleState.Playing).movie.card.movie.value }

        tapControl(R.string.common_back)
        // "Play" gives way to "Start from the beginning" only if the movie played long enough.
        waitFor("the page of the movie") {
            (button(R.string.common_play)() != null || button(R.string.movie_page_from_start)() != null) && visibleBars() == 2
        }
        tap(button(R.string.common_back))
        waitFor("the card of $title", LONG) { card(title)() != null }
        tap(button(R.string.common_settings))
        waitFor("the PIN prompt") { sees(R.string.pin_enter_for_settings) }
        enterPin()
        tap(button(R.string.settings_about))
        instrumentation.addMonitor(dialog)
        try {
            tap(button(R.string.settings_save_log))
            waitFor("\"Log saved\"") { sees(R.string.settings_log_saved) }
        } finally {
            instrumentation.removeMonitor(dialog)
        }

        val log = file.readText()
        log.lineSequence().forEach { Log.i("TestResult", it) }
        assertTrue("$offered", offered.orEmpty().startsWith("suprnova-log-"))
        assertTrue(log, log.startsWith("Suprnova "))
        for (start in listOf("Device: ", "Android ", "Screen: ")) assertTrue("$start is missing", log.lines().any { it.startsWith(start) })
        val stream = "Stream $number"
        for (line in listOf(
            "$stream opens, the device is UPRIGHT", ": attached to the player", "the view is",
            "$stream: the black cover is taken away", "$stream: 1 video tracks, one chosen true", "$stream: video decoder ",
            "$stream: the video is ", "$stream: first picture reported", "$stream: the player stops", " released",
        )) assertTrue("\"$line\" is missing", line in log)
        assertTrue("the surface has no size in the log", Regex("""view \d+: surface is \d+x\d+""").containsMatchIn(log))
        assertFalse("a name of a decoder is missing", "video decoder [String removed]" in log)
        for (private in listOf("://", FakeProvider.PASSWORD, FakeProvider.USER, title)) assertFalse("$private is in the log", private in log)
    }
}
