package app.suprnova.core.secrets

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("secrets")

/**
 * Keeps the logins and the PIN in one encrypted file (DEC-33).
 *
 * The file is read once. What it held, or that it could not be read, counts until the next start of the app or until a
 * login that may replace the file is saved. A fault never deletes anything.
 *
 * @param folder `noBackupFilesDir`, because no other device has the key
 * @param setupFinished whether a file must exist. Without one before that, the vault is just empty
 * @param isValid `Gate.isValid`
 * @param thread the only thread that uses the key
 */
internal class RealVault(
    folder: File,
    keys: VaultKeys,
    private val setupFinished: suspend () -> Boolean,
    private val isValid: (Pass, Purpose) -> Boolean,
    private val thread: CoroutineDispatcher,
) : Vault, SecretReader, PinVault {
    private val file = VaultFile(folder, keys)

    // One thread is not enough: while setupFinished waits for the database, another call could run on it.
    private val oneAtATime = Mutex()
    private var known: VaultResult<Secrets>? = null

    /** A setup pass begins a new file with only this login. Unreadable also says that the login could not be saved. */
    override suspend fun saveLogin(pass: Pass, account: AccountId, login: Login): VaultResult<Unit> = alone {
        when {
            isValid(pass, Purpose.SETUP) -> result(write(Secrets().with(account, login), withNewKey = true))
            isValid(pass, Purpose.SETTINGS) -> change { it.with(account, login) }
            else -> VaultResult.PassRefused
        }
    }

    override suspend fun username(pass: Pass, account: AccountId): VaultResult<String?> = alone {
        if (isValid(pass, Purpose.SETTINGS)) read { it.logins[account.value]?.username } else VaultResult.PassRefused
    }

    override suspend fun removeLogin(pass: Pass, account: AccountId): VaultResult<Unit> = alone {
        if (isValid(pass, Purpose.SETTINGS)) change { it.copy(logins = it.logins - account.value) } else VaultResult.PassRefused
    }

    override suspend fun login(account: AccountId): VaultResult<Login?> = alone {
        read { secrets -> secrets.logins[account.value]?.let { Login(it.username, it.password) } }
    }

    override suspend fun readPin(): VaultResult<String?> = alone { read { it.pin } }

    /** With a login, which a server confirmed, the PIN is also saved if the old file can't be read. False: not saved. */
    override suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean = alone {
        val old = secrets()
        when {
            old is VaultResult.Ok -> {
                val withPin = old.value.copy(pin = pin)
                write(if (login == null) withPin else withPin.with(login.first, login.second))
            }
            login != null -> write(Secrets(pin).with(login.first, login.second), withNewKey = true)
            else -> false
        }
    }

    private suspend fun <T> alone(work: suspend () -> T): T = withContext(thread) { oneAtATime.withLock { work() } }

    private suspend fun <T> read(value: (Secrets) -> T): VaultResult<T> = when (val now = secrets()) {
        is VaultResult.Ok -> VaultResult.Ok(value(now.value))
        VaultResult.Unreadable, VaultResult.PassRefused -> VaultResult.Unreadable
    }

    private suspend fun change(changed: (Secrets) -> Secrets): VaultResult<Unit> = when (val now = secrets()) {
        is VaultResult.Ok -> result(write(changed(now.value)))
        VaultResult.Unreadable, VaultResult.PassRefused -> VaultResult.Unreadable
    }

    private fun result(saved: Boolean): VaultResult<Unit> = if (saved) VaultResult.Ok(Unit) else VaultResult.Unreadable

    private suspend fun secrets(): VaultResult<Secrets> = known ?: load().also { known = it }

    private suspend fun load(): VaultResult<Secrets> {
        if (!file.exists()) {
            if (!setupFinished()) return VaultResult.Ok(Secrets())
            log.warn("The vault file is missing although the setup is finished")
            return VaultResult.Unreadable
        }
        // Some key stores fail once and then work.
        return readOnce() ?: readOnce() ?: VaultResult.Unreadable
    }

    // Key stores also fail with RuntimeExceptions of their own, so every exception counts.
    private fun readOnce(): VaultResult.Ok<Secrets>? = try {
        VaultResult.Ok(file.read()).also { log.debug("Vault file read") }
    } catch (error: Exception) {
        log.warn("The vault file could not be read", error)
        null
    }

    /** The first file always gets a new key. */
    private fun write(secrets: Secrets, withNewKey: Boolean = !file.exists()): Boolean = try {
        file.write(secrets, withNewKey)
        known = VaultResult.Ok(secrets)
        log.debug("Vault file written")
        true
    } catch (error: Exception) {
        log.warn("The vault file could not be written", error)
        // The old file may have lost its key, so it must be read again.
        if (withNewKey) known = null
        false
    }

    private fun Secrets.with(account: AccountId, login: Login) =
        copy(logins = logins + (account.value to SavedLogin(login.username, login.password)))
}
