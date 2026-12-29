package app.suprnova.core.xc

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.connections.PermitGoneException
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.FakeProvider
import app.suprnova.fakeprovider.Fault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Which answer does each kind of server behavior give, and which of several addresses is used? */
@RunWith(AndroidJUnit4::class)
class RealServersTest : ServersTestBase() {
    @get:Rule val temp = TemporaryFolder()

    private fun check(from: Servers.From = Servers.From.FIRST) = runBlocking { servers.check(permit, account, from) }

    private fun answer(fault: Fault): LoginCheck {
        provider.reset()
        provider.fail(fault, Endpoint.LOGIN)
        return check()
    }

    private fun ready(number: Int?, url: String = "") =
        runBlocking { servers.ready(permit, account, number?.let { address(it, url) }) }

    private fun inUse() = runBlocking { servers.inUse(account).number.value }

    private fun loginRequests(on: FakeProvider) = on.requests.count { it == "player_api.php" }

    // The table "What the answer of a request means".

    @Test
    fun noNameRefusedConnectionAndTlsErrorAreNoAnswer() {
        listOf(provider.unknownNameAddress, provider.refusedAddress, provider.untrustedAddress).forEach {
            saved(it)
            servers.changed(account)
            assertEquals(it, LoginCheck.NoAnswer, check())
        }
    }

    @Test
    fun aServerThatStaysSilentOrStopsIsNoAnswer() {
        listOf(Fault.Silence, Fault.Stall, Fault.BreakOff, Fault.Truncated).forEach {
            assertEquals(it.toString(), LoginCheck.NoAnswer, answer(it))
        }
    }

    @Test
    fun theCodesGiveTheirAnswers() {
        listOf(
            401 to LoginCheck.WrongLogin, 403 to LoginCheck.WrongLogin, 429 to LoginCheck.TooManyRequests,
            500 to LoginCheck.OtherCode(500), 511 to LoginCheck.OtherCode(511), 404 to LoginCheck.OtherCode(404),
        ).forEach { (code, expected) -> assertEquals("$code", expected, answer(Fault.Status(code))) }
    }

    @Test
    fun aWebPageOrOtherJsonIsNoAnswer() {
        listOf(Fault.Html, Fault.OtherJson, Fault.EmptyObject).forEach {
            assertEquals(it.toString(), LoginCheck.NoAnswer, answer(it))
        }
    }

    @Test
    fun aRedirectIsFollowedUnlessTheHostIsRefused() {
        assertTrue(answer(Fault.Redirect()) is LoginCheck.Right)
        refusedHost = "localhost"
        assertEquals(LoginCheck.NoAnswer, answer(Fault.Redirect()))
    }

    @Test
    fun aPermitThatIsTakenBackIsNotNowAndAsksNoOtherAddress() {
        saved(provider.address, secondProvider.address)
        permit.calls.set("isOpen", false)
        permit.calls.set("requests", Call.Factory { request ->
            client.newBuilder().addInterceptor { throw PermitGoneException() }.build().newCall(request)
        })
        assertEquals(LoginCheck.NotNow, check())
        assertEquals(Ready.Stop(LoginCheck.NotNow), runBlocking {
            servers.noAnswer(account, servers.inUse(account), connected = true)
            servers.ready(permit, account, servers.inUse(account))
        })
        assertEquals(0, loginRequests(secondProvider))
        assertEquals(emptyList<Int>(), remembered())
    }

    @Test
    fun aLoginThatCantBeReadIsNotSent() {
        listOf(VaultResult.Unreadable, VaultResult.Ok(null)).forEach {
            secrets.calls.set("login", it)
            assertEquals(LoginCheck.LoginUnreadable, check())
            assertEquals(LoginCheck.LoginUnreadable, runBlocking {
                servers.checkNew(permit, provider.address, LoginSource.Saved(account))
            })
        }
        assertEquals(emptyList<String>(), provider.requests)
    }

    // Several addresses.

    @Test
    fun theSecondAddressIsUsedWhenTheFirstIsDead() {
        saved(provider.refusedAddress, provider.address)
        val result = check() as LoginCheck.Right
        assertEquals(2, result.server?.value)
        assertEquals(2, inUse())
        assertEquals(listOf(2), remembered())
    }

    @Test
    fun noOtherAddressIsAskedWhenTheFirstRefusesTheLogin() {
        saved(provider.address, secondProvider.address)
        listOf(
            Fault.Status(403) to LoginCheck.WrongLogin,
            Fault.Status(429) to LoginCheck.TooManyRequests,
        ).forEach { (fault, expected) -> assertEquals(expected, answer(fault)) }
        provider.reset()
        provider.login("status", "Expired")
        assertTrue(check() is LoginCheck.Expired)
        assertEquals(0, loginRequests(secondProvider))
        assertEquals(1, inUse())
        assertEquals(emptyList<Int>(), remembered())
    }

    @Test
    fun aServerWithAnotherCodeCountsMoreThanOneThatIsNotReached() {
        saved(provider.refusedAddress, provider.address, provider.unknownNameAddress)
        assertEquals(LoginCheck.OtherCode(511), answer(Fault.Status(511)))
        saved(provider.address, secondProvider.address)
        servers.changed(account)
        assertEquals(2, (check() as LoginCheck.Right).server?.value)
    }

    @Test
    fun aCheckFromTheAddressInUseStartsThere() {
        saved(provider.address, secondProvider.address, worked = 2)
        assertEquals(2, inUse())
        assertEquals(2, (check(Servers.From.IN_USE) as LoginCheck.Right).server?.value)
        assertEquals(0, loginRequests(provider))
        assertEquals(1, (check(Servers.From.FIRST) as LoginCheck.Right).server?.value)
    }

    @Test
    fun whenNoAddressAnswersTheRememberedOneStays() {
        saved(provider.refusedAddress, provider.unknownNameAddress, worked = 2)
        assertEquals(LoginCheck.NoAnswer, check())
        assertEquals(2, inUse())
        assertEquals(emptyList<Int>(), remembered())
    }

    @Test
    fun aNewSetOfAddressesBeginsAtTheFirst() {
        saved(provider.address, secondProvider.address, worked = 2)
        assertEquals(2, inUse())
        servers.changed(account)
        assertEquals(1, inUse())
    }

    /** Cancels a check from the first address as soon as that server has the request. */
    private fun cancelWhileFirstIsAsked() = runBlocking {
        val job = launch(Dispatchers.Default) { servers.check(permit, account, Servers.From.FIRST) }
        withTimeout(5_000) { while (loginRequests(provider) == 0) delay(10) }
        job.cancelAndJoin()
    }

    @Test
    fun aCancelledCheckAsksNoFurtherAddress() {
        saved(provider.address, secondProvider.address)
        provider.fail(Fault.Silence, Endpoint.LOGIN)
        cancelWhileFirstIsAsked()
        assertEquals(0, loginRequests(secondProvider))
        assertEquals(emptyList<Int>(), remembered())
    }

    @Test
    fun aCancelledCheckRemembersNothingOfALateAnswer() {
        provider.fail(Fault.Slow(300), Endpoint.LOGIN)
        cancelWhileFirstIsAsked()
        assertEquals(emptyList<Int>(), remembered())
    }

    // Ready and noAnswer.

    @Test
    fun readyGivesTheAddressInUseWithoutACheck() {
        assertEquals(Ready.Go::class, ready(null)::class)
        assertEquals(Ready.Go::class, ready(1, provider.address)::class)
        assertEquals(0, loginRequests(provider))
    }

    @Test
    fun readyNamesTheAddressInUseForAnOutdatedOne() {
        saved(provider.address, secondProvider.address, worked = 2)
        val other = ready(1, provider.address) as Ready.Other
        assertEquals(2, other.address.number.value)
    }

    @Test
    fun aDeadAddressMovesToTheNextOneAndReadyChecksIt() {
        saved(provider.address, secondProvider.address)
        assertEquals(1, inUse())
        servers.noAnswer(account, address(1, provider.address), connected = false)
        assertEquals(2, inUse())
        val other = ready(1, provider.address) as Ready.Other
        assertEquals(2, other.address.number.value)
        assertEquals(1, loginRequests(secondProvider))
        assertEquals(listOf(2), remembered())
    }

    @Test
    fun anUnclearAddressIsCheckedAndStays() {
        saved(provider.address, secondProvider.address)
        assertEquals(1, inUse())
        servers.noAnswer(account, address(1, provider.address), connected = true)
        assertEquals(1, inUse())
        assertTrue(ready(1, provider.address) is Ready.Go)
        assertEquals(1, loginRequests(provider))
        // The doubt is over.
        ready(1, provider.address)
        assertEquals(1, loginRequests(provider))
    }

    @Test
    fun aDoubtfulAddressThatRefusesStopsTheSearch() {
        saved(provider.address, secondProvider.address)
        assertEquals(1, inUse())
        servers.noAnswer(account, address(1, provider.address), connected = true)
        provider.fail(Fault.Status(403), Endpoint.LOGIN)
        assertEquals(Ready.Stop(LoginCheck.WrongLogin), ready(1, provider.address))
        assertEquals(0, loginRequests(secondProvider))
    }

    @Test
    fun aLateFailureOfAnotherAddressIsIgnored() {
        saved(provider.address, secondProvider.address, worked = 2)
        assertEquals(2, inUse())
        servers.noAnswer(account, address(1, provider.address), connected = false)
        assertEquals(2, inUse())
        assertTrue(ready(2, secondProvider.address) is Ready.Go)
        assertEquals(0, loginRequests(secondProvider))
    }

    // Addresses that are typed, and the check for "Forgot PIN".

    @Test
    fun checkNewAsksOnlyTheTypedAddressAndSavesNothing() {
        saved(secondProvider.address)
        val result = runBlocking { servers.checkNew(permit, provider.address, LoginSource.Typed(login)) }
        assertEquals(null, (result as LoginCheck.Right).server)
        assertEquals(listOf("open ${provider.address}", "close ${provider.address}"), typed)
        assertEquals(0, loginRequests(secondProvider))
        assertEquals(emptyList<String>(), memory.calls.names())
    }

    @Test
    fun checkNewSendsASavedLogin() {
        val result = runBlocking { servers.checkNew(permit, provider.address, LoginSource.Saved(AccountId(7))) }
        assertTrue(result is LoginCheck.Right)
        assertEquals(listOf("login" to listOf<Any?>(AccountId(7))), secrets.calls.made)
    }

    @Test
    fun aLoginWithSignsOfAnAddressReachesTheServerAsItIs() {
        val odd = Login("a&b=c #d", "p+q%20?")
        secrets.calls.set("login", VaultResult.Ok(odd))
        var sent: Pair<String?, String?>? = null
        permit.calls.set("requests", Call.Factory { request ->
            sent = request.url.queryParameter("username") to request.url.queryParameter("password")
            client.newCall(request)
        })
        check()
        assertEquals(odd.username to odd.password, sent)
    }

    @Test
    fun checkTypedAsksOnlySavedAddressesBeginningWithTheOneInUse() {
        saved(provider.address, secondProvider.address, worked = 2)
        val result = runBlocking { servers.checkTyped(permit, account, login) }
        assertEquals(2, (result as LoginCheck.Right).server?.value)
        assertEquals(0, loginRequests(provider))
        assertEquals(emptyList<String>(), typed)
        assertEquals(emptyList<Int>(), remembered())
        assertEquals(emptyList<Any>(), secrets.calls.made)
    }

    @Test
    fun checkTypedAsksTheNextSavedAddressAndTheFirstAnswerDecides() {
        saved(provider.refusedAddress, provider.address, secondProvider.address)
        val wrong = runBlocking { servers.checkTyped(permit, account, login.copy(password = "other")) }
        assertEquals(LoginCheck.WrongLogin, wrong)
        assertEquals(0, loginRequests(secondProvider))
        assertEquals(1, inUse())
    }

    /** What the log file holds after [work]. */
    private fun logOf(debug: Boolean, work: () -> Unit): String {
        LogOutput.detach()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = temp.newFolder()
        LogOutput.attach(RealLogFile(file, temp.newFolder(), context.filesDir, true, 100_000), debugOn = debug)
        try {
            work()
        } finally {
            LogOutput.detach()
        }
        return file.listFiles().orEmpty().joinToString("") { it.readText() }
    }

    @Test
    fun theLogNamesTheKindOfFailureWithoutDebug() {
        fun failed(address: String, fault: Fault? = null) = logOf(debug = false) {
            provider.reset()
            fault?.let { provider.fail(it, Endpoint.LOGIN) }
            runBlocking { servers.checkNew(permit, address, LoginSource.Typed(login)) }
        }
        listOf(
            failed(provider.unknownNameAddress) to "HOST_NAME_NOT_FOUND",
            failed(provider.refusedAddress) to "NO_CONNECTION",
            failed(provider.untrustedAddress) to "TLS",
            failed(provider.address, Fault.Silence) to "TIMEOUT",
            failed(provider.address, Fault.Status(511)) to "code 511",
            failed(provider.address, Fault.Html) to "something else than a login answer",
        ).forEach { (written, kind) ->
            assertTrue("$kind in: $written", kind in written)
            listOf("127.0.0.1", "localhost", login.username, login.password).forEach { assertFalse("$it in: $written", it in written) }
        }
    }

    @Test
    fun neitherTheLoginNorAnAddressReachesTheLog() {
        val written = logOf(debug = true) {
            val secret = Login("zebrafjord", "quokkamoss")
            secrets.calls.set("login", VaultResult.Ok(secret))
            saved(provider.refusedAddress, provider.address)
            check()
            provider.fail(Fault.Html, Endpoint.LOGIN)
            check()
            servers.noAnswer(account, address(1, provider.refusedAddress), connected = false)
            runBlocking { servers.checkNew(permit, provider.address, LoginSource.Typed(secret)) }
        }
        assertTrue(written, "Login check at server 2" in written)
        listOf("zebrafjord", "quokkamoss", "127.0.0.1", "player_api").forEach { assertFalse(it, it in written) }
    }
}
