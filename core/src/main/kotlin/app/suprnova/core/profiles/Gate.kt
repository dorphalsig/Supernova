package app.suprnova.core.profiles

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.VaultResult
import kotlinx.coroutines.flow.SharedFlow

enum class Purpose { SETUP, SETTINGS, NEW_PIN }

class Pass internal constructor(val purpose: Purpose)                      // only Gate creates one

sealed interface PinResult {
    data class Correct(val pass: Pass) : PinResult
    data object Wrong : PinResult
    data class WaitUntil(val remainingSeconds: Long) : PinResult
    data object Unreadable : PinResult
}

sealed interface OwnerResult {
    data class Right(val pass: Pass) : OwnerResult                         // purpose NEW_PIN
    data object Wrong : OwnerResult
    data class WaitUntil(val remainingSeconds: Long) : OwnerResult
    data object NoAnswer : OwnerResult                                     // no server answered, or not now. Not counted
}

interface Gate {
    suspend fun startSetup(): Pass?                                       // null: a setup is already finished
    suspend fun setFirstPin(pass: Pass, pin: String): Boolean             // false: pass refused, not 4 digits, or not saved
    suspend fun finishSetup(pass: Pass): Boolean                          // false: pass refused, no PIN saved, or not saved
    suspend fun tryPin(pin: String, purpose: Purpose): PinResult
    suspend fun waiting(): Long?                                          // remaining seconds, null: no wait
    suspend fun proveOwner(account: AccountId, login: Login): OwnerResult // Forgot PIN
    suspend fun setNewPin(pass: Pass, pin: String): Boolean               // false: pass refused, not 4 digits, or not saved
    fun isValid(pass: Pass, purpose: Purpose): Boolean
    fun close(pass: Pass)
    fun hidden()                                                          // app no longer visible: ends all passes except SETUP
    val passesEnded: SharedFlow<Unit>                                     // sent by hidden(). The view models of Settings and PIN then ask for the PIN again
    suspend fun filter(profile: ProfileId): Filter
}

interface GateMemory {                                                    // CoreGraph implements it with storage and Vault
    suspend fun readPin(): VaultResult<String?>
    suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean   // login: only after a check at the server
    suspend fun savedLogin(account: AccountId): VaultResult<Login?>
    suspend fun checkAtServers(account: AccountId, login: Login): LoginAnswer
    suspend fun failures(): Int
    suspend fun saveFailures(count: Int, waitStarted: Long?)
    suspend fun waitStarted(): Long?                                      // null after a restart of the device: the wait begins again
    suspend fun setupFinished(): Boolean
    suspend fun saveSetupFinished(): Boolean                              // false: not saved
    suspend fun profile(id: ProfileId): ProfileFacts
    fun elapsedRealtime(): Long
}

enum class LoginAnswer { RIGHT, WRONG, NO_ANSWER }                      // an expired account is RIGHT

data class ProfileFacts(val type: ProfileType, val ageLimit: Int?)

class Filter internal constructor(val profile: ProfileId, val showsAdult: Boolean, val kidsOnly: Boolean, val ageLimit: Int?)
