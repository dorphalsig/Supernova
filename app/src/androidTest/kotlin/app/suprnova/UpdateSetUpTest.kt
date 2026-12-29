package app.suprnova

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Written
import app.suprnova.core.storage.AppDatabase
import java.io.File
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first half of the update test: sets up the older version as a user does and leaves its data for [UpdateTest].
 *
 * scripts/update-test.sh compiles this file with the older commit. So it stands alone and uses only what that commit has too:
 * its [TabletAppTest] and its parts.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class UpdateSetUpTest : TabletAppTest() {
    @Test
    fun theOlderVersionIsSetUpAndUsed() {
        assumeUpdateTest()
        start()
        setUp()
        chooseGermany()

        // The one is watched and a favorite, the other only watched.
        watch(R.string.common_topic_kids, UPDATE_FAVORITE) {
            val title = checkNotNull(playing())
            assertTrue(runBlocking { graph.userStore.addFavorite(ProfileId(1), title) } is Written.Ok)
        }
        watch(R.string.common_topic_news, UPDATE_WATCHED) { waitForPicture() }

        waitFor("the movies of the provider", LONG) {
            runBlocking { graph.catalogStore.listState(AccountId(1), ListType.MOVIE).lastComplete != null }
        }
        // As after a setup whose loading screen was left without its button, which the versions before S52 then showed at
        // each start. The versions since S52 have no such setting, so it is looked up by its name and left out there.
        SettingName.entries.firstOrNull { it.name == "PICTURE_NOTICE_SEEN" }?.let { notice ->
            assertTrue(runBlocking { graph.settings.set(notice, "0") } is Written.Ok)
        }
        updatePortFile().writeText("${provider.port}")
        Log.i("TestResult", "Set up with version ${AppDatabase.VERSION} of the database")
    }

    private fun chooseGermany() {
        val germany = Locale("", "DE").displayCountry
        // The device's country has no channels, so everything shows.
        tap(button(R.string.common_everything))
        waitFor("the menu of the regions") { sees(R.string.live_region) && button(germany)() != null }
        tap(button(germany))
        waitFor("$germany on the button, without the menu") { button(germany)() != null && !sees(R.string.live_region) }
    }

    /** Plays [channel] of [topic], does [meanwhile] and goes back to the list. */
    private fun watch(topic: Int, channel: String, meanwhile: () -> Unit) {
        tap(button(topic))
        val row: () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isClickable && channel in it.texts() } }
        waitFor(channel, LONG) { row() != null }
        tap(row)
        waitFor("$channel to play", LONG) { playing() != null }
        meanwhile()
        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { row() != null }
        waitFor("the channel to stop", LONG) { playing() == null }
    }
}

/** Both are channels of Germany at the fake provider. */
internal const val UPDATE_FAVORITE = "Sample Kids 1"
internal const val UPDATE_WATCHED = "Sample News 1"

/** The older app knows the fake provider by its port. This file in the data of the app tells it to [UpdateTest]. */
internal fun updatePortFile() = File(ApplicationProvider.getApplicationContext<Context>().noBackupFilesDir, "update-test-port")

/** Both halves are skipped unless scripts/update-test.sh runs them, because one alone proves nothing. */
internal fun assumeUpdateTest() =
    assumeTrue("needs scripts/update-test.sh", InstrumentationRegistry.getArguments().containsKey("update"))
