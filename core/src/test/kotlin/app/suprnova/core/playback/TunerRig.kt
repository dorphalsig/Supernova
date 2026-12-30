package app.suprnova.core.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import app.suprnova.core.catalog.MovieName
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeDetailsStore
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeHistoryStore
import app.suprnova.core.parts.FakeLiveStore
import app.suprnova.core.parts.FakeMovieStore
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.parts.FakeXcApi
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.core.xc.StreamAddress
import app.suprnova.core.xc.XcApi
import app.suprnova.fakeprovider.FakeProvider
import java.net.ConnectException
import java.net.SocketException
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.fail
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock

internal val ACCOUNT = AccountId(1)
internal val LIST = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)

/** The real tuner with the real player, playing from the fake provider. Only the decoders and the stores are fakes. */
internal class TunerRig(
    addresses: (FakeProvider) -> List<String> = { listOf(it.address) },
    private val programLock: ProgramLock = ProgramLock(),
) : AutoCloseable {
    val provider = FakeProvider()
    val context: Context = ApplicationProvider.getApplicationContext()
    val connections = TestConnections()
    val renderers = TestRenderers()
    val holder = PlayerHolder()
    val users = Calls().apply { set("watched", Written.Ok(Unit)) }
    val accounts = Calls().apply { set("saveCatalogCounts", Written.Ok(Unit)) }
    val device = Calls().apply { set("hasNetwork", true) }

    /** The hosts part refuses each redirect. */
    @Volatile var refuseRedirects = false

    /** No server can be reached. */
    @Volatile var offline = false

    /** Runs before each request of a stream, on the thread that loads. */
    @Volatile var beforeRequest: () -> Unit = {}

    /** Each stream loses its connection after so many bytes, as when a server resets it. null: none does. */
    @Volatile var resetAfter: Long? = null

    /** The channels by title. A title that is missing is gone. */
    val channels = sortedMapOf<Long, PlayableChannel>()

    val movieStore = Calls()
    val details = Calls()
    val history = Calls().apply { set("savePlace", Written.Ok(Unit)) }

    /** Runs while a channel is being read. */
    var whileReading: suspend () -> Unit = {}

    /** How far the clock goes with each step of work. */
    var stepMillis = STEP_MILLIS

    /** How long [until] waits, in real time. */
    var limitSeconds = REAL_LIMIT_SECONDS

    /** Every state in order. */
    val states = mutableListOf<PlayerState>()

    /** Every state of the movie in order. */
    val movieStates = mutableListOf<TitleState>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serverList = addresses(provider).mapIndexed { i, url -> ServerAddress(ServerNumber(i + 1), url) }

    private val client = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1)).fastFallback(false).retryOnConnectionFailure(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .connectTimeout(READ_LIMIT_MILLIS, TimeUnit.MILLISECONDS).readTimeout(READ_LIMIT_MILLIS, TimeUnit.MILLISECONDS)
        .addInterceptor { chain ->
            if (offline) throw ConnectException("offline")
            beforeRequest()
            chain.proceed(chain.request()).also {
                if (refuseRedirects && it.priorResponse != null) throw HostRefusedException(HostRefusedException.Reason.HOME_NETWORK)
            }.let { answer -> resetAfter?.let { answer.resetAfter(it) } ?: answer }
        }.build()

    val servers = TestServers(serverList, client)

    private val live = object : LiveStore by FakeLiveStore() {
        override suspend fun channelToPlay(filter: Filter, title: TitleId, now: Long): PlayableChannel? {
            whileReading()
            return channels[title.value]
        }
        override suspend fun neighbor(filter: Filter, account: AccountId, list: OpenList, now: Long, from: TitleId, step: Int): TitleId? {
            val all = channels.keys.toList()
            if (all.size < 2) return null
            return TitleId(all[(all.indexOf(from.value) + step).mod(all.size)])
        }
    }

    private val api = object : XcApi by FakeXcApi() {
        override suspend fun liveAddress(account: AccountId, channel: Long, server: ServerAddress, format: StreamFormat): StreamAddress? {
            if (loginUnreadable) return null
            val ending = if (format == StreamFormat.HLS) "m3u8" else "ts"
            return StreamAddress("${server.url}/live/${FakeProvider.USER}/${FakeProvider.PASSWORD}/$channel.$ending".toHttpUrl(), format == StreamFormat.HLS)
        }
        override suspend fun movieAddress(account: AccountId, movie: Long, server: ServerAddress, extension: String?): StreamAddress? {
            if (loginUnreadable) return null
            return StreamAddress("${server.url}/movie/${FakeProvider.USER}/${FakeProvider.PASSWORD}/$movie.$extension".toHttpUrl(), isHls = false)
        }
    }
    var loginUnreadable = false

    /** Runs while a place is being saved, and after it. */
    var whileSaving: suspend () -> Unit = {}
    var onSaved: (Place) -> Unit = {}

    private val places = object : HistoryStore by FakeHistoryStore(history) {
        override suspend fun savePlace(profile: ProfileId, movie: MovieId, place: Place, at: Long): Written<Unit> {
            whileSaving()
            return history.answer<Written<Unit>>("savePlace", profile, movie, place, at).also { onSaved(place) }
        }
    }

    private val parts = PlaybackParts(
        FakeAccountStore(accounts), connections, servers, api, FakeDeviceFacts(device), { client },
        StreamPlayer(context, holder, renderers), { android.os.SystemClock.elapsedRealtime() / 1000 },
    )

    val tuner = RealTuner(
        live, FakeUserStore(users), FakeSettings(Calls().apply { set("get", "1") }), holder, parts,
        Tracks(), programLock, { setOf(Quality.NONE, Quality.SD, Quality.HD, Quality.FHD) }, scope,
    )

    /** Plays movies on the same player as [tuner]. */
    val movies = RealTitlePlayer(holder, parts, tuner::stop, FakeMovieStore(movieStore), FakeDetailsStore(details), places, Tracks(), scope)

    init {
        movieStore.set("movieToPlay", movie(MOVIE))
        details.set("details", null)
        catalogCounts(false)
        for (title in 1L..5L) channels[title] = channel(title)
        // Unconfined, so that no state is skipped.
        scope.launch(Dispatchers.Unconfined) { tuner.state.collect { states += it } }
        scope.launch(Dispatchers.Unconfined) { movies.state.collect { movieStates += it } }
    }

    fun catalogCounts(on: Boolean) = accounts.set(
        "account", flowOf(Account(ACCOUNT, "", 0, AccountStatus.ACTIVE, null, 1, true, true, on, null, serverList)),
    )

    fun tune(title: Long, listing: Long? = null) = tuner.tune(FILTER, TitleId(title), LIST, listing?.let(::ListingId))

    /** Lets the player and the tuner work until [condition] is true. Their clock runs faster than the real one. */
    fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(limitSeconds)
        while (!condition()) {
            if (System.nanoTime() > end) fail("waited in vain for: $what. State: ${tuner.state.value}, movie: ${movies.state.value}, ${movies.progress.value}, provider: ${provider.requests}")
            work()
        }
    }

    /** Lets the player and the tuner work for some of their time. */
    fun letRun(millis: Long) = repeat((millis / STEP_MILLIS).toInt()) { work() }

    /** Lets much time pass in large steps, while nothing plays. */
    fun letRest(time: kotlin.time.Duration) = repeat(time.inWholeSeconds.toInt()) { work(1_000) }

    private fun work(millis: Long = stepMillis) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(millis))
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(2)
    }

    fun untilPlaying(title: Long): PlayerState.Playing {
        until("channel $title plays") { (tuner.state.value as? PlayerState.Playing)?.channel?.card?.title?.value == title }
        return tuner.state.value as PlayerState.Playing
    }

    fun untilStopped(): PlayerState.Stopped {
        until("the channel stops") { tuner.state.value is PlayerState.Stopped }
        return tuner.state.value as PlayerState.Stopped
    }

    /** How often the provider was asked for the stream of a listing. */
    fun tries(providerId: Long) = provider.requests.count { it.startsWith("live/$providerId.") }

    private fun Response.resetAfter(bytes: Long): Response {
        val source = object : ForwardingSource(body.source()) {
            private var left = bytes
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (left == 0L) throw SocketException("Connection reset")
                return super.read(sink, minOf(left, byteCount)).also { if (it > 0) left -= it }
            }
        }
        return newBuilder().body(source.buffer().asResponseBody(body.contentType(), body.contentLength())).build()
    }

    override fun close() {
        movies.stop()
        tuner.stop()
        holder.player?.release()
        scope.cancel()
        provider.close()
    }

    companion object {
        val FILTER = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
        const val MOVIE = 1000L

        /** The movie has the number of the provider's movie. */
        fun movie(id: Long) = PlayableMovie(
            MovieCard(MovieId(id), MovieName("Sample", null, null, null), null, null, null, PosterSource(ACCOUNT, null, "")), ACCOUNT, id, "mkv",
        )
        val VIDEO_AND_AUDIO = setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)
        private const val READ_LIMIT_MILLIS = 700L
        private const val REAL_LIMIT_SECONDS = 30L
        private const val STEP_MILLIS = 10L

        fun channel(
            title: Long, vararg listings: Pair<Long, Quality> = arrayOf(title to Quality.NONE),
            format: StreamFormat = StreamFormat.TS, locked: Boolean = false, radio: Boolean = false,
        ): PlayableChannel {
            // The listing has the number of the provider's channel, so tests need only one of them.
            val all = listings.map { (id, quality) -> PlayableListing(ListingId(id), id, quality, "") }
            val card = ChannelCard(TitleId(title), null, "", LogoSource(ACCOUNT, null, null, ""), Quality.NONE, "", false, false, null, all)
            return PlayableChannel(card, ACCOUNT, format, null, locked, radio)
        }
    }
}
