package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import okhttp3.HttpUrl

/** Turns an address of the provider into the form that is stored. */
fun interface Marks {
    fun of(address: String): String?                                       // null: must not be used
}

interface Addresses {
    suspend fun marks(account: AccountId): Marks                           // reads the login and the servers once. For one request, not to keep
    suspend fun toRequest(account: AccountId, stored: String): HttpUrl?
}
