package app.suprnova

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.graph.AppParts
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeLeaving
import app.suprnova.core.parts.FakePublicFiles
import app.suprnova.core.parts.FakeSecretReader
import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.screens.FakeSetupViewModel
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.ViewModels
import app.suprnova.core.storage.AppDatabase
import app.suprnova.fakeprovider.FakeProvider
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The real app and the real CoreGraph. What a computer does not have is replaced: the database opens with Android's
 * SQLite, because the bundled one has no library for it, and the stored login comes from a fake, because there is no
 * key store. What is not written yet is replaced too: Leaving, the view model of the setup and the public files.
 */
class StartingApp : SuprnovaApp() {
    lateinit var graph: CoreGraph

    override fun createParts(): AppParts {
        graph = super.createParts() as CoreGraph
        put("database", AppDatabase.open(this, AndroidSQLiteDriver()))
        put("secretReader", FakeSecretReader().apply {
            calls.set("login", VaultResult.Ok(Login(FakeProvider.USER, FakeProvider.PASSWORD)))
        })
        put("publicFiles", FakePublicFiles().apply {
            calls.set("channelReference", null)
            calls.set("download", FileResult.Failed(SyncProblem.NO_ANSWER))
        })
        val leave = Calls().apply { set("leave", LeaveAction.STOP) }
        val models = object : ViewModels by graph.viewModels {
            @Composable
            override fun setup(): SetupViewModel = FakeSetupViewModel()
        }
        return object : AppParts by graph {
            override val viewModels = models
            override val leaving = FakeLeaving(leave)
        }
    }

    private fun put(part: String, value: Any) =
        CoreGraph::class.java.getDeclaredField("$part\$delegate").apply { isAccessible = true }.set(graph, lazyOf(value))
}

/** Does the app, with the real CoreGraph, start on a TV and reach its first screen? */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = StartingApp::class)
class StartTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<StartingApp>()

    @Test
    fun aNewInstallReachesTheSetup() = assertStartsWith("setup")

    @Test
    fun withAnAccountTheAppReachesLiveTvAndReadsTheProvider() = FakeProvider().use { provider ->
        runBlocking { setUp(provider.address) }

        assertStartsWith("live_tv") {
            // The work in the background goes on over the main thread.
            compose.waitUntil(30_000) {
                shadowOf(Looper.getMainLooper()).idle()
                provider.requests.any { "get_live_streams" in it }
            }
        }
    }

    /** What a finished setup leaves behind. */
    private suspend fun setUp(address: String) {
        val graph = app.graph
        val facts = AccountFacts(expiresAt = null, maxConnections = 1, activeConnections = 0, allowsTs = true, allowsHls = true)
        val account = (graph.accountStore.create("Home", listOf(address), ServerNumber(1), facts) as Written.Ok).value
        val owner = (graph.userStore.createOwner() as Written.Ok).value
        graph.settings.set(SettingName.ACCOUNT_IN_USE, account.value.toString())
        graph.settings.set(SettingName.PROFILE_IN_USE, owner.value.toString())
        graph.settings.set(SettingName.SETUP_FINISHED, "1")
    }

    private fun assertStartsWith(page: String, andThen: () -> Unit = {}) {
        shadowOf(app.getSystemService(UiModeManager::class.java)).setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION)
        val activity = Robolectric.buildActivity(TvActivity::class.java).setup()

        compose.waitUntilAtLeastOneExists(hasTestTag("page:$page"), 30_000)
        andThen()
        activity.pause().stop().destroy()
    }
}
