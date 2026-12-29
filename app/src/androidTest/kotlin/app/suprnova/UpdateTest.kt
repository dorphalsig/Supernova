package app.suprnova

import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.storage.AppDatabase
import app.suprnova.fakeprovider.FakeProvider
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The second half of the update test: this version is installed over the one that [UpdateSetUpTest] set up. It opens on Home
 * and still has the login, the PIN, the region, the favorites and the history. A channel plays, and Movies shows movies.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class UpdateTest : TabletAppTest(installedPort = portOfTheSetUp()) {
    @Test
    fun everythingIsStillThereAfterTheUpdate() {
        open()
        waitFor("Home without a login or a PIN", LONG) {
            assertFalse("The app asks for the login", sees(R.string.setup_welcome))
            assertFalse("The app asks for a new PIN", sees(R.string.setup_choose_pin_title))
            assertFalse("The app shows the loading screen", sees(R.string.loading_title))
            sees(R.string.home_recent) && sees(R.string.home_favorites)
        }
        Log.i("TestResult", "Opened on Home with version ${AppDatabase.VERSION} of the database")
        waitFor("the new movies on Home", LONG) { sees(R.string.home_movies) }
        openLiveTv()
        waitFor("the region") { button(Locale("", "DE").displayCountry)() != null }

        // The app never shows these two. They were encrypted by the older version.
        assertEquals(VaultResult.Ok(Login(FakeProvider.USER, FakeProvider.PASSWORD)), runBlocking { graph.secretReader.login(AccountId(1)) })
        assertEquals(VaultResult.Ok("1234"), runBlocking { graph.pinVault.readPin() })

        // The version before had stored the movies, so no new load is needed.
        tap(button(R.string.common_movies))
        waitFor("the wall of the movies") { sees(R.string.movies_recently_added) && movies().isNotEmpty() }
        Log.i("TestResult", "${movies().size} movies on the screen. Requests since the update: ${provider.requests}")
        openLiveTv()

        openList(R.string.common_favorites, listOf(UPDATE_FAVORITE))
        // The channel watched last comes first.
        openList(R.string.common_recently_watched, listOf(UPDATE_WATCHED, UPDATE_FAVORITE))
        tap { rows().firstOrNull { UPDATE_WATCHED in it.texts() } }
        waitForPicture()
        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { channel()() != null }
    }

    private fun openList(name: Int, channels: List<String>) {
        waitFor("\"${text(name)}\" among the topics") { button(name)() != null }
        tap(button(name))
        waitFor("only $channels in \"${text(name)}\"") {
            rows().map { row -> row.texts().first { "Sample" in it } } == channels
        }
    }

    private fun rows(): List<AccessibilityNodeInfo> = nodes().filter { node -> node.isClickable && node.texts().any { "Sample" in it } }

    /** Every movie of the fake provider begins with "The". */
    private fun movies() = nodes().filter { node -> node.isClickable && node.texts().any { it.startsWith("The ") } }
}

private fun portOfTheSetUp(): Int {
    assumeUpdateTest()
    return updatePortFile().readText().toInt()
}
