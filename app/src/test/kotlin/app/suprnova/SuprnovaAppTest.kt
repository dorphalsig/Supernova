package app.suprnova

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.suprnova.core.graph.AppParts
import app.suprnova.core.images.LetterLogo
import app.suprnova.core.images.NoBackdrop
import app.suprnova.core.images.TitlePoster
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAppParts
import app.suprnova.core.parts.FakeDailyWork
import app.suprnova.core.parts.FakeLeaving
import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.StartScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The app with fakes in place of the real parts. */
class FakedApp : SuprnovaApp() {
    val models = FakeViewModels()
    val work = Calls()
    val leave = Calls()
    val factory = object : WorkerFactory() {
        override fun createWorker(appContext: android.content.Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? = null
    }

    override fun createParts(): AppParts {
        work.set("factory", factory)
        leave.set("leave", LeaveAction.STOP)
        return FakeAppParts().apply {
            calls.set("viewModels", models)
            calls.set("leaving", FakeLeaving(leave))
            calls.set("dailyWork", FakeDailyWork(work))
            calls.set("videoArea", FakeVideoArea())
            calls.set("channelLogo", LetterLogo)
            calls.set("poster", TitlePoster)
            calls.set("backdrop", NoBackdrop)
        }
    }
}

/** Do Android's events reach the parts, and does each activity stay only on its kind of device? */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = FakedApp::class)
class SuprnovaAppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<FakedApp>()

    @Before
    fun onATv() = useDevice(Configuration.UI_MODE_TYPE_TELEVISION)

    private fun useDevice(type: Int) {
        shadowOf(app.getSystemService(UiModeManager::class.java)).setCurrentModeType(type)
    }

    private fun waitForPage(page: String) = compose.waitUntilAtLeastOneExists(hasTestTag("page:$page"), 5_000)

    @Test
    fun stoppingTheTvActivityTellsLeavingOnce() {
        val activity = Robolectric.buildActivity(TvActivity::class.java).setup()
        waitForPage("live_tv")
        assertEquals(emptyList<String>(), app.leave.names())

        activity.pause().stop()

        assertEquals(listOf("leave" to listOf<Any?>(false), "hidden" to emptyList()), app.leave.made)
    }

    @Test
    fun onlyStoppingTheTabletActivityTellsLeaving() {
        useDevice(Configuration.UI_MODE_TYPE_NORMAL)
        val activity = Robolectric.buildActivity(TabletActivity::class.java).setup()
        waitForPage("live_tv")

        // Also comes when another app opens beside this one.
        activity.userLeaving().pause()
        assertEquals(emptyList<String>(), app.leave.names())
        activity.stop()

        assertEquals(listOf("hidden", "windowClosed"), app.leave.names())
    }

    @Test
    fun darkModeDisplaySizeAndFontSizeChangeTheTvActivityWithoutARestart() = changesWithoutARestart(TvActivity::class.java)

    @Test
    fun darkModeDisplaySizeAndFontSizeChangeTheTabletActivityWithoutARestart() {
        useDevice(Configuration.UI_MODE_TYPE_NORMAL)
        changesWithoutARestart(TabletActivity::class.java)
    }

    /** Robolectric restarts an activity, as Android does, for a change that its entry in the manifest does not name. */
    private fun changesWithoutARestart(kind: Class<out ComponentActivity>) {
        val controller = Robolectric.buildActivity(kind).setup()
        val activity = controller.get()
        waitForPage("live_tv")
        fun density() = compose.onNodeWithTag("page:live_tv").fetchSemanticsNode().layoutInfo.density
        val before = density()

        for (change in listOf("+night", "+xxhdpi")) {
            RuntimeEnvironment.setQualifiers(change)
            controller.configurationChange()
            assertSame(change, activity, controller.get())
        }
        RuntimeEnvironment.setFontScale(1.3f)
        controller.configurationChange()
        assertSame("font size", activity, controller.get())

        // The open screen follows the new values.
        compose.waitForIdle()
        assertEquals(3f, density().density)
        assertEquals(1.3f, density().fontScale)
        assertNotEquals(before.density, density().density)
    }

    @Test
    fun theDailyWorkIsScheduledOnceForEachProcess() {
        Robolectric.buildActivity(TvActivity::class.java).setup().pause().stop().destroy()
        Robolectric.buildActivity(TvActivity::class.java).setup()

        assertEquals(1, app.work.names().count { it == "schedule" })
        assertSame(app.factory, app.workManagerConfiguration.workerFactory)
    }

    @Test
    fun afterAndroidEndedTheProcessTheAppBeginsAtStart() {
        val first = Robolectric.buildActivity(TvActivity::class.java).setup()
        waitForPage("live_tv")
        app.models.liveTvModel.playerOpens.tryEmit(Unit)
        waitForPage("player")
        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()

        app.models.appModel.start.value = StartScreen.SETUP
        Robolectric.buildActivity(TvActivity::class.java).setup(saved)

        waitForPage("setup")
    }

    @Test
    fun theTvActivityStartsTheTabletActivityOnATablet() {
        useDevice(Configuration.UI_MODE_TYPE_NORMAL)

        val activity = Robolectric.buildActivity(TvActivity::class.java).create()

        assertEquals(TabletActivity::class.java.name, shadowOf(activity.get()).nextStartedActivity.component?.className)
        assertEquals(true, activity.get().isFinishing)
        activity.start().stop()
        assertEquals(emptyList<String>(), app.leave.names())
    }

    @Test
    fun theTabletActivityStartsTheTvActivityOnATv() {
        val activity = Robolectric.buildActivity(TabletActivity::class.java).create()

        assertEquals(TvActivity::class.java.name, shadowOf(activity.get()).nextStartedActivity.component?.className)
        assertEquals(true, activity.get().isFinishing)
    }
}
