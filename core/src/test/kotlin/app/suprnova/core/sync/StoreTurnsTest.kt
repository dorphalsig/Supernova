package app.suprnova.core.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Are the channels stored first when several lists wait? */
class StoreTurnsTest {
    @Test
    fun channelsGoBeforeWhatWaitedLonger() = runTest {
        val turns = StoreTurns()
        val done = mutableListOf<String>()
        val first = CompletableDeferred<Unit>()
        launch { turns.forOthers { first.await(); done += "movies 1" } }
        runCurrent()
        launch { turns.forOthers { done += "movies 2" } }
        runCurrent()
        val reserved = turns.reserveForChannels()
        launch { turns.forChannels { done += "channels" } }
        runCurrent()
        assertEquals(emptyList<String>(), done)
        first.complete(Unit)
        runCurrent()
        assertEquals("also between two batches of the channels", listOf("movies 1", "channels"), done)
        reserved.close()
        reserved.close()
        runCurrent()
        assertEquals(listOf("movies 1", "channels", "movies 2"), done)
    }
}
