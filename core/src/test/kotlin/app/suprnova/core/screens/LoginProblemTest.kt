package app.suprnova.core.screens

import app.suprnova.core.common.SyncProblem
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogPart.CHANNELS
import app.suprnova.core.sync.CatalogPart.MOVIES
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Which problems get "Check login and address", and when? */
class LoginProblemTest {
    private val login = listOf(SyncProblem.NO_ANSWER, SyncProblem.WRONG_LOGIN, SyncProblem.EXPIRED, SyncProblem.LOGIN_UNREADABLE)

    private fun status(channels: PartState, movies: PartState) =
        CatalogStatus(mapOf(CHANNELS to channels, MOVIES to movies), running = true, catalogSuccess = null, guideSuccess = null, guideMissed = false)

    private fun failed(problem: SyncProblem) = PartState.Failed(problem)

    @Test fun onlyProblemsOfTheLoginOrTheAddressCountForChannelsAndMovies() {
        for (problem in SyncProblem.entries) {
            val expected = problem.takeIf { it in login }
            assertEquals(expected, loginProblem(status(failed(problem), PartState.Waiting), CHANNELS))
            assertEquals(expected, loginProblem(status(PartState.Done, failed(problem)), MOVIES))
            // A refused login check ends the round before the movies.
            assertEquals(expected, loginProblem(status(failed(problem), PartState.Waiting), MOVIES))
            assertEquals(expected != null, hasLoginProblem(mapOf(CHANNELS to PartState.Done, MOVIES to failed(problem))))
        }
    }

    @Test fun theMoviesDoNotCountForLiveTv() =
        assertEquals(null, loginProblem(status(PartState.Done, failed(SyncProblem.WRONG_LOGIN)), CHANNELS))

    @Test fun whileThePartOrTheChannelsLoadThereIsNoProblem() {
        val refused = failed(SyncProblem.WRONG_LOGIN)
        for (busy in listOf(PartState.Loading(0), PartState.WaitingForPlayback)) {
            assertEquals(null, loginProblem(status(busy, refused), MOVIES))
            assertEquals(null, loginProblem(status(refused, busy), MOVIES))
            assertEquals(null, loginProblem(status(busy, PartState.Waiting), CHANNELS))
        }
        assertFalse(hasLoginProblem(CatalogPart.entries.associateWith { PartState.Loading(0) }))
    }
}
