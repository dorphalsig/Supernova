package app.suprnova.core.playback

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.connections.Permit
import app.suprnova.core.connections.PermitGoneException
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.fakeprovider.FakeProvider
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** [Servers] by the rules of the build spec. Its login check really asks the fake provider. */
internal class TestServers(
    private val addresses: List<ServerAddress>, private val client: OkHttpClient, val calls: Calls = Calls(),
) : Servers by FakeServers(calls) {
    /** Results that no provider can send, such as LoginUnreadable. */
    var forced: LoginCheck? = null
    private var used = 0
    private var inDoubt = false

    override suspend fun check(permit: Permit, account: AccountId, from: Servers.From): LoginCheck {
        calls.done("check", account, from)
        forced?.let { return it }
        for (i in addresses.indices) {
            val at = (used + i) % addresses.size
            val answer = ask(permit, addresses[at])
            if (answer != LoginCheck.NoAnswer) {
                used = at
                inDoubt = false
                return answer
            }
        }
        return LoginCheck.NoAnswer
    }

    override suspend fun ready(permit: Permit, account: AccountId, address: ServerAddress?): Ready {
        if (inDoubt) {
            val answer = check(permit, account, Servers.From.IN_USE)
            if (answer !is LoginCheck.Right) return Ready.Stop(answer)
        }
        val now = addresses[used]
        return if (address == null || address.number == now.number) Ready.Go(now) else Ready.Other(now)
    }

    override fun noAnswer(account: AccountId, address: ServerAddress, connected: Boolean) {
        calls.done("noAnswer", account, address.number, connected)
        if (address.number != addresses[used].number) return
        if (!connected) used = (used + 1) % addresses.size
        inDoubt = true
    }

    private suspend fun ask(permit: Permit, address: ServerAddress): LoginCheck = withContext(Dispatchers.IO) {
        val url = "${address.url}/player_api.php?username=${FakeProvider.USER}&password=${FakeProvider.PASSWORD}"
        try {
            permit.requests(client).newCall(Request.Builder().url(url).build()).execute().use { answer ->
                if (answer.code == 429) LoginCheck.TooManyRequests else read(address, answer.body.string())
            }
        } catch (_: PermitGoneException) {
            LoginCheck.NotNow
        } catch (_: IOException) {
            LoginCheck.NoAnswer
        }
    }

    private fun read(address: ServerAddress, body: String): LoginCheck {
        val info = Json.parseToJsonElement(body).jsonObject.getValue("user_info").jsonObject
        fun text(name: String) = info[name]?.jsonPrimitive?.content
        return when {
            text("auth") == "0" -> LoginCheck.WrongLogin
            text("status") == "Expired" -> LoginCheck.Expired(text("exp_date")?.toLong())
            else -> LoginCheck.Right(address.number, AccountFacts(null, text("max_connections")!!.toInt(), text("active_cons")!!.toInt(), true, true))
        }
    }
}
