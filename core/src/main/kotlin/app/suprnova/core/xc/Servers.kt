package app.suprnova.core.xc

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.connections.Permit

interface Servers {
    suspend fun check(permit: Permit, account: AccountId, from: From): LoginCheck
    suspend fun checkNew(permit: Permit, address: String, with: LoginSource): LoginCheck   // a cleaned address. Saves nothing
    suspend fun checkTyped(permit: Permit, account: AccountId, login: Login): LoginCheck   // Forgot PIN. Saves nothing
    suspend fun ready(permit: Permit, account: AccountId, address: ServerAddress?): Ready
    fun noAnswer(account: AccountId, address: ServerAddress, connected: Boolean)
    suspend fun inUse(account: AccountId): ServerAddress
    fun changed(account: AccountId)                                        // addresses or login were saved: begin again at the first address
    enum class From { FIRST, IN_USE }
}

interface ServerMemory {                                                  // CoreGraph implements it with AccountStore
    suspend fun servers(account: AccountId): List<ServerAddress>           // in order
    suspend fun lastWorked(account: AccountId): ServerNumber?
    suspend fun worked(account: AccountId, server: ServerNumber)
}

sealed interface LoginCheck {
    data class Right(val server: ServerNumber?, val facts: AccountFacts) : LoginCheck      // server: null after checkNew
    data class Expired(val expiresAt: Long?) : LoginCheck
    data object WrongLogin : LoginCheck
    data object TooManyRequests : LoginCheck
    data object NoAnswer : LoginCheck                                      // not reached, or an answer that is no login answer
    data class OtherCode(val code: Int) : LoginCheck                       // it answered with an HTTP code that the app does not know
    data object NotNow : LoginCheck                                        // the permit was taken back
    data object LoginUnreadable : LoginCheck
}

sealed interface Ready {
    data class Go(val address: ServerAddress) : Ready
    data class Other(val address: ServerAddress) : Ready
    data class Stop(val cause: LoginCheck) : Ready                         // never Right
}

sealed interface LoginSource {
    data class Typed(val login: Login) : LoginSource
    data class Saved(val account: AccountId) : LoginSource                 // read by SecretReader inside xc, no screen sees it
}
