package app.suprnova.core.playback

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Tunables
import app.suprnova.core.storage.PlayableListing
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Are the listings, the buffer and the kinds of failure chosen by the rules of the build spec? */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackRulesTest {
    private fun ordered(vararg qualities: Quality, chosen: Long? = null): List<Long> {
        val listings = qualities.mapIndexed { i, quality -> PlayableListing(ListingId(i + 1L), 0, quality, "") }
        return inOrder(listings, chosen?.let(::ListingId), setOf(Quality.NONE, Quality.SD, Quality.HD, Quality.FHD)).map { it.listing.value }
    }

    @Test fun theBestSupportedListingComesFirst() {
        assertEquals(listOf(3L, 4L, 2L, 1L), ordered(Quality.SD, Quality.NONE, Quality.FHD, Quality.HD))
    }

    @Test fun equalListingsKeepTheirOrder() {
        assertEquals(listOf(2L, 3L, 1L), ordered(Quality.HD, Quality.FHD, Quality.FHD))
    }

    @Test fun whatTheDeviceCannotDecodeComesLast() {
        assertEquals(listOf(3L, 2L, 1L), ordered(Quality.UHD_8K, Quality.UHD_4K, Quality.SD))
    }

    @Test fun theChosenListingComesFirstWhateverItIs() {
        assertEquals(listOf(1L, 3L, 2L), ordered(Quality.UHD_4K, Quality.SD, Quality.FHD, chosen = 1))
    }

    @Test fun theBufferLeavesTheOtherPartsTheirMemory() {
        assertEquals(Tunables.BUFFER_MAX.toInt(), bufferBytes(512))
        assertEquals(87 * 1024 * 1024, bufferBytes(192))
        assertEquals(DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE, bufferBytes(96))
    }

    private fun failure(cause: Throwable, connected: Boolean = false) =
        failureOf(PlaybackException("", IOException(cause), PlaybackException.ERROR_CODE_IO_UNSPECIFIED), connected)

    @Test fun aTimeoutBeforeAnyAnswerIsNoConnection() {
        assertEquals(Failure.NO_CONNECTION, failure(SocketTimeoutException()))
        assertEquals(Failure.SILENT, failure(SocketTimeoutException(), connected = true))
    }

    @Test fun aServerThatNamesADeadOneIsNotDeadItself() {
        assertEquals(Failure.NO_CONNECTION_AFTER_REDIRECT, failure(ConnectException(), connected = true))
        assertEquals(Failure.NO_CONNECTION, failure(SSLHandshakeException("")))
    }

    @Test fun theCountStartsAgainOnlyAfterASteadyTime() {
        val breaks = Breaks()
        assertEquals(0.seconds, breaks.next())
        breaks.played(14.seconds)
        assertEquals(1.seconds, breaks.next())
        assertEquals(2, breaks.attempt)
        breaks.played(15.seconds)
        assertEquals(0.seconds, breaks.next())
        assertEquals(1, breaks.attempt)
        repeat(5) { breaks.next() }
        assertNull(breaks.next())
    }
}
