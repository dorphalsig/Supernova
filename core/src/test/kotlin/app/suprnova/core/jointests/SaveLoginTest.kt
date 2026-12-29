package app.suprnova.core.jointests

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.room3.useReaderConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.Login
import app.suprnova.core.common.Message
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.VaultResult
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.graph.stopWork
import app.suprnova.core.graph.useComputerDatabase
import app.suprnova.core.log.LogOutput
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakePublicFiles
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.screens.AccountForm
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.SetupState
import app.suprnova.core.secrets.RealVault
import app.suprnova.core.secrets.VaultKeys
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PageRequest
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import app.suprnova.fakeprovider.FakeProvider
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

private const val PIN = "1234"
private const val NEW_PASSWORD = "quokkamoss"
private const val NEW_USER = "zebrafjord"

/**
 * Saving a changed login or address in Settings, on one [CoreGraph] with the real gate, vault, database, connections and
 * sync, against the fake provider. Fakes are only the key store and the public files. The account comes from the real setup.
 */
@RunWith(AndroidJUnit4::class)
class SaveLoginTest {
    @get:Rule val folder = TemporaryFolder()

    private class TestKeys : VaultKeys {
        var key: SecretKey? = null

        @Volatile var broken = false
        override fun current(): SecretKey? = if (broken) throw ProviderException("broken") else key
        override fun renew(): SecretKey = KeyGenerator.getInstance("AES").run { init(256); generateKey() }.also { key = it }
    }

    private val provider = FakeProvider()
    private val keys = TestKeys()
    private val connections = CountingConnections()
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    private val models = mutableListOf<ViewModel>()
    private var account = AccountId(0)
    private var owner = ProfileId(0)
    private lateinit var pin: PinViewModel
    private lateinit var settings: SettingsViewModel

    /** The same server under another host name, so that it counts as a new address. */
    private val otherAddress get() = "http://localhost:${provider.port}"

    @Before
    fun setUpTheAccount() {
        LogOutput.detach()
        graph.useComputerDatabase()
        val vault = RealVault(
            folder.root, keys, { graph.settings.get(SettingName.SETUP_FINISHED) == "1" },
            { pass, purpose -> graph.gate.isValid(pass, purpose) }, graph.vaultThread,
        )
        replacePart("vault", vault)
        replacePart("secretReader", vault)
        replacePart("pinVault", vault)
        replacePart("connections", connections)
        replacePart("publicFiles", FakePublicFiles(Calls().apply {
            set("download", FileResult.Failed(SyncProblem.NO_ANSWER))
            set("channelReference", null as ChannelReference?)
        }))
        runTheSetup()
        account = AccountId(wait { graph.settings.get(SettingName.ACCOUNT_IN_USE)!!.toLong() })
        owner = ProfileId(wait { graph.settings.get(SettingName.PROFILE_IN_USE)!!.toLong() })
        untilLoaded()
        keepFavoriteAndHistory()
        pin = graph.pinViewModel().also { models += it as ViewModel }
        settings = graph.settingsViewModel().also { models += it as ViewModel }
    }

    @After
    fun end() {
        graph.stopWork(models)
        graph.database.close()
        provider.close()
        LogOutput.detach()
    }

    @Test
    fun aNewPasswordKeepsTheAccountTheFavoritesAndTheHistory() {
        val kept = kept()
        provider.password = NEW_PASSWORD
        refresh()
        until("the refresh is refused") { line(CatalogPart.CHANNELS) == PartState.Failed(SyncProblem.WRONG_LOGIN) }
        untilIdle()

        openForm()
        settings.setPassword(NEW_PASSWORD)
        save()
        until("saved") { settings.state.value.form == null }

        assertEquals(Login(FakeProvider.USER, NEW_PASSWORD), savedLogin())
        assertEquals(kept, kept())
        assertEquals(FakeProvider.USER, settings.state.value.username)
        // Without another tap.
        untilLoaded()
        assertNoPassword()
    }

    @Test
    fun aNewUsernameNeedsThePasswordAndKeepsTheRest() {
        val kept = kept()
        provider.username = NEW_USER
        provider.password = NEW_PASSWORD
        openForm()
        settings.setUsername(NEW_USER)
        save()

        assertTrue(form.password.marked)
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())

        settings.setPassword(NEW_PASSWORD)
        save()
        until("saved") { settings.state.value.form == null }

        assertEquals(Login(NEW_USER, NEW_PASSWORD), savedLogin())
        assertEquals(NEW_USER, settings.state.value.username)
        assertEquals(kept, kept())
        untilLoaded()
        assertNoPassword()
    }

    @Test
    fun aNewAddressOfTheSameProviderKeepsTheRestAndUsesOneConnection() {
        val kept = kept()
        openForm()
        settings.setAddress(0, otherAddress)
        connections.forgetPeak()
        save()
        until("saved") { settings.state.value.form == null }

        assertEquals(1, connections.most)
        assertEquals(listOf(otherAddress), addresses())
        assertEquals(kept, kept())
        untilLoaded()
    }

    @Test
    fun savingWithoutAChangeMakesARenewedAccountActive() {
        wait { graph.accountStore.saveFacts(account, AccountStatus.EXPIRED, null) }
        openForm()
        save()
        until("saved") { settings.state.value.form == null }

        assertEquals(AccountStatus.ACTIVE, facts().status)
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())
    }

    @Test
    fun everyErrorOfTheCheckLeavesEverythingAsItWas() {
        openForm()
        settings.setPassword("wrong")
        assertNothingSaved { assertMessage(R.string.common_login_wrong, form.password.error) }

        settings.setPassword("")
        provider.login("status", "Expired")
        provider.loginWithout("exp_date")
        assertNothingSaved { assertMessage(R.string.common_login_expired, form.message) }
        provider.reset()

        provider.fail(Fault.Status(513), Endpoint.LOGIN)
        assertNothingSaved { assertMessage(R.string.common_login_other_code, form.message, 513) }
        provider.reset()

        settings.setAddress(0, provider.refusedAddress)
        assertNothingSaved { assertMessage(R.string.common_login_no_answer, form.addresses.single().error) }

        settings.setAddress(0, otherAddress)
        provider.fail(Fault.EmptyObject, Endpoint.CATEGORIES)
        assertNothingSaved { assertMessage(R.string.settings_other_provider, form.message) }
        provider.reset()
        assertNoPassword()
    }

    @Test
    fun aLoginThatCannotBeStoredWritesTheOldAddressesBack() {
        openForm()
        settings.setAddress(0, otherAddress)
        provider.password = NEW_PASSWORD
        settings.setPassword(NEW_PASSWORD)
        val before = facts()
        keys.broken = true
        save()
        until("the check ended") { settings.state.value.form?.checking == false }
        keys.broken = false

        assertMessage(R.string.common_login_not_stored, form.message)
        assertEquals(listOf(provider.address), addresses())
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())
        assertEquals(before.status to before.checkedAt, facts().status to facts().checkedAt)
    }

    @Test
    fun aPassThatEndsDuringTheCheckSavesNothing() {
        openForm()
        provider.password = NEW_PASSWORD
        settings.setPassword(NEW_PASSWORD)
        settings.setAddress(0, otherAddress)
        provider.fail(Fault.Slow(500), Endpoint.LOGIN)
        val before = facts()
        save()
        assertTrue(form.checking)
        graph.gate.hidden()
        until("the check ended") { settings.state.value.form?.checking == false }

        assertTrue(settings.state.value.needsPin)
        assertEquals(NEW_PASSWORD, form.password.text)
        assertEquals(before.servers.map { it.url } to before.checkedAt, addresses() to facts().checkedAt)
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())
    }

    @Test
    fun cancelDuringTheCheckFreesTheConnectionAndSavesNothing() {
        openForm()
        settings.setPassword(NEW_PASSWORD)
        provider.fail(Fault.Silence, Endpoint.LOGIN)
        val asked = provider.requests.size
        save()
        until("the check asks") { provider.requests.size > asked }
        settings.editAccount(false)

        assertNull(settings.state.value.form)
        // At once, without waiting for the request.
        assertTrue(connections.catalogSocketsClosed())
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())
    }

    @Test
    fun leavingDuringTheCheckSavesNothing() {
        openForm()
        provider.password = NEW_PASSWORD
        settings.setPassword(NEW_PASSWORD)
        provider.fail(Fault.Slow(200), Endpoint.LOGIN)
        save()
        settings.leave()
        letRun(500)

        assertNull(settings.state.value.form)
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())
    }

    // The steps of a test

    private val form: AccountForm get() = settings.state.value.form!!

    private fun openForm() {
        pin.open(Purpose.SETTINGS)
        until("the prompt") { pin.state.value is PinState.Enter }
        pin.enter(PIN)
        until("the PIN is right") { pin.state.value == PinState.Correct }
        settings.open()
        until("the account is read") { settings.state.value.account != null && settings.state.value.username != null }
        settings.editAccount(true)
        until("the form") { settings.state.value.form != null }
    }

    private fun save() = settings.saveAccount()

    /** Saves, waits for the error that [check] expects, and compares the login, the addresses and the facts. */
    private fun assertNothingSaved(check: () -> Unit) {
        untilIdle()
        val before = facts()
        save()
        until("the check ended") { settings.state.value.form?.checking == false }
        check()
        val after = facts()
        assertEquals(before.copy(servers = emptyList()), after.copy(servers = emptyList()))
        assertEquals(listOf(provider.address), addresses())
        assertEquals(Login(FakeProvider.USER, FakeProvider.PASSWORD), savedLogin())
    }

    private fun assertMessage(id: Int, actual: Message?, vararg values: Any) =
        assertEquals(id to values.toList(), actual?.let { it.id to it.values })

    private fun assertNoPassword() {
        val state = settings.state.value.toString()
        assertTrue(listOf(NEW_PASSWORD, FakeProvider.PASSWORD).none { it in state })
    }

    private fun runTheSetup() {
        val setup = graph.setupViewModel().also { models += it as ViewModel }
        until("the setup") { setup.state.value != SetupState.Finished }
        setup.continueAfterMemoryNotice()
        setup.setAddress(0, provider.address)
        setup.setUsername(FakeProvider.USER)
        setup.setPassword(FakeProvider.PASSWORD)
        setup.submit()
        until("the PIN is asked for") { setup.state.value is SetupState.ChoosePin }
        setup.enterPin(PIN)
        setup.enterPin(PIN)
        until("the setup is finished") { setup.state.value == SetupState.Finished }
    }

    private fun keepFavoriteAndHistory() = wait {
        val filter = Filter(owner, showsAdult = false, kidsOnly = false, ageLimit = null)
        val list = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)
        val title = graph.liveStore.page(filter, PageRequest(account, list, after = null, from = 0, to = 1, now = 0))
            .rows.first().channel.title
        graph.userStore.addFavorite(owner, title)
        graph.userStore.watched(owner, title, 1_000)
    }

    /** The account in use with its favorites and its history. */
    private fun kept(): List<Any> {
        val favorites = rows("SELECT profile_id, saved_entry_id FROM favorite")
        val history = rows("SELECT profile_id, saved_entry_id FROM history")
        assertEquals(1, favorites.size)
        assertEquals(1, history.size)
        return listOf(wait { graph.settings.get(SettingName.ACCOUNT_IN_USE)!! }, rows("SELECT id, created_at FROM account"), favorites, history)
    }

    private fun rows(sql: String): List<Pair<Long, Long>> = wait {
        graph.database.useReaderConnection { connection ->
            connection.usePrepared(sql) { statement ->
                buildList { while (statement.step()) add(statement.getLong(0) to statement.getLong(1)) }
            }
        }
    }

    private fun facts() = wait { graph.accountStore.account(account).first()!! }
    private fun addresses() = facts().servers.map { it.url }
    private fun savedLogin() = wait { (graph.secretReader.login(account) as VaultResult.Ok).value }

    private fun refresh() = graph.syncQueue.start(account, SyncQueue.Reason.MANUAL)
    private fun line(part: CatalogPart) = graph.syncQueue.status.value.parts[part]

    private fun untilIdle() = until("the sync is idle") { !graph.syncQueue.status.value.running }

    private fun untilLoaded() = until("the catalog is loaded") {
        !graph.syncQueue.status.value.running &&
            listOf(CatalogPart.CHANNELS, CatalogPart.MOVIES, CatalogPart.SERIES).all { line(it) == PartState.Done }
    }

    // Time and the graph

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + LIMIT_NANOS
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            if (System.nanoTime() > end) fail("waited in vain for: $what. Load: ${graph.syncQueue.status.value}")
            Thread.sleep(2)
        }
    }

    private fun letRun(millis: Long) {
        val end = System.nanoTime() + millis * 1_000_000
        until("$millis ms") { System.nanoTime() >= end }
    }

    private fun <T> wait(read: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { read() }
        until("a read") { result.isCompleted }
        return result.getCompleted()
    }

    private fun replacePart(name: String, part: Any) =
        CoreGraph::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.set(graph, lazyOf(part))

    private companion object {
        const val LIMIT_NANOS = 30_000_000_000
    }
}
