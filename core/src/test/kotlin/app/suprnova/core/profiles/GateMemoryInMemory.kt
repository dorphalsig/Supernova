package app.suprnova.core.profiles

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.VaultResult
import kotlin.time.Duration

/** What stays when the app or the device restarts. A new [RealGate] with the same memory is a restart of the app. */
class GateMemoryInMemory : GateMemory {
    var pin: VaultResult<String?> = VaultResult.Ok("1234")
    var logins: VaultResult<Map<AccountId, Login>> = VaultResult.Ok(emptyMap())
    var savedWithPin: Pair<AccountId, Login>? = null
    var count = 0
    var started: Long? = null
    var finished = true
    var storageFull = false
    var vaultFails = false
    var now = 1_000_000L

    /** The answer of the servers. It can also do something while the check runs. */
    var servers: suspend () -> LoginAnswer = { error("The servers must not be asked") }

    /** Runs before the PIN or the login is read. */
    var whileReading: suspend () -> Unit = {}

    override suspend fun readPin(): VaultResult<String?> {
        whileReading()
        return pin
    }

    override suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean {
        if (vaultFails) return false
        this.pin = VaultResult.Ok(pin)
        savedWithPin = login
        return true
    }

    override suspend fun savedLogin(account: AccountId): VaultResult<Login?> {
        whileReading()
        return when (val all = logins) {
            is VaultResult.Ok -> VaultResult.Ok(all.value[account])
            VaultResult.Unreadable, VaultResult.PassRefused -> VaultResult.Unreadable
        }
    }

    override suspend fun checkAtServers(account: AccountId, login: Login): LoginAnswer = servers()
    override suspend fun failures(): Int = count
    override suspend fun waitStarted(): Long? = started
    override suspend fun setupFinished(): Boolean = finished
    override suspend fun profile(id: ProfileId): ProfileFacts = error("not used in the first version")
    override fun elapsedRealtime(): Long = now

    override suspend fun saveFailures(count: Int, waitStarted: Long?) {
        if (storageFull) return
        this.count = count
        started = waitStarted
    }

    override suspend fun saveSetupFinished(): Boolean {
        if (!storageFull) finished = true
        return !storageFull
    }

    fun pass(time: Duration) {
        now += time.inWholeMilliseconds
    }

    /** The time since the start begins again, and [RealGate] hears no start of a wait. */
    fun restartDevice() {
        now = 20_000
        started = null
    }
}
