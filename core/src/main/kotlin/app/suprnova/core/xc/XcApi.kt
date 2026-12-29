package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.connections.Permit
import java.io.File
import okhttp3.HttpUrl

interface XcApi {
    suspend fun categories(permit: Permit, account: AccountId, type: ListType): ListResult<List<CategoryEntry>>
    suspend fun categoriesAt(permit: Permit, address: String, with: LoginSource, type: ListType): ListResult<List<CategoryEntry>>

    /**
     * Reads one [category], or the whole list with null. A whole list downloads as fast as it comes, and [onBatch] gets
     * its entries meanwhile. [onFound] gets the number of entries that arrived, from any thread. Its last call says that the
     * download is complete, so the number is the total and the permit is no longer needed.
     */
    suspend fun readList(permit: Permit, account: AccountId, type: ListType, category: String?,
                         onFound: (found: Int, complete: Boolean) -> Unit = { _, _ -> },
                         onBatch: suspend (List<ProviderEntry>) -> Unit): ListResult<ListSummary>
    suspend fun guideFile(permit: Permit, account: AccountId, target: File): ListResult<Unit>
    suspend fun shortGuide(permit: Permit, account: AccountId, channel: Long, limit: Int): ListResult<List<GuideEntry>>
    suspend fun liveAddress(account: AccountId, channel: Long, server: ServerAddress, format: StreamFormat): StreamAddress?   // null: login unreadable

    /** The stream of the movie with the provider's number [movie]. [extension] null: `mp4`. The answer is null if the login is unreadable. */
    suspend fun movieAddress(account: AccountId, movie: Long, server: ServerAddress, extension: String?): StreamAddress?

    /** The details of the movie with the provider's number [movie]. A provider without details gives empty fields. */
    suspend fun movieDetails(permit: Permit, account: AccountId, movie: Long): ListResult<MovieDetails>
}

class StreamAddress(val url: HttpUrl, val isHls: Boolean) { override fun toString() = "stream" }

sealed interface ListResult<out T> {
    data class Complete<T>(val value: T) : ListResult<T>
    data class Failed(val problem: SyncProblem) : ListResult<Nothing>
}

data class ListSummary(val delivered: Int, val skipped: Int, val hadUnreadableId: Boolean, val ids: LongArray)
