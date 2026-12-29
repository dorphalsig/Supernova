package app.suprnova.core.graph

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.profiles.GateMemory
import app.suprnova.core.profiles.LoginAnswer
import app.suprnova.core.profiles.ProfileFacts
import app.suprnova.core.secrets.PinVault
import app.suprnova.core.secrets.SecretReader
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.UserStore
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.Servers
import kotlinx.coroutines.flow.first
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("graph")

/**
 * What the PIN guard keeps and asks, put together from the parts that `profiles` may not use itself.
 *
 * The stores and the parts for requests come as functions, so that the graph does not create them before they are needed.
 *
 * @param sinceBoot milliseconds since the device started, also while it slept
 * @param bootCount how often the device has started
 */
internal class RealGateMemory(
    private val pins: PinVault,
    private val secrets: SecretReader,
    private val settings: () -> Settings,
    private val users: () -> UserStore,
    private val connections: () -> Connections,
    private val servers: () -> Servers,
    private val sync: () -> SyncQueue,
    private val sinceBoot: () -> Long,
    private val bootCount: () -> Int,
) : GateMemory {
    override suspend fun readPin(): VaultResult<String?> = pins.readPin()

    /**
     * A login comes with the PIN only if the stored one couldn't be read. It can be read again now, so the lists that failed
     * without it load again. The PIN prompt can't tell: a reset may begin without a try of the PIN.
     */
    override suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean {
        val saved = pins.savePin(pin, login)
        if (saved && login != null) sync().start(login.first, SyncQueue.Reason.MANUAL)
        return saved
    }

    override suspend fun savedLogin(account: AccountId): VaultResult<Login?> = secrets.login(account)

    override suspend fun checkAtServers(account: AccountId, login: Login): LoginAnswer {
        val permit = connections().openForSync(account, onScreen = true) ?: return LoginAnswer.NO_ANSWER
        return when (permit.use { servers().checkTyped(it, account, login) }) {
            is LoginCheck.Right, is LoginCheck.Expired -> LoginAnswer.RIGHT
            LoginCheck.WrongLogin -> LoginAnswer.WRONG
            LoginCheck.TooManyRequests, LoginCheck.NoAnswer, is LoginCheck.OtherCode, LoginCheck.NotNow,
            LoginCheck.LoginUnreadable -> LoginAnswer.NO_ANSWER
        }
    }

    override suspend fun failures(): Int = settings().get(SettingName.PIN_FAILURES)?.toIntOrNull() ?: 0

    override suspend fun saveFailures(count: Int, waitStarted: Long?) {
        // The boot count comes last: if the app ends in between after a restart of the device, the wait begins again.
        val saved = save(SettingName.PIN_FAILURES, count.toString()) &&
            save(SettingName.PIN_WAIT_STARTED, waitStarted?.toString().orEmpty()) &&
            save(SettingName.PIN_WAIT_BOOT, bootCount().toString())
        // Gate also keeps the count in memory, so the wait still applies.
        if (!saved) log.warn("The count of wrong PINs was not saved: the storage is full")
    }

    override suspend fun waitStarted(): Long? {
        val sameStart = settings().get(SettingName.PIN_WAIT_BOOT) == bootCount().toString()
        return if (sameStart) settings().get(SettingName.PIN_WAIT_STARTED)?.toLongOrNull() else null
    }

    override suspend fun setupFinished(): Boolean = settings().isSetupFinished()

    override suspend fun saveSetupFinished(): Boolean = save(SettingName.SETUP_FINISHED, "1")

    override suspend fun profile(id: ProfileId): ProfileFacts = users().profile(id).first().let { ProfileFacts(it.type, it.ageLimit) }

    override fun elapsedRealtime(): Long = sinceBoot()

    private suspend fun save(name: SettingName, value: String): Boolean = settings().set(name, value) is Written.Ok
}

/** Also tells the vault whether its file must exist. */
internal suspend fun Settings.isSetupFinished(): Boolean = get(SettingName.SETUP_FINISHED) == "1"
