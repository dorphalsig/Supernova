package app.suprnova.core.jointests

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.connections.RealConnections
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.graph.stopWork
import app.suprnova.core.graph.useComputerDatabase
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakePublicFiles
import app.suprnova.core.playback.PlaybackParts
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.ProgramLock
import app.suprnova.core.playback.RealTuner
import app.suprnova.core.playback.StreamPlayer
import app.suprnova.core.playback.TestRenderers
import app.suprnova.core.playback.Tracks
import app.suprnova.core.playback.Tuner
import app.suprnova.core.profiles.Filter
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.secrets.SecretReader
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PageRequest
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import app.suprnova.fakeprovider.FakeProvider
import java.io.File
import java.io.IOException
import java.net.Socket
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.fail
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock

/**
 * The real load and the real player on one [CoreGraph], with the real permits and the real database, against the fake
 * provider. Fakes are only the decoders, the stored login and the public files, which are on the internet.
 *
 * The test thread is the main thread of the app. It works, and time passes, only in [until] and [letRun].
 */
internal class LoadRig : AutoCloseable {
    val provider = FakeProvider()
    val connections = CountingConnections()

    /** Added to the clock of the load, in seconds. */
    @Volatile var later = 0L

    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    val tuner: Tuner get() = graph.tuner
    val queue: SyncQueue get() = graph.syncQueue
    val account: AccountId
    private val models = mutableListOf<ViewModel>()

    init {
        graph.useComputerDatabase()
        replace("now") { System.currentTimeMillis() / 1000 + later }
        replacePart("connections", connections)
        replacePart("secretReader", object : SecretReader {
            override suspend fun login(account: AccountId) = VaultResult.Ok(Login(FakeProvider.USER, FakeProvider.PASSWORD))
        })
        replacePart("publicFiles", FakePublicFiles(Calls().apply {
            set("download", FileResult.Failed(SyncProblem.NO_ANSWER))
            set("channelReference", null as ChannelReference?)
        }))
        replacePart("tuner", testTuner())
        account = wait("the account") {
            check((graph.userStore.createOwner() as Written.Ok).value == FILTER.profile)
            val facts = AccountFacts(null, 1, 0, allowsTs = true, allowsHls = false)
            val made = graph.accountStore.create("", listOf(provider.address), ServerNumber(1), facts)
            graph.settings.set(SettingName.ACCOUNT_IN_USE, (made as Written.Ok).value.value.toString())
            graph.settings.set(SettingName.PROFILE_IN_USE, FILTER.profile.value.toString())
            graph.settings.set(SettingName.SETUP_FINISHED, "1")
            made.value
        }
        connections.setLimit(account, 1, catalogCounts = false)
    }

    /** As the graph makes it, but with decoders that a computer has, and with a clock that a test moves. */
    private fun testTuner() = RealTuner(
        graph.liveStore, graph.userStore, graph.settings, graph.playerHolder,
        PlaybackParts(
            graph.accountStore, connections, graph.servers, graph.xcApi, graph.deviceFacts, { graph.clients.client(ClientPurpose.STREAM) },
            StreamPlayer(graph.context, graph.playerHolder, TestRenderers()), { SystemClock.elapsedRealtime() / 1000 },
        ),
        Tracks(graph.context, graph.userStore), ProgramLock(), { setOf(Quality.NONE, Quality.SD, Quality.HD, Quality.FHD) }, graph.scope + Dispatchers.Main.immediate,
    )

    private fun replacePart(name: String, part: Any) = replace("$name\$delegate", lazyOf(part))

    private fun replace(field: String, value: Any) =
        CoreGraph::class.java.getDeclaredField(field).apply { isAccessible = true }.set(graph, value)

    // The load

    fun line(part: CatalogPart): PartState? = queue.status.value.parts[part]

    /** How often the provider got a request for a list. */
    fun requests(action: String) = provider.requests.count { it.endsWith(" $action") }

    /** Files of lists that are on their way into the storage. */
    fun listFiles(): Int = File(graph.context.cacheDir, "lists").list().orEmpty().size

    /** How often the provider got a login check. A round has one, and playback has one only when a channel gives up. */
    fun loginChecks() = provider.requests.count { it == "player_api.php" }

    fun catalogCounts(): Boolean = wait("the account") { graph.accountStore.account(account).first() }!!.catalogCounts

    fun stored(type: ListType): Int = wait("the counts") { graph.catalogStore.counts(account) }[type] ?: 0

    /** The list was given up as a whole, so the next load reads it by category. */
    fun readByCategory(type: ListType) = wait("the state of the list") {
        val state = graph.catalogStore.listState(account, type)
        check(graph.catalogStore.saveListState(account, type, state.copy(byCategorySince = System.currentTimeMillis() / 1000)) is Written.Ok)
    }

    fun untilLoaded() = until("the load ends") { !queue.status.value.running }

    /** A complete first load, without playback. */
    fun loadOnce() {
        queue.start(account, SyncQueue.Reason.FIRST_LOAD)
        until("the round starts") { queue.status.value.running }
        untilLoaded()
        val open = listOf(CatalogPart.CHANNELS, CatalogPart.MOVIES, CatalogPart.SERIES).filter { line(it) != PartState.Done }
        check(open.isEmpty()) { "not loaded: ${queue.status.value}" }
    }

    /** Asks for a poster on the provider's server, as [app.suprnova.core.images.RealPoster] does. */
    fun startPoster() {
        val permit = checkNotNull(connections.openForPicture(account))
        val request = Request.Builder().url("${provider.address}/logo/m1.png").build()
        permit.requests(graph.clients.client(ClientPurpose.PICTURE)).newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = permit.close()
            override fun onResponse(call: Call, response: Response) = permit.use { response.use { runCatching { it.body.bytes() } } }.let {}
        })
        until("the poster is on its way") { provider.requests.any { "logo/m1" in it } }
    }

    // The channels

    /** The channels as the list of Live TV shows them. */
    fun channels(): List<TitleId> = wait("the channels") {
        graph.liveStore.page(FILTER, PageRequest(account, LIST, after = null, from = 0, to = 1, now = 0))
    }.rows.map { it.channel.title }

    fun tune(channel: TitleId) = tuner.tune(FILTER, channel, LIST)

    fun untilPlaying(what: String = "a channel plays") = until(what) { tuner.state.value is PlayerState.Playing }

    /** How often the provider was asked for a stream. */
    fun streamRequests() = provider.requests.count { it.startsWith("live/") }

    // The screens

    /** The models of the screens, as the graph makes them. */
    fun liveTv(): LiveTvViewModel = graph.liveTvViewModel().also { models += it as ViewModel }
    fun player(): PlayerViewModel = graph.playerViewModel().also { models += it as ViewModel }
    fun loading(): LoadingViewModel = graph.loadingViewModel().also { models += it as ViewModel }
    fun movies(): MoviesViewModel = graph.moviesViewModel().also { models += it as ViewModel }

    // Time

    /** Works until [condition] is true. The clock of the player runs about as fast as the network needs. */
    fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + REAL_LIMIT_NANOS
        while (!condition()) {
            if (System.nanoTime() > end) fail("waited in vain for: $what. State: ${tuner.state.value}, load: ${queue.status.value}, provider: ${provider.requests.takeLast(20)}")
            work(FINE_STEP_MILLIS)
        }
    }

    /** Lets [millis] of the player's time pass. */
    fun letRun(millis: Long, step: Long = FINE_STEP_MILLIS) = repeat((millis / step).toInt()) { work(step) }

    private fun work(step: Long) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(step))
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(REAL_STEP_MILLIS)
    }

    private fun <T> wait(what: String, read: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { read() }
        val end = System.nanoTime() + REAL_LIMIT_NANOS
        while (!result.isCompleted) {
            if (System.nanoTime() > end) fail("waited in vain for: $what")
            work(1)
        }
        return result.getCompleted()
    }

    /** Ends all work before the database closes. */
    override fun close() {
        graph.tuner.stop()
        graph.playerHolder.player?.release()
        graph.stopWork(models)
        graph.database.close()
        provider.close()
    }

    companion object {
        val FILTER = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
        val LIST = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)
        private const val REAL_LIMIT_NANOS = 30_000_000_000
        private const val FINE_STEP_MILLIS = 10L
        private const val REAL_STEP_MILLIS = 2L
    }
}

/** The real permits, with a count of the sockets that are open at the same time. */
internal class CountingConnections(private val real: RealConnections = RealConnections()) : Connections by real {
    private val streams = CopyOnWriteArrayList<Socket>()
    private val catalog = CopyOnWriteArrayList<Socket>()
    private val answering = CopyOnWriteArrayList<Socket>()
    private val streamPeak = AtomicInteger()
    private val peak = AtomicInteger()

    /** The most stream sockets that were open together. */
    val mostStreams: Int get() = streamPeak.get()

    /** The most sockets of any kind that were open together since [forgetPeak]. */
    val most: Int get() = peak.get()

    /** Catalog requests that the provider has accepted and still answers. */
    val runningCatalogRequests: Int get() = answering.count { !it.isClosed }

    fun forgetPeak() = peak.set(0)

    /** No catalog request has its socket still open. */
    fun catalogSocketsClosed(): Boolean = catalog.all { it.isClosed }

    /** The network breaks the running stream off. */
    fun breakStream() = streams.filter { !it.isClosed }.forEach { it.close() }

    override fun openForPlayback(account: AccountId): Permit = CountingPermit(real.openForPlayback(account), streams)

    override fun openForSync(account: AccountId, onScreen: Boolean): Permit? =
        real.openForSync(account, onScreen)?.let { CountingPermit(it, catalog) }

    private inner class CountingPermit(private val permit: Permit, private val sockets: MutableList<Socket>) : Permit by permit {
        override fun requests(client: OkHttpClient): Call.Factory = permit.requests(
            client.newBuilder().addNetworkInterceptor { chain ->
                val socket = chain.connection()!!.socket()
                synchronized(peak) {
                    listOf(streams, catalog, answering).forEach { all -> all.removeAll { it.isClosed } }
                    if (socket !in sockets) sockets += socket
                    streamPeak.accumulateAndGet(streams.size, ::maxOf)
                    peak.accumulateAndGet(streams.size + catalog.size, ::maxOf)
                }
                chain.proceed(chain.request()).also { if (sockets === catalog && it.isSuccessful) answering += socket }
            }.build(),
        )
    }
}
