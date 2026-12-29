package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.xc.ListResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private val OWN = AccountId(1)

/** Do the lists load together, and one after another if the provider can't do that? */
class ListDownloadsTest {
    private val downloads = ListDownloads()

    /** Each request in order, and how it ends. Null: it is complete. */
    private val requests = mutableListOf<Pair<ListType, CompletableDeferred<SyncProblem?>>>()

    private fun TestScope.load(type: ListType) = async {
        downloads.run(OWN, type) { downloaded ->
            val end = CompletableDeferred<SyncProblem?>().also { requests += type to it }
            end.await()?.let { ListResult.Failed(it) } ?: ListResult.Complete(type).also { downloaded() }
        }
    }.also { runCurrent() }

    private fun TestScope.end(request: Int, problem: SyncProblem? = null) {
        requests[request].second.complete(problem)
        runCurrent()
    }

    private fun asked() = requests.map { it.first }

    @Test
    fun aRefusedListStartsAgainWhenTheOthersAreDownloaded() = runTest {
        val channels = load(ListType.LIVE)
        val movies = load(ListType.MOVIE)
        val series = load(ListType.SERIES)
        assertEquals(listOf(ListType.LIVE, ListType.MOVIE, ListType.SERIES), asked())
        end(1, SyncProblem.REFUSED)
        end(2, SyncProblem.TOO_MANY_REQUESTS)
        assertEquals("nobody disturbs the channels", 3, requests.size)
        end(0)
        assertEquals("one of the two", listOf(ListType.MOVIE), asked().drop(3))
        end(3)
        assertEquals(listOf(ListType.MOVIE, ListType.SERIES), asked().drop(3))
        end(4)
        assertEquals(
            listOf(ListType.LIVE, ListType.MOVIE, ListType.SERIES).map { ListResult.Complete(it) },
            listOf(channels, movies, series).map { it.getCompleted() },
        )
    }

    @Test
    fun refusedChannelsGoBeforeTheOthers() = runTest {
        load(ListType.LIVE)
        load(ListType.MOVIE)
        load(ListType.SERIES)
        end(1, SyncProblem.REFUSED)
        end(0, SyncProblem.NO_ANSWER)
        end(2)
        assertEquals(ListType.LIVE, asked()[3])
        end(3)
        assertEquals(ListType.MOVIE, asked()[4])
        end(4)
    }

    @Test
    fun whatFailsAloneOrForAnotherReasonIsNotRepeated() = runTest {
        val alone = load(ListType.LIVE)
        end(0, SyncProblem.REFUSED)
        assertEquals(ListResult.Failed(SyncProblem.REFUSED), alone.getCompleted())

        load(ListType.MOVIE)
        val stopped = load(ListType.SERIES)
        end(2, SyncProblem.INTERRUPTED)
        end(1)
        assertEquals(ListResult.Failed(SyncProblem.INTERRUPTED), stopped.getCompleted())
        assertEquals(3, requests.size)
    }
}
