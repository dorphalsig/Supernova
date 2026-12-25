package app.suprnova.core.profiles

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.VaultResult
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val log = LoggerFactory.getLogger("profiles")

/** So many wrong PINs have no wait. The waits of [Tunables.PIN_WAITS] follow. */
private const val WRONG_WITHOUT_WAIT = 4

private val fourDigits = Regex("[0-9]{4}")

/**
 * Checks the PIN and the login of the owner, counts wrong ones, and is the only one that creates a [Pass] or a [Filter].
 *
 * There is at most one valid pass for each purpose. A new one ends the one before.
 *
 * @param memory a function, because the vault behind it needs this gate itself. It is called at the first use.
 */
class RealGate(memory: () -> GateMemory) : Gate {
    private val memory by lazy(memory)

    /** Wrong PINs and logins so far. [waitStarted] is null if there is no wait, or if it is not known when it began. */
    private data class Count(val failures: Int, val waitStarted: Long?)

    /** [confirmedLogin] was typed and confirmed by a server, because the stored one can't be read. It ends with its pass. */
    private class ValidPass(val pass: Pass, val confirmedLogin: Pair<AccountId, Login>?)

    /** One try after the other, so that no two tries see the same count. */
    private val oneAtATime = Mutex()

    /** Decides over the stored count, because saving fails when the storage is full. */
    private var knownCount: Count? = null

    /** Guards [passes] and [timesHidden]. Nothing under it waits, so [hidden] and [isValid] answer at once. */
    private val lock = Any()
    private val passes = mutableMapOf<Purpose, ValidPass>()
    private var timesHidden = 0

    // With room for one event, tryEmit never fails and never waits for a slow collector.
    private val ended = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val passesEnded: SharedFlow<Unit> = ended.asSharedFlow()

    override suspend fun startSetup(): Pass? = oneAtATime.withLock {
        if (memory.setupFinished()) return null
        Pass(Purpose.SETUP).also { synchronized(lock) { passes[Purpose.SETUP] = ValidPass(it, confirmedLogin = null) } }
    }

    override suspend fun setFirstPin(pass: Pass, pin: String): Boolean = oneAtATime.withLock {
        isValid(pass, Purpose.SETUP) && fourDigits.matches(pin) && memory.savePin(pin, login = null)
    }

    override suspend fun finishSetup(pass: Pass): Boolean = oneAtATime.withLock {
        val finished = isValid(pass, Purpose.SETUP) && savedPin() != null && memory.saveSetupFinished()
        if (finished) close(pass)
        finished
    }

    /** If the app is hidden during the check, the pass of a correct PIN has already ended. */
    override suspend fun tryPin(pin: String, purpose: Purpose): PinResult {
        require(purpose != Purpose.SETUP) { "Only startSetup gives a pass for the setup" }
        val hiddenBefore = synchronized(lock) { timesHidden }
        return oneAtATime.withLock {
            remainingWait()?.let { return PinResult.WaitUntil(it) }
            val saved = savedPin() ?: return PinResult.Unreadable
            save(oneMore(count()))
            if (pin != saved) {
                log.info("Wrong PIN. Wrong tries so far: {}", count().failures)
                return PinResult.Wrong
            }
            save(Count(0, null))
            PinResult.Correct(newPass(purpose, hiddenBefore))
        }
    }

    override suspend fun waiting(): Long? = oneAtATime.withLock { remainingWait() }

    /** If the app is hidden during the check, the pass of a right login has already ended. */
    override suspend fun proveOwner(account: AccountId, login: Login): OwnerResult {
        val hiddenBefore = synchronized(lock) { timesHidden }
        return oneAtATime.withLock {
            remainingWait()?.let { return OwnerResult.WaitUntil(it) }
            val saved = memory.savedLogin(account)
            val before = count()
            save(oneMore(before))
            val answer = when (saved) {
                is VaultResult.Ok -> if (saved.value == login) LoginAnswer.RIGHT else LoginAnswer.WRONG
                VaultResult.Unreadable -> memory.checkAtServers(account, login)
                VaultResult.PassRefused -> LoginAnswer.NO_ANSWER
            }
            log.info("Login check for a forgotten PIN: {}", answer)
            when (answer) {
                LoginAnswer.RIGHT -> {
                    save(Count(0, null))
                    val confirmed = (account to login).takeIf { saved is VaultResult.Unreadable }
                    OwnerResult.Right(newPass(Purpose.NEW_PIN, hiddenBefore, confirmed))
                }
                LoginAnswer.WRONG -> OwnerResult.Wrong
                LoginAnswer.NO_ANSWER -> {
                    save(before)
                    OwnerResult.NoAnswer
                }
            }
        }
    }

    override suspend fun setNewPin(pass: Pass, pin: String): Boolean = oneAtATime.withLock {
        val valid = valid(pass, Purpose.NEW_PIN) ?: return false
        val saved = fourDigits.matches(pin) && memory.savePin(pin, valid.confirmedLogin)
        if (saved) close(pass)
        saved
    }

    override fun isValid(pass: Pass, purpose: Purpose): Boolean = valid(pass, purpose) != null

    override fun close(pass: Pass): Unit = synchronized(lock) {
        if (isValid(pass, pass.purpose)) passes.remove(pass.purpose)
    }

    override fun hidden() {
        synchronized(lock) {
            timesHidden++
            passes.keys.retainAll(setOf(Purpose.SETUP))
        }
        log.debug("The app is hidden: all passes except that of the setup have ended")
        ended.tryEmit(Unit)
    }

    /** The first version has only the profile of the owner, without adult channels and without an age limit. */
    override suspend fun filter(profile: ProfileId): Filter = Filter(profile, showsAdult = false, kidsOnly = false, ageLimit = null)

    private fun valid(pass: Pass, purpose: Purpose): ValidPass? = synchronized(lock) { passes[purpose]?.takeIf { it.pass === pass } }

    /** The pass is not valid if the app was hidden since [hiddenBefore]: otherwise it would outlive the hiding. */
    private fun newPass(purpose: Purpose, hiddenBefore: Int, confirmedLogin: Pair<AccountId, Login>? = null): Pass {
        val pass = Pass(purpose)
        synchronized(lock) { if (timesHidden == hiddenBefore) passes[purpose] = ValidPass(pass, confirmedLogin) }
        return pass
    }

    /** Null: it can't be read, or there is none. */
    private suspend fun savedPin(): String? = when (val pin = memory.readPin()) {
        is VaultResult.Ok -> pin.value
        VaultResult.Unreadable, VaultResult.PassRefused -> null
    }

    private suspend fun count(): Count = knownCount ?: Count(memory.failures(), memory.waitStarted()).also { knownCount = it }

    private suspend fun save(count: Count) {
        knownCount = count
        memory.saveFailures(count.failures, count.waitStarted)
    }

    private fun oneMore(count: Count): Count {
        val failures = count.failures + 1
        return Count(failures, if (failures > WRONG_WITHOUT_WAIT) memory.elapsedRealtime() else null)
    }

    /** The seconds until the next try, rounded up, or null. After a restart of the device the wait begins again here. */
    private suspend fun remainingWait(): Long? {
        val count = count()
        if (count.failures <= WRONG_WITHOUT_WAIT) return null
        val now = memory.elapsedRealtime()
        // A start in the future is from before a restart, on a device that does not count its restarts.
        val started = count.waitStarted?.takeIf { it <= now } ?: now.also { save(count.copy(waitStarted = it)) }
        val wait = Tunables.PIN_WAITS.getOrElse(count.failures - WRONG_WITHOUT_WAIT - 1) { Tunables.PIN_WAITS.last() }
        val left = wait - (now - started).milliseconds
        return if (left.isPositive()) (left + 1.seconds - 1.milliseconds).inWholeSeconds else null
    }
}
