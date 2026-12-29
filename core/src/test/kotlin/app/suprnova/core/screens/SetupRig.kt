package app.suprnova.core.screens

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.TypedAddress
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakePermit
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.parts.FakeVault
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.Settings
import app.suprnova.core.connections.Permit
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.LoginSource
import app.suprnova.core.xc.Servers
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Settings in memory. A name in [full] cannot be saved. */
class SettingsInMemory(private val calls: Calls) : Settings {
    val values = mutableMapOf<SettingName, String>()
    val full = mutableSetOf<SettingName>()

    override fun flag(name: SettingName): StateFlow<Boolean> = MutableStateFlow(values[name] == "1")

    override suspend fun get(name: SettingName): String? = values[name]

    override suspend fun set(name: SettingName, value: String): Written<Unit> {
        calls.done("set", name, value)
        if (name in full) return Written.StorageFull
        values[name] = value
        return Written.Ok(Unit)
    }
}

/** The fakes of the setup, with answers for a setup that succeeds at the first try. */
class SetupRig {
    val calls = Calls()
    val settings = SettingsInMemory(calls)
    val pass = Pass(Purpose.SETUP)
    val facts = AccountFacts(expiresAt = null, maxConnections = 3, activeConnections = 0, allowsTs = true, allowsHls = false)

    /** The answer of each address. An address without one is right. */
    val answers = mutableMapOf<String, LoginCheck>()

    /** While set, the login check waits for it. */
    var answerGate: CompletableDeferred<Unit>? = null

    private val servers = object : Servers by FakeServers(calls) {
        override suspend fun checkNew(permit: Permit, address: String, with: LoginSource): LoginCheck {
            calls.done("checkNew", address, (with as LoginSource.Typed).login)
            answerGate?.await()
            return answers[address] ?: LoginCheck.Right(null, facts)
        }
    }

    /** Refuses a text with a space. Puts `http://` in front of an address without a scheme. */
    private val typed = object : TypedAddress {
        override fun clean(text: String): String? = when {
            ' ' in text -> null
            "://" in text -> text
            else -> "http://$text"
        }
    }

    init {
        calls.set("totalMemory", 4_000_000_000L)
        calls.set("hasNetwork", true)
        calls.set("startSetup", pass)
        calls.set("setFirstPin", true)
        calls.set("finishSetup", true)
        calls.set("openForSync", FakePermit(calls))
        calls.set("create", Written.Ok(AccountId(5)))
        calls.set("delete", Written.Ok(Unit))
        calls.set("saveLogin", VaultResult.Ok(Unit))
        calls.set("createOwner", Written.Ok(ProfileId(2)))
    }

    fun model(servers: Servers = this.servers) = RealSetupViewModel(
        FakeGate(calls), settings, FakeAccountStore(calls), FakeUserStore(calls), FakeVault(calls), FakeConnections(calls),
        servers, typed, FakeSyncQueue(calls), FakeDeviceFacts(calls),
    ) { ZoneOffset.UTC }

    fun made(name: String) = calls.made.filter { it.first == name }.map { it.second }
}
