package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.secrets.PinVault
import app.suprnova.core.secrets.SecretReader
import app.suprnova.core.secrets.Vault

class FakeVault(val calls: Calls = Calls()) : Vault {
    override suspend fun saveLogin(pass: Pass, account: AccountId, login: Login): VaultResult<Unit> = calls.answer("saveLogin", pass, account, login)
    override suspend fun username(pass: Pass, account: AccountId): VaultResult<String?> = calls.answer("username", pass, account)
    override suspend fun removeLogin(pass: Pass, account: AccountId): VaultResult<Unit> = calls.answer("removeLogin", pass, account)
}

class FakeSecretReader(val calls: Calls = Calls()) : SecretReader {
    override suspend fun login(account: AccountId): VaultResult<Login?> = calls.answer("login", account)
}

class FakePinVault(val calls: Calls = Calls()) : PinVault {
    override suspend fun readPin(): VaultResult<String?> = calls.answer("readPin")
    override suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean = calls.answer("savePin", pin, login)
}
