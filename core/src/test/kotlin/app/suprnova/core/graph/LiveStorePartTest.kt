package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelData
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Do the reads for the player go on while the sync holds its thread? */
@RunWith(AndroidJUnit4::class)
class LiveStorePartTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Test fun aChannelToPlayIsReadWhileTheSyncRuns() {
        val data = ChannelData()
        val release = CountDownLatch(1)
        graph.store.dispatch(EmptyCoroutineContext) { release.await() }
        try {
            val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
            // Asked from another thread: a read that waits for the sync cannot be cancelled, so only the waiting for it is.
            val answer = CoroutineScope(Dispatchers.Default).async {
                liveStorePart(graph, data.database).channelToPlay(filter, TitleId(1), 0)
            }
            assertNull(runBlocking { withTimeout(10_000) { answer.await() } })
        } finally {
            release.countDown()
            data.database.close()
        }
    }
}
