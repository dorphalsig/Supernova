package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.xc.ListResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import org.slf4j.LoggerFactory

/** What a provider may answer that does not take several requests at a time. */
private val NOT_BESIDE_OTHERS = setOf(
    SyncProblem.REFUSED, SyncProblem.TOO_MANY_REQUESTS, SyncProblem.NO_ANSWER, SyncProblem.NOT_A_LIST, SyncProblem.BROKEN_OFF,
)

/**
 * Lets the whole lists of an account download at the same time, as long as the provider takes it. If a download fails that
 * ran beside another one, it starts again when no other one runs, and from then on the lists of this account follow one
 * another, the channels first. The other downloads are not touched. What fails alone is a real failure.
 *
 * [run] needs the single thread of the sync queue. Only the end of a download may come from another thread.
 */
internal class ListDownloads {
    private class Download(val account: AccountId, val type: ListType) {
        var beside = false
    }

    private class State(val running: List<Download>, val waiting: List<Download>, val alone: Set<AccountId>)

    private val state = MutableStateFlow(State(emptyList(), emptyList(), emptySet()))

    /** @param attempt one request. It calls the function that it gets as soon as the download is complete */
    suspend fun <T> run(account: AccountId, type: ListType, attempt: suspend (downloaded: () -> Unit) -> ListResult<T>): ListResult<T> {
        while (true) {
            val download = Download(account, type)
            enter(download)
            val result = try {
                attempt { leave(download) }
            } finally {
                leave(download)
            }
            if (result !is ListResult.Failed || result.problem !in NOT_BESIDE_OTHERS || !download.beside) return result
            log.info("List {} of account {} failed beside another one: {}. The lists follow one another now", type, account.value, result.problem)
            state.update { it.run { State(running, waiting, alone + account) } }
        }
    }

    private suspend fun enter(download: Download) {
        state.update { it.run { State(running, waiting + download, alone) } }
        try {
            state.first { it.mayStart(download) }
        } finally {
            state.update { it.run { State(running, waiting - download, alone) } }
        }
        val others = state.value.running.filter { it.account == download.account }
        others.forEach { it.beside = true }
        download.beside = others.isNotEmpty()
        state.update { it.run { State(running + download, waiting, alone) } }
    }

    private fun State.mayStart(download: Download): Boolean = download.account !in alone ||
        (running.none { it.account == download.account } && waiting.none { it.account == download.account && it.type < download.type })

    private fun leave(download: Download) {
        state.update { it.run { State(running - download, waiting, alone) } }
    }

    private companion object {
        val log = LoggerFactory.getLogger("sync")
    }
}
