package app.suprnova.core.xc

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.VaultResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app read every field of the login check as the table of xc-requests.md says? */
@RunWith(AndroidJUnit4::class)
class LoginAnswerTest : ServersTestBase() {
    private val past = 1_000_000_000L
    private val future = 4_000_000_000L

    private fun check(): LoginCheck = runBlocking { servers.check(permit, account, Servers.From.FIRST) }

    /** The answer of an account whose `user_info` has these fields changed. [missing] is left out. */
    private fun answer(vararg fields: Pair<String, Any?>, missing: List<String> = emptyList()): LoginCheck {
        provider.reset()
        fields.forEach { (name, value) -> provider.login(name, value) }
        missing.forEach(provider::loginWithout)
        return check()
    }

    private fun facts(vararg fields: Pair<String, Any?>, missing: List<String> = emptyList()): AccountFacts =
        (answer(*fields, missing = missing) as LoginCheck.Right).facts

    @Test
    fun aGoodAccountIsRight() {
        provider.maxConnections = 3
        provider.otherDevices = 2
        provider.login("exp_date", "$future")
        assertEquals(LoginCheck.Right(ServerNumber(1), AccountFacts(future, 3, 2, true, true)), check())
    }

    @Test
    fun userInfoMustBeThere() {
        assertEquals(LoginCheck.NoAnswer, answer(missing = listOf("user_info")))
    }

    @Test
    fun authSaysWhetherTheLoginIsRight() {
        assertEquals(LoginCheck.WrongLogin, answer("auth" to 0))
        assertEquals(LoginCheck.WrongLogin, answer("auth" to "0"))
        assertEquals(true, answer("auth" to "1") is LoginCheck.Right)
    }

    @Test
    fun aWrongPasswordIsAWrongLogin() {
        secrets.calls.set("login", VaultResult.Ok(login.copy(password = "other")))
        assertEquals(LoginCheck.WrongLogin, check())
    }

    @Test
    fun withoutAuthTheStatusDecides() {
        assertEquals(true, answer("status" to "Active", missing = listOf("auth")) is LoginCheck.Right)
        assertEquals(LoginCheck.WrongLogin, answer("status" to "Banned", missing = listOf("auth")))
        assertEquals(true, answer("auth" to "yes", "status" to "Trial") is LoginCheck.Right)
    }

    @Test
    fun withoutAuthAndStatusThereIsNoAnswer() {
        assertEquals(LoginCheck.NoAnswer, answer(missing = listOf("auth", "status")))
        assertEquals(LoginCheck.NoAnswer, answer("status" to "Sleeping", missing = listOf("auth")))
    }

    @Test
    fun theStatusCountsWithoutRegardToCapitals() {
        listOf("Active", "active", "TRIAL", "Trial").forEach { assertEquals(it, true, answer("status" to it) is LoginCheck.Right) }
        listOf("Banned", "banned", "DISABLED").forEach { assertEquals(it, LoginCheck.WrongLogin, answer("status" to it)) }
        assertEquals(LoginCheck.Expired(future), answer("status" to "EXPIRED", "exp_date" to future))
    }

    @Test
    fun aMissingOrUnknownStatusCountsAsActiveWithAuth() {
        assertEquals(true, answer(missing = listOf("status")) is LoginCheck.Right)
        assertEquals(true, answer("status" to "Sleeping") is LoginCheck.Right)
    }

    @Test
    fun anEndDateInThePastMeansExpired() {
        assertEquals(LoginCheck.Expired(past), answer("exp_date" to "$past"))
        assertEquals(LoginCheck.Expired(past), answer("exp_date" to past))
        assertEquals(future, facts("exp_date" to future).expiresAt)
    }

    @Test
    fun withoutAReadableEndDateTheAccountDoesNotEnd() {
        assertEquals(null, facts("exp_date" to null).expiresAt)
        assertEquals(null, facts("exp_date" to "never").expiresAt)
        assertEquals(null, facts(missing = listOf("exp_date")).expiresAt)
    }

    @Test
    fun theConnectionNumbersAreReadWithTheirDefaults() {
        assertEquals(4, facts("max_connections" to 4).maxConnections)
        assertEquals(1, facts(missing = listOf("max_connections")).maxConnections)
        assertEquals(1, facts("max_connections" to "many").maxConnections)
        assertEquals(2, facts("active_cons" to 2).activeConnections)
        assertEquals(0, facts(missing = listOf("active_cons")).activeConnections)
        assertEquals(0, facts("active_cons" to null).activeConnections)
    }

    @Test
    fun theOutputFormatsSayWhatPlays() {
        fun formats(facts: AccountFacts) = facts.allowsTs to facts.allowsHls
        assertEquals(true to false, formats(facts("allowed_output_formats" to listOf("ts"))))
        assertEquals(false to true, formats(facts("allowed_output_formats" to listOf("m3u8", "rtmp"))))
        assertEquals(true to true, formats(facts(missing = listOf("allowed_output_formats"))))
        assertEquals(true to true, formats(facts("allowed_output_formats" to "ts")))
    }
}
