package app.suprnova

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.work.WorkManager
import app.suprnova.core.testing.FakeClock
import com.mikepenz.aboutlibraries.Libs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun theTvActivityStartsAndOnlyStaysOnATv() {
        assertStays(TvActivity::class.java, if (context.isTelevision()) TvActivity::class.java else TabletActivity::class.java)
    }

    @Test
    fun theTabletActivityStartsAndOnlyStaysOffATv() {
        assertStays(TabletActivity::class.java, if (context.isTelevision()) TvActivity::class.java else TabletActivity::class.java)
    }

    @Test
    fun workManagerTakesItsConfigurationFromTheApp() {
        WorkManager.getInstance(context).cancelAllWork().result.get()
    }

    @Test
    fun theListOfLicensesIsInTheApp() {
        val id = context.resources.getIdentifier("aboutlibraries", "raw", context.packageName)
        val json = context.resources.openRawResource(id).bufferedReader().use { it.readText() }
        assertTrue(Libs.Builder().withJson(json).build().libraries.isNotEmpty())
    }

    @Test
    fun fakesOfCoreAreUsableOnADevice() {
        assertEquals(7, FakeClock(7)())
    }

    private fun assertStays(start: Class<out Activity>, expected: Class<out Activity>) {
        context.startActivity(Intent(context, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val deadline = System.currentTimeMillis() + 60_000
        var resumed: List<Class<*>> = emptyList()
        while (resumed != listOf(expected) && System.currentTimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .map { it.javaClass }
            }
            Thread.sleep(200)
        }
        assertEquals(listOf(expected), resumed)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).forEach { it.finish() }
        }
    }
}
