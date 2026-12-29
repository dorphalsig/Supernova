package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Login
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.connections.Permit
import app.suprnova.core.xc.Addresses
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.ListSummary
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.LoginSource
import app.suprnova.core.xc.Marks
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.ServerMemory
import app.suprnova.core.xc.StreamAddress
import app.suprnova.core.xc.XcApi
import java.io.File
import okhttp3.HttpUrl

class FakeAddresses(val calls: Calls = Calls()) : Addresses {
    override suspend fun marks(account: AccountId): Marks = calls.answer("marks", account)
    override suspend fun toRequest(account: AccountId, stored: String): HttpUrl? = calls.answer("toRequest", account, stored)
}

class FakeServers(val calls: Calls = Calls()) : Servers {
    override suspend fun check(permit: Permit, account: AccountId, from: Servers.From): LoginCheck = calls.answer("check", permit, account, from)
    override suspend fun checkNew(permit: Permit, address: String, with: LoginSource): LoginCheck =
        calls.answer("checkNew", permit, address, with)
    override suspend fun checkTyped(permit: Permit, account: AccountId, login: Login): LoginCheck =
        calls.answer("checkTyped", permit, account, login)
    override suspend fun ready(permit: Permit, account: AccountId, address: ServerAddress?): Ready = calls.answer("ready", permit, account, address)
    override fun noAnswer(account: AccountId, address: ServerAddress, connected: Boolean) = calls.done("noAnswer", account, address, connected)
    override suspend fun inUse(account: AccountId): ServerAddress = calls.answer("inUse", account)
    override fun changed(account: AccountId) = calls.done("changed", account)
}

class FakeServerMemory(val calls: Calls = Calls()) : ServerMemory {
    override suspend fun servers(account: AccountId): List<ServerAddress> = calls.answer("servers", account)
    override suspend fun lastWorked(account: AccountId): ServerNumber? = calls.answer("lastWorked", account)
    override suspend fun worked(account: AccountId, server: ServerNumber) = calls.done("worked", account, server)
}

class FakeXcApi(val calls: Calls = Calls()) : XcApi {
    override suspend fun categories(permit: Permit, account: AccountId, type: ListType): ListResult<List<CategoryEntry>> =
        calls.answer("categories", permit, account, type)
    override suspend fun categoriesAt(permit: Permit, address: String, with: LoginSource, type: ListType): ListResult<List<CategoryEntry>> =
        calls.answer("categoriesAt", permit, address, with, type)
    override suspend fun readList(
        permit: Permit, account: AccountId, type: ListType, category: String?, onFound: (Int, Boolean) -> Unit,
        onBatch: suspend (List<ProviderEntry>) -> Unit,
    ): ListResult<ListSummary> = calls.answer("readList", permit, account, type, category, onBatch)
    override suspend fun guideFile(permit: Permit, account: AccountId, target: File): ListResult<Unit> = calls.answer("guideFile", permit, account, target)
    override suspend fun shortGuide(permit: Permit, account: AccountId, channel: Long, limit: Int): ListResult<List<GuideEntry>> =
        calls.answer("shortGuide", permit, account, channel, limit)
    override suspend fun liveAddress(account: AccountId, channel: Long, server: ServerAddress, format: StreamFormat): StreamAddress? =
        calls.answer("liveAddress", account, channel, server, format)
    override suspend fun movieAddress(account: AccountId, movie: Long, server: ServerAddress, extension: String?): StreamAddress? =
        calls.answer("movieAddress", account, movie, server, extension)
    override suspend fun movieDetails(permit: Permit, account: AccountId, movie: Long): ListResult<MovieDetails> =
        calls.answer("movieDetails", permit, account, movie)
}
