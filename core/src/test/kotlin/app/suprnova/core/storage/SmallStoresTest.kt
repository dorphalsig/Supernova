package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Written
import app.suprnova.core.parts.FakeCleanup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Do settings, job states, hosts and picture facts survive a restart, and do their flows tell of changes? */
@RunWith(AndroidJUnit4::class)
class SmallStoresTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var database = AppDatabase.open(context, AndroidSQLiteDriver())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cleanup = FakeCleanup()
    private var time = 100L
    private var testBuild = false

    private fun settings() = RealSettings(database, cleanup, scope, Dispatchers.Default) { testBuild }
    private fun jobs() = RealJobStore(database, cleanup, Dispatchers.Default) { time }
    private fun hosts() = RealHostStore(database, cleanup, Dispatchers.Default) { time }
    private fun pictures() = RealPictureStore(database, cleanup, Dispatchers.Default)

    private val ok = Written.Ok(Unit)
    private val account = AccountId(1)

    /** Waits for the flags to end. One that still reads when the database closes fails, and the next `runTest` reports it. */
    @After
    fun close() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private fun restart() {
        database.close()
        database = AppDatabase.open(context, AndroidSQLiteDriver())
    }

    @Test
    fun aSettingThatWasNeverWrittenHasItsDefault() = runBlocking {
        val on = setOf(SettingName.PUBLIC_GUIDES, SettingName.CHANNEL_REFERENCE, SettingName.PROVIDER_PICTURES)
        val none = setOf(SettingName.ACCOUNT_IN_USE, SettingName.PROFILE_IN_USE, SettingName.PIN_WAIT_STARTED, SettingName.PIN_WAIT_BOOT)
        val settings = settings()
        for (name in SettingName.entries) {
            val expected = when (name) {
                in on -> "1"
                in none -> null
                else -> "0"
            }
            assertEquals(name.name, expected, settings.get(name))
        }
        for (name in on) assertEquals(name.name, true, settings.flag(name).value)
        assertEquals(false, settings.flag(SettingName.SETUP_FINISHED).value)
    }

    @Test
    fun theDebugLogIsOnInATestBuild() = runBlocking {
        testBuild = true
        assertEquals("1", settings().get(SettingName.DEBUG_LOG))
        assertEquals(true, settings().flag(SettingName.DEBUG_LOG).value)
    }

    @Test
    fun aSettingSurvivesARestartUnderItsNameInLowercase() = runBlocking {
        assertEquals(ok, settings().set(SettingName.SETUP_FINISHED, "1"))
        restart()
        assertEquals("1", settings().get(SettingName.SETUP_FINISHED))
        val stored = database.useReaderConnection { connection ->
            connection.usePrepared("SELECT name FROM setting") {
                it.step()
                it.getText(0)
            }
        }
        assertEquals("setup_finished", stored)
    }

    @Test
    fun aFlagFollowsItsSetting() = runBlocking {
        val settings = settings()
        settings.flag(SettingName.PUBLIC_GUIDES).test {
            assertEquals(true, awaitItem())
            settings.set(SettingName.PUBLIC_GUIDES, "0")
            assertEquals(false, awaitItem())
            settings.set(SettingName.PUBLIC_GUIDES, "1")
            assertEquals(true, awaitItem())
        }
    }

    @Test
    fun aJobKeepsItsResultsOverARestart() = runBlocking {
        val step = DueStep(account, SyncStep.MOVIES, "7")
        assertEquals(ok, jobs().tried(step))
        time = 200
        assertEquals(ok, jobs().failed(step, SyncProblem.REFUSED))
        assertEquals(ok, jobs().failed(step, SyncProblem.EMPTY))
        restart()
        jobs().jobs(account).test {
            assertEquals(listOf(JobState(step, 100, null, 2, SyncProblem.EMPTY)), awaitItem())
            time = 300
            jobs().finished(step)
            assertEquals(listOf(JobState(step, 100, 300, 0, null)), awaitItem())
            time = 400
            jobs().tried(step)
            assertEquals(listOf(JobState(step, 400, 300, 0, null)), awaitItem())
            jobs().failed(step, SyncProblem.NO_ANSWER)
            assertEquals(listOf(JobState(step, 400, 300, 1, SyncProblem.NO_ANSWER)), awaitItem())
        }
    }

    @Test
    fun anAccountSeesItsJobsAndThoseOfNoAccount() = runBlocking {
        val own = DueStep(account, SyncStep.CHANNELS)
        val shared = DueStep(null, SyncStep.PUBLIC_GUIDE, "line")
        jobs().tried(own)
        jobs().tried(shared)
        jobs().tried(DueStep(AccountId(2), SyncStep.CHANNELS))
        jobs().jobs(account).test { assertEquals(listOf(shared, own), awaitItem().map { it.step }) }
    }

    @Test
    fun aKnownHostChangesNothing() = runBlocking {
        hosts().hosts(account).test {
            assertEquals(emptyList<StoredHost>(), awaitItem())
            assertEquals(ok, hosts().met(account, "pictures.example", HostPurpose.PICTURE))
            assertEquals(listOf(StoredHost("pictures.example", HostPurpose.PICTURE, 100)), awaitItem())
            time = 200
            assertEquals(ok, hosts().met(account, "pictures.example", HostPurpose.PICTURE))
            hosts().met(AccountId(2), "other.example", HostPurpose.STREAM)
            hosts().met(account, "pictures.example", HostPurpose.STREAM)
            assertEquals(
                listOf(StoredHost("pictures.example", HostPurpose.PICTURE, 100), StoredHost("pictures.example", HostPurpose.STREAM, 200)),
                awaitItem(),
            )
        }
        restart()
        hosts().hosts(account).test { assertEquals(2, awaitItem().size) }
    }

    @Test
    fun eachFactOfAPictureKeepsTheOther() = runBlocking {
        val address = "{server}/logo.png"
        assertNull(pictures().facts(address))
        assertEquals(ok, pictures().failed(address, 50))
        assertEquals(PictureFacts(50, null), pictures().facts(address))
        assertEquals(ok, pictures().saveDarkPlate(address, true))
        assertEquals(ok, pictures().failed(address, 60))
        restart()
        assertEquals(PictureFacts(60, true), pictures().facts(address))
    }
}
