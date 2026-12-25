package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.GateMemory
import app.suprnova.core.profiles.LoginAnswer
import app.suprnova.core.profiles.OwnerResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.PinResult
import app.suprnova.core.profiles.ProfileFacts
import app.suprnova.core.profiles.Purpose
import kotlinx.coroutines.flow.SharedFlow

class FakeGate(val calls: Calls = Calls()) : Gate {
    override suspend fun startSetup(): Pass? = calls.answer("startSetup")
    override suspend fun setFirstPin(pass: Pass, pin: String): Boolean = calls.answer("setFirstPin", pass, pin)
    override suspend fun finishSetup(pass: Pass): Boolean = calls.answer("finishSetup", pass)
    override suspend fun tryPin(pin: String, purpose: Purpose): PinResult = calls.answer("tryPin", pin, purpose)
    override suspend fun waiting(): Long? = calls.answer("waiting")
    override suspend fun proveOwner(account: AccountId, login: Login): OwnerResult = calls.answer("proveOwner", account, login)
    override suspend fun setNewPin(pass: Pass, pin: String): Boolean = calls.answer("setNewPin", pass, pin)
    override fun isValid(pass: Pass, purpose: Purpose): Boolean = calls.answer("isValid", pass, purpose)
    override fun close(pass: Pass) = calls.done("close", pass)
    override fun hidden() = calls.done("hidden")
    override val passesEnded: SharedFlow<Unit> get() = calls.answer("passesEnded")
    override suspend fun filter(profile: ProfileId): Filter = calls.answer("filter", profile)
}

class FakeGateMemory(val calls: Calls = Calls()) : GateMemory {
    override suspend fun readPin(): VaultResult<String?> = calls.answer("readPin")
    override suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean = calls.answer("savePin", pin, login)
    override suspend fun savedLogin(account: AccountId): VaultResult<Login?> = calls.answer("savedLogin", account)
    override suspend fun checkAtServers(account: AccountId, login: Login): LoginAnswer = calls.answer("checkAtServers", account, login)
    override suspend fun failures(): Int = calls.answer("failures")
    override suspend fun saveFailures(count: Int, waitStarted: Long?) = calls.done("saveFailures", count, waitStarted)
    override suspend fun waitStarted(): Long? = calls.answer("waitStarted")
    override suspend fun setupFinished(): Boolean = calls.answer("setupFinished")
    override suspend fun saveSetupFinished(): Boolean = calls.answer("saveSetupFinished")
    override suspend fun profile(id: ProfileId): ProfileFacts = calls.answer("profile", id)
    override fun elapsedRealtime(): Long = calls.answer("elapsedRealtime")
}
