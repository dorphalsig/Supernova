package app.suprnova.core.graph

import android.content.Context
import android.os.Process
import app.suprnova.core.catalog.ChannelRulesMaker
import app.suprnova.core.catalog.MovieGenres
import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.catalog.MovieTitles
import app.suprnova.core.catalog.NameIndexMaker
import app.suprnova.core.catalog.ReferenceReader
import app.suprnova.core.catalog.RuleTables
import app.suprnova.core.catalog.SportRules
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TypedAddress
import app.suprnova.core.connections.Connections
import app.suprnova.core.guide.GuideRulesMaker
import app.suprnova.core.hosts.Clients
import app.suprnova.core.hosts.HostList
import app.suprnova.core.images.Backdrop
import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.images.Poster
import app.suprnova.core.images.pictureLoader
import app.suprnova.core.log.LogFile
import app.suprnova.core.playback.Leaving
import app.suprnova.core.playback.PlaybackParts
import app.suprnova.core.playback.PlayerHolder
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.playback.Tuner
import app.suprnova.core.playback.VideoArea
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.GateMemory
import app.suprnova.core.publicfiles.PublicFiles
import app.suprnova.core.publicfiles.XmltvReader
import app.suprnova.core.screens.AppViewModel
import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.MovieListViewModel
import app.suprnova.core.screens.MoviePageViewModel
import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.screens.PassHolder
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ScheduleViewModel
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.ViewModels
import app.suprnova.core.secrets.PinVault
import app.suprnova.core.secrets.SecretReader
import app.suprnova.core.secrets.Vault
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.AppDatabase
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.Cleanup
import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.GuideChoiceStore
import app.suprnova.core.storage.GuideStore
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.HostStore
import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.PictureStore
import app.suprnova.core.storage.ProgramStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.TitleStore
import app.suprnova.core.storage.UserStore
import app.suprnova.core.sync.DailyWork
import app.suprnova.core.sync.ShortGuide
import app.suprnova.core.sync.StepRunner
import app.suprnova.core.sync.StoreTurns
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.Addresses
import app.suprnova.core.xc.ListFiles
import app.suprnova.core.xc.ServerMemory
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.XcApi
import coil3.ImageLoader
import java.io.File
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

/** Everything that the module app needs. */
interface AppParts {
    val viewModels: ViewModels
    val leaving: Leaving
    val dailyWork: DailyWork
    val videoArea: VideoArea
    val channelLogo: ChannelLogo
    val poster: Poster
    val backdrop: Backdrop
}

/**
 * Creates every object of core. Each one comes from a file of its own, `<Name>Part.kt`, which is all that the task of a class
 * changes here. Until the class exists, its part gives a stand-in that is
 * empty or says "Not built yet", and never throws.
 *
 * @param publicHosts the hosts of all lines of guide-sources.json
 */
class CoreGraph(context: Context, val publicHosts: Set<String>) : AppParts {
    val context: Context = context.applicationContext
    val features: Set<Feature> = FEATURES

    /** The only places that read the clock. [now] is in UTC seconds. */
    val now: () -> Long = { System.currentTimeMillis() / 1000 }
    val zone: () -> ZoneId = { ZoneId.systemDefault() }

    // The threads of the build spec.
    val main: CoroutineDispatcher get() = Dispatchers.Main
    val network: CoroutineDispatcher = Dispatchers.IO
    val store: CoroutineDispatcher by lazy { oneThread("store", Process.THREAD_PRIORITY_BACKGROUND) }
    val display: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    val vaultThread: CoroutineDispatcher by lazy { oneThread("vault", Process.THREAD_PRIORITY_DEFAULT) }

    /** For work that lives as long as the process. */
    val scope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + main) }

    val playerHolder = PlayerHolder()
    val passHolder = PassHolder()
    val ruleTables = RuleTables { file -> this.context.assets.open("rules/$file") }

    val database: AppDatabase by lazy { databasePart(this) }
    val typedAddress: TypedAddress by lazy { typedAddressPart(this) }
    val deviceFacts: DeviceFacts by lazy { deviceFactsPart(this) }
    val connections: Connections by lazy { connectionsPart(this) }
    val vault: Vault by lazy { vaultPart(this) }
    val secretReader: SecretReader by lazy { secretReaderPart(this) }
    val pinVault: PinVault by lazy { pinVaultPart(this) }
    val gate: Gate by lazy { gatePart(this) }
    val gateMemory: GateMemory by lazy { gateMemoryPart(this) }
    val clients: Clients by lazy { clientsPart(this) }
    val hostList: HostList by lazy { hostListPart(this) }
    val xcApi: XcApi by lazy { xcApiPart(this) }
    /** The leftovers go before the first list of this process loads. */
    val listFiles: ListFiles by lazy { ListFiles(File(this.context.cacheDir, "lists")).also { files -> scope.launch(network) { files.deleteLeftovers() } } }
    internal val storeTurns = StoreTurns()
    val servers: Servers by lazy { serversPart(this) }
    val serverMemory: ServerMemory by lazy { serverMemoryPart(this) }
    val addresses: Addresses by lazy { addressesPart(this) }
    val channelRulesMaker: ChannelRulesMaker by lazy { channelRulesMakerPart(this) }
    val referenceReader: ReferenceReader by lazy { referenceReaderPart(this) }
    val nameIndexMaker: NameIndexMaker by lazy { nameIndexMakerPart(this) }
    val sportRules: SportRules by lazy { sportRulesPart(this) }
    val guideRulesMaker: GuideRulesMaker by lazy { guideRulesMakerPart(this) }
    val publicFiles: PublicFiles by lazy { publicFilesPart(this) }
    val xmltvReader: XmltvReader by lazy { xmltvReaderPart(this) }
    val movieTitles: MovieTitles by lazy { movieTitlesPart(this) }
    val movieLanguages: MovieLanguages by lazy { movieLanguagesPart(this) }
    val movieGenres: MovieGenres by lazy { movieGenresPart(this) }
    val catalogStore: CatalogStore by lazy { catalogStorePart(this) }
    val movieStore: MovieStore by lazy { movieStorePart(this) }
    val detailsStore: DetailsStore by lazy { detailsStorePart(this) }
    val historyStore: HistoryStore by lazy { historyStorePart(this) }
    val titleStore: TitleStore by lazy { titleStorePart(this) }
    val guideStore: GuideStore by lazy { guideStorePart(this) }
    val guideChoiceStore: GuideChoiceStore by lazy { guideChoiceStorePart(this) }
    val liveStore: LiveStore by lazy { liveStorePart(this) }
    val programStore: ProgramStore by lazy { programStorePart(this) }
    val userStore: UserStore by lazy { userStorePart(this) }
    val accountStore: AccountStore by lazy { accountStorePart(this) }
    val settings: Settings by lazy { settingsPart(this) }
    val jobStore: JobStore by lazy { jobStorePart(this) }
    val hostStore: HostStore by lazy { hostStorePart(this) }
    val pictureStore: PictureStore by lazy { pictureStorePart(this) }
    val cleanup: Cleanup by lazy { cleanupPart(this) }
    val syncQueue: SyncQueue by lazy { syncQueuePart(this) }
    val shortGuide: ShortGuide by lazy { shortGuidePart(this) }
    internal val playbackParts: PlaybackParts by lazy { playbackPartsPart(this) }
    val tuner: Tuner by lazy { tunerPart(this) }
    val titlePlayer: TitlePlayer by lazy { titlePlayerPart(this) }
    val logFile: LogFile by lazy { logFilePart(this) }

    override val viewModels: ViewModels by lazy { RealViewModels(this) }
    override val leaving: Leaving by lazy { leavingPart(this) }
    override val dailyWork: DailyWork by lazy { dailyWorkPart(this) }
    override val videoArea: VideoArea by lazy { videoAreaPart(this) }
    override val channelLogo: ChannelLogo by lazy { channelLogoPart(this) }
    override val poster: Poster by lazy { posterPart(this) }
    override val backdrop: Backdrop by lazy { backdropPart(this) }

    /** Holds the caches of the pictures. */
    val pictureLoader: ImageLoader by lazy { pictureLoader(context) }

    val listSteps: List<StepRunner> by lazy { listStepsPart(this) }
    val sortSteps: List<StepRunner> by lazy { sortStepsPart(this) }
    val guideSteps: List<StepRunner> by lazy { guideStepsPart(this) }
    val cleanupStep: List<StepRunner> by lazy { cleanupStepPart(this) }

    fun appViewModel(): AppViewModel = appViewModelPart(this)
    fun setupViewModel(): SetupViewModel = setupViewModelPart(this)
    fun loadingViewModel(): LoadingViewModel = loadingViewModelPart(this)
    fun homeViewModel(): HomeViewModel = homeViewModelPart(this)
    fun liveTvViewModel(): LiveTvViewModel = liveTvViewModelPart(this)
    fun moviesViewModel(): MoviesViewModel = moviesViewModelPart(this)
    fun movieListViewModel(): MovieListViewModel = movieListViewModelPart(this)
    fun moviePageViewModel(): MoviePageViewModel = moviePageViewModelPart(this)
    fun moviePlayerViewModel(): MoviePlayerViewModel = moviePlayerViewModelPart(this)
    fun scheduleViewModel(): ScheduleViewModel = scheduleViewModelPart(this)
    fun playerViewModel(): PlayerViewModel = playerViewModelPart(this)
    fun pinViewModel(): PinViewModel = pinViewModelPart(this)
    fun settingsViewModel(): SettingsViewModel = settingsViewModelPart(this)

    init {
        LoggerFactory.getLogger("graph").debug("CoreGraph created")
    }

    private fun oneThread(name: String, priority: Int): ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(priority)
                work.run()
            }, name)
        }.asCoroutineDispatcher()
}
