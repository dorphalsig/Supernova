package app.suprnova.core.playback

import app.suprnova.core.common.MovieId
import app.suprnova.core.common.Tunables
import app.suprnova.core.connections.Permit
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.core.xc.Ready
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/** How often the place changes on the screen while the movie plays. */
private val PROGRESS_STEP = 500.milliseconds

/** A jump stays this far before the end, so that the user still sees where he is. */
private const val BEFORE_END_MS = 5_000L
private val NOTHING = Progress(0, 0, canSeek = false, soundNotSupported = false)

/**
 * Plays a movie on the one player of the app. It holds the permit, the states and the place. Creating it reads nothing
 * and creates no player.
 *
 * The place of the movie is always [progress]: while a stream plays it comes from the player, after a jump, during a long
 * pause and while the stream is opened again it is what the next request starts with.
 *
 * @param stopTuner [Tuner.stop]
 * @param scope runs on main and lives as long as the process
 */
internal class RealTitlePlayer(
    private val holder: PlayerHolder,
    private val parts: PlaybackParts,
    private val stopTuner: () -> Unit,
    private val movies: MovieStore,
    private val details: DetailsStore,
    private val tracks: Tracks,
    private val scope: CoroutineScope,
) : TitlePlayer {
    /** What the user asked for. */
    private data class Wish(val filter: Filter, val movie: MovieId)

    override val state = MutableStateFlow<TitleState>(TitleState.Idle)
    override val progress = MutableStateFlow(NOTHING)

    /** null: no movie is open. */
    private var wish: Wish? = null
    private var permit: Permit? = null

    /** Reads the movie and plays it. */
    private var viewing: Job? = null

    /** The stream in the player. null: none, also during a long pause. */
    private var stream: OpenStream? = null

    /** The first picture or sound of [stream] was there, so the player knows place and length. */
    private var started = false

    /** Waits for further presses before the player jumps. null: no jump waits. */
    private var jump: Job? = null

    /** Gives the connection back after a long pause. */
    private var pauseLimit: Job? = null

    override fun play(filter: Filter, movie: MovieId, fromMs: Long) {
        stop()
        stopTuner()
        wish = Wish(filter, movie)
        progress.value = NOTHING.copy(positionMs = fromMs)
        read()
    }

    override fun pause() {
        if (state.value is TitleState.Playing) parts.streams.player.pause()
    }

    override fun goOn() {
        val movie = (state.value as? TitleState.Paused)?.movie ?: return
        if (stream != null) {
            parts.streams.player.play()
        } else {
            viewing = scope.launch { view(movie) }
        }
    }

    override fun seekTo(positionMs: Long) {
        val now = progress.value
        val open = state.value.let { it is TitleState.Loading || it is TitleState.Playing || it is TitleState.Paused }
        if (!open || !now.canSeek) return
        val last = if (now.durationMs > 0) (now.durationMs - BEFORE_END_MS).coerceAtLeast(0) else Long.MAX_VALUE
        progress.value = now.copy(positionMs = positionMs.coerceIn(0, last))
        jump?.cancel()
        jump = scope.launch {
            delay(Tunables.SEEK_WAIT)
            jump = null
            // Without a stream, the next one starts at the new place.
            if (stream != null) parts.streams.player.seekTo(progress.value.positionMs)
        }
    }

    override fun retry() {
        if (state.value is TitleState.Stopped) read()
    }

    override fun stopTrying() {
        val movie = (state.value as? TitleState.Loading)?.movie ?: return
        end(TitleState.Stopped(movie, StopCause.UserStopped))
    }

    override fun stop() {
        if (wish == null) return
        wish = null
        end(TitleState.Idle)
        progress.value = NOTHING
    }

    /** Reads the movie that the user asked for, and starts it. */
    private fun read() {
        val asked = wish ?: return
        viewing?.cancel()
        viewing = scope.launch {
            val movie = movies.movieToPlay(asked.filter, asked.movie)
            if (movie == null) showGone() else view(movie)
        }
    }

    private fun showGone() {
        log.info("Movie {} is gone", wish?.movie?.value)
        end(TitleState.Stopped(null, StopCause.ChannelGone))
    }

    /** Opens the stream at the place of [progress] and plays it to its end. To stop it earlier, call [endStream]. */
    private suspend fun view(movie: PlayableMovie) {
        log.info("Movie {} loads", movie.card.movie.value)
        show(TitleState.Loading(movie))
        val account = parts.accounts.account(movie.account).first() ?: return showGone()
        val failure = open(movie, parts.openPermit(account).also { permit = it }) ?: watch(movie)
        log.info("Movie {} stopped: {}", movie.card.movie.value, failure)
        end(if (failure == Failure.ENDED) TitleState.Ended(movie) else TitleState.Stopped(movie, StopCause.ChannelNotResponding))
    }

    /** Opens the stream once. null: the picture or the sound is there. */
    private suspend fun open(movie: PlayableMovie, permit: Permit): Failure? {
        val stored = details.details(movie.card.movie)?.details
        if (progress.value.durationMs == 0L) progress.value = progress.value.copy(durationMs = (stored?.seconds ?: 0) * 1000L)
        wish?.let { tracks.prepare(parts.streams.player, it.filter.profile) }
        val server = when (val ready = parts.servers.ready(permit, movie.account, null)) {
            is Ready.Go -> ready.address
            is Ready.Other -> ready.address
            is Ready.Stop -> return Failure.LOGIN_CHECK_FAILED
        }
        val url = parts.api.movieAddress(movie.account, movie.providerId, server, stored?.extension ?: movie.extension)
            ?: return Failure.LOGIN_UNREADABLE
        // A jump that still waits is part of this request.
        cancelJump()
        val opened = parts.streams.open(url, parts.client(), permit, startAtMs = progress.value.positionMs)
        stream = opened
        opened.onTracks = ::readProgress
        opened.onPlaying = { playerChanged(movie) }
        return opened.start()
    }

    /** Shows the movie until its stream ends. An end during a pause shows only when the user goes on. */
    private suspend fun watch(movie: PlayableMovie): Failure = coroutineScope {
        started = true
        playerChanged(movie)
        val clock = launch {
            while (true) {
                readProgress()
                delay(PROGRESS_STEP)
            }
        }
        val failure = checkNotNull(stream).end()
        state.first { it !is TitleState.Paused }
        clock.cancel()
        readProgress()
        failure
    }

    /** Turns what the player does into a state. The headphones and other apps pause it too. */
    private fun playerChanged(movie: PlayableMovie) {
        if (!started) return
        val player = parts.streams.player
        if (player.playWhenReady) {
            pauseLimit?.cancel()
            show(TitleState.Playing(movie, waiting = !player.isPlaying))
        } else if (state.value !is TitleState.Paused) {
            show(TitleState.Paused(movie))
            pauseLimit = scope.launch {
                delay(Tunables.PAUSE_KEEPS_STREAM)
                log.info("Movie {} is paused for long, its connection is given back", movie.card.movie.value)
                readProgress()
                endStream()
            }
        }
        readProgress()
    }

    private fun readProgress() {
        if (!started) return
        val player = parts.streams.player
        val now = progress.value
        progress.value = Progress(
            positionMs = if (jump == null) player.currentPosition else now.positionMs,
            // Unknown lengths are negative.
            durationMs = player.duration.takeIf { it > 0 } ?: now.durationMs,
            canSeek = player.isCurrentMediaItemSeekable,
            soundNotSupported = tracks.read(player).soundNotSupported,
        )
    }

    private fun cancelJump() {
        jump?.cancel()
        jump = null
    }

    /** Ends the stream and gives the connection back. [progress] keeps the place. */
    private fun endStream() {
        viewing?.cancel()
        pauseLimit?.cancel()
        cancelJump()
        if (stream != null) parts.streams.stop()
        stream = null
        started = false
        permit?.close()
        permit = null
    }

    private fun end(last: TitleState) {
        endStream()
        show(last)
    }

    private fun show(new: TitleState) {
        state.value = new
        holder.keepScreenOn = new is TitleState.Loading || new is TitleState.Playing || new is TitleState.Reconnecting
    }
}
