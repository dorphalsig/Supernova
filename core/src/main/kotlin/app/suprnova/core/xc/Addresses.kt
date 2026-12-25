package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import okhttp3.HttpUrl

interface Addresses {
    suspend fun withMarks(account: AccountId, address: String): String?    // null: must not be used
    suspend fun toRequest(account: AccountId, stored: String): HttpUrl?
}
