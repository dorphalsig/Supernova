package app.suprnova.core.secrets

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Pass

interface Vault {
    suspend fun saveLogin(pass: Pass, account: AccountId, login: Login): VaultResult<Unit>
    suspend fun username(pass: Pass, account: AccountId): VaultResult<String?>
    suspend fun removeLogin(pass: Pass, account: AccountId): VaultResult<Unit>
}

interface SecretReader { suspend fun login(account: AccountId): VaultResult<Login?> }   // closed to screens, tv, tablet

interface PinVault {                                                      // only for RealGateMemory
    suspend fun readPin(): VaultResult<String?>
    suspend fun savePin(pin: String, login: Pair<AccountId, Login>?): Boolean
}
