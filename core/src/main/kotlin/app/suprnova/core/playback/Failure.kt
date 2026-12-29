@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import app.suprnova.core.common.HostRefusedException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import org.slf4j.LoggerFactory

/** Why a stream did not start, or why it ended. The rows of the failure table in behavior.md. */
internal enum class Failure(
    /** No further try of the channel makes sense. */
    val isFinal: Boolean = false,
) {
    /** An HTTP code below 500. */
    REFUSED,

    /** An HTTP code from 500 on. */
    SERVER_ERROR,

    /** The provider's server was not reached. */
    NO_CONNECTION,

    /** The provider's server answered and named another one, which was not reached. */
    NO_CONNECTION_AFTER_REDIRECT,

    /** Connected, but no data within READ_LIMIT, or data without a picture or sound within START_LIMIT. */
    SILENT,

    /** The stream ended, broke off or holds something else than a stream. */
    BROKEN_OFF,

    /** The stream of a movie came to a clean end, maybe too early. A channel has none, so there it is [BROKEN_OFF]. */
    ENDED,

    /** A host that the app must not contact. */
    HOST_REFUSED(isFinal = true),

    /** The stored login can't be read, so there is no address. */
    LOGIN_UNREADABLE(isFinal = true),

    /** The login check before the try found that nothing can play, such as an expired account. */
    LOGIN_CHECK_FAILED(isFinal = true),

    /** The login check before an attempt to reconnect got no answer from any server. */
    NO_SERVER,

    /** The player of a channel paused by itself: headphones were unplugged, or another app took the sound for good. */
    PAUSED(isFinal = true),

    /** The device can decode neither the picture nor the sound. */
    NOT_SUPPORTED,

    /** The device names the format as supported, but its decoder or its sound output failed. */
    DECODER_FAILED;

    /** The provider answered with an HTTP code in place of a stream. */
    val isRefusal: Boolean get() = this == REFUSED || this == SERVER_ERROR
}

private const val FIRST_SERVER_ERROR = 500
private val log = LoggerFactory.getLogger("playback")

/** @param connected whether any server was reached for this stream */
internal fun failureOf(error: PlaybackException, connected: Boolean): Failure {
    val causes = generateSequence<Throwable>(error) { it.cause }.toList()
    val http = causes.firstNotNullOfOrNull { (it as? InvalidResponseCodeException)?.responseCode }
    log.debug("The player failed with its code {}, HTTP code {}", error.errorCode, http, error)
    return when {
        causes.any { it is HostRefusedException } -> Failure.HOST_REFUSED
        http != null -> if (http < FIRST_SERVER_ERROR) Failure.REFUSED else Failure.SERVER_ERROR
        causes.any(::isNoConnection) -> if (connected) Failure.NO_CONNECTION_AFTER_REDIRECT else Failure.NO_CONNECTION
        // OkHttp throws the same exception for connecting and for reading.
        causes.any { it is SocketTimeoutException } -> if (connected) Failure.SILENT else Failure.NO_CONNECTION
        causes.any { it is StuckPlayerException } -> Failure.SILENT
        error.errorCode in decoderCodes -> Failure.DECODER_FAILED
        error.errorCode in formatCodes -> Failure.NOT_SUPPORTED
        else -> Failure.BROKEN_OFF
    }
}

private fun isNoConnection(cause: Throwable) = cause is ConnectException || cause is UnknownHostException ||
    cause is NoRouteToHostException || cause is SSLHandshakeException || cause is SSLPeerUnverifiedException

private val formatCodes = setOf(
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
)
private val decoderCodes = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
)
