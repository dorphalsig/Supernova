package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.catalog.MovieName
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.Place
import app.suprnova.core.common.Message
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.Sport
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Topic
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.TitleId
import app.suprnova.core.hosts.ProviderHost
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.TitleState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.playback.StreamFacts
import app.suprnova.core.playback.TrackChoice
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.GridProgram
import app.suprnova.core.storage.GridRow
import app.suprnova.core.storage.EventRow
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import java.time.LocalDate

/**
 * One example state for each frame of the first table of `screens.md`. The frame's name is the key.
 * The data is invented: channels, programs, hosts and logins are examples, as the build spec says.
 * Frames with a panel or a picker open (row menu, picker, day list, topics) carry the state under the panel,
 * and the layout test opens the panel with its action.
 */
class FrameExample(val name: String, val screen: String, val setUp: (FakeViewModels) -> Unit)

object ExampleStates {
    /** 18:20 in Berlin on 2026-12-22, as UTC seconds. */
    const val NOW = 1_797_960_000L
    private val ACCOUNT = AccountId(1)
    private val PROFILE = ProfileId(1)
    private val TODAY: LocalDate = LocalDate.of(2026, 12, 22)
    private val DAYS = (0L..3L).map { TODAY.plusDays(it) }
    private val DE = listOf(Scope.Country("DE"))

    private fun at(minutes: Int, now: Long = NOW) = now + minutes * 60L

    private fun logo(letters: String) = LogoSource(ACCOUNT, provider = null, iptvOrg = null, letters = letters)

    private fun card(
        id: Long, number: Int?, name: String, letters: String, quality: Quality = Quality.HD, category: String = "Entertainment",
        favorite: Boolean = false, gone: Boolean = false, savedEntry: Long? = null,
    ) = ChannelCard(
        TitleId(id), number, name, logo(letters), quality, category, favorite, gone, savedEntry,
        listOf(PlayableListing(ListingId(id), id, quality, "Example $name")),
    )

    private fun prog(
        from: Int, to: Int, name: String?, genre: String? = "Entertainment", now: Long = NOW,
        locked: Boolean = false, match: Boolean = false, description: String? = null,
    ) = GridProgram(at(from, now), at(to, now), name, description, genre, match, locked)

    private fun row(c: ChannelCard, vararg programs: GridProgram, hasGuide: Boolean = true, timesChecked: Boolean = true, state: String? = null) =
        GridRow(c, programs.toList(), hasGuide, timesChecked, state)

    private fun field(text: String = "", error: Message? = null, marked: Boolean = false, note: Message? = null) =
        app.suprnova.core.screens.Field(text, error, marked, note)

    private fun form(
        addresses: List<app.suprnova.core.screens.Field> = listOf(field()), user: String = "", password: String = "",
        message: Message? = null, account: String = "My provider",
    ) = SetupState.Form(addresses, field(user), field(password), field(account), checking = false, message = message)

    // Favorites with a guide, the default of most Live TV frames.
    private val favoriteRows = listOf(
        row(card(101, 101, "Norda News", "NN", favorite = true, savedEntry = 1), prog(-35, 10, "Early Report", "News", match = true), prog(10, 40, "City Desk", "News")),
        row(card(118, 118, "Canal Brisa", "CB", favorite = true, savedEntry = 2), prog(-40, -5, "Kitchen Tides", "Cooking"), prog(-5, 30, "The Long Ferry", "Drama")),
        row(card(204, 204, "Arena One", "AO", category = "Sports", favorite = true, savedEntry = 3),
            prog(-60, 30, "Cup Day: Ostholm v Tarnau", "Sports", match = true), prog(30, 120, "Cup Night: Valmora v Estrin", "Sports")),
        row(card(207, 207, "Arena Two", "A2", favorite = true, savedEntry = 4), hasGuide = false),
        row(card(310, 310, "Kino Blau", "KB", favorite = true, savedEntry = 5), prog(-20, 60, "Paper Harbor", "Movie", locked = true)),
        row(card(501, 501, "Pixel Kids", "PK", favorite = true, savedEntry = 6), prog(-30, 15, "Moss & Button", "Kids"), prog(15, 45, "Goodnight, Comet", "Kids"), timesChecked = false),
    )

    private val menuTopics: List<TopicRow> = listOf(
        TopicRow(ChannelList.Favorites(PROFILE), 6), TopicRow(ChannelList.Recent(PROFILE), 9), TopicRow(ChannelList.All(DE), 38),
    ) + listOf(Topic.ENTERTAINMENT, Topic.MOVIES, Topic.SPORTS, Topic.NEWS, Topic.KIDS, Topic.DOCUMENTARY, Topic.LIFESTYLE,
        Topic.MUSIC, Topic.SHOPPING, Topic.LOCAL, Topic.ALWAYS_ON, Topic.RADIO, Topic.OTHER).map { TopicRow(ChannelList.InTopic(DE, it), 5) }

    private fun eveningAt(tomorrow: Boolean) = 1_797_966_900L + if (tomorrow) 86_400L else 0L

    private fun live(
        rows: List<GridRow> = favoriteRows,
        list: ChannelList = ChannelList.Favorites(PROFILE),
        chips: List<Chip> = emptyList(),
        chip: Chip? = null,
        layout: LiveTvState.Layout = LiveTvState.Layout.GRID,
        status: ScreenStatus = ScreenStatus.READY,
        now: Long = NOW,
        days: List<LocalDate> = DAYS,
        topics: List<TopicRow> = menuTopics,
        scopes: List<ScopeCount> = listOf(ScopeCount(Scope.Country("DE"), 38)),
        events: List<EventRow> = emptyList(),
        unnamed: UnnamedSlots = UnnamedSlots(0, false, emptyList()),
        details: GridProgram? = null,
        focused: TitleId? = null,
        playing: TitleId? = TitleId(101),
        guideAge: Long? = null,
        moving: Moving? = null,
        onlyWithGuide: Boolean = false,
        tomorrow: Boolean = false,
        message: Message? = null,
        problem: SyncProblem? = null,
    ) = LiveTvState(
        scope = ScopeChoice.One(Scope.Country("DE")), scopes = scopes, topics = topics, list = list, layout = layout,
        chips = chips, chip = chip, moving = moving, rows = rows, firstRow = 0, events = events, unnamed = unnamed,
        windowStart = now - 1800, now = now, eveningLabel = Evening(eveningAt(tomorrow), tomorrow), days = days,
        onlyWithGuide = onlyWithGuide, details = details, focused = focused, playing = playing, guideAge = guideAge,
        typedNumber = null, message = message, status = status, problem = problem,
    )

    private val sportEvents = listOf(
        EventRow(card(209, null, "Regional Handball: Velm v Orsa", "A3", category = "Sports"), "Regional Handball: Velm v Orsa", at(-20), at(70), Sport.HANDBALL),
        EventRow(card(213, 7, "Harbor Darts Open", "ES", category = "Sports"), "Harbor Darts Open", at(85), at(175), Sport.DARTS),
    )

    private val streamHd = PlayableListing(ListingId(204), 204, Quality.HD, "Example Arena One HD")
    private val streamFhd = PlayableListing(ListingId(205), 205, Quality.FHD, "Example Arena One FHD")

    private fun channel(id: Long = 204, number: Int = 204, name: String = "Arena One", letters: String = "AO") =
        PlayableChannel(card(id, number, name, letters, category = "Sports"), ACCOUNT, StreamFormat.HLS, null, lockedNow = false, isRadio = false)

    private val nowNextSport = NowNext(prog(-60, 30, "Cup Day: Ostholm v Tarnau", "Sports", match = true), prog(30, 120, "Cup Night", "Sports"))

    private val streamFacts = StreamFacts(
        audio = listOf(TrackChoice("en", "English", selected = true, supported = true), TrackChoice("de", "German", selected = false, supported = true)),
        subtitles = listOf(TrackChoice("en", "English", selected = false, supported = true)),
        listings = listOf(streamFhd, streamHd), current = ListingId(205), soundNotSupported = false, hasVideo = true,
    )

    private fun player(
        state: PlayerState = PlayerState.Playing(channel(), streamFhd), nowNext: NowNext = nowNextSport, panel: PlayerScreenState.Panel = PlayerScreenState.Panel.NONE,
        infoVisible: Boolean = true, showHint: Boolean = false, rows: List<GridRow> = favoriteRows, lists: List<TopicRow> = menuTopics, message: Message? = null,
    ) = PlayerScreenState(
        player = state, nowNext = nowNext, stream = streamFacts, infoVisible = infoVisible, showHint = showHint, panel = panel, channels = rows,
        scope = ScopeChoice.One(Scope.Country("DE")), scopes = listOf(ScopeCount(Scope.Country("DE"), 38)), lists = lists,
        list = OpenList(ChannelList.Favorites(PROFILE), onlyWithGuide = false), typedNumber = null, message = message,
    )

    private fun pinEnter(wrong: Boolean = false) = PinState.Enter(wrong)

    private val loadingParts = mapOf(
        CatalogPart.CHANNELS to PartState.Done, CatalogPart.MOVIES to PartState.Loading(47_000, found = 188_000, total = 188_000),
        CatalogPart.SERIES to PartState.Loading(3_000, found = 12_000), CatalogPart.GUIDE to PartState.Waiting,
    )
    private val pictureHosts = listOf("img.example.net", "cdn.example.org")

    private val account = Account(
        id = ACCOUNT, name = "My provider", createdAt = NOW - 86_400L * 30, status = AccountStatus.ACTIVE, expiresAt = 1_804_000_000L,
        maxConnections = 2, allowsTs = true, allowsHls = true, catalogCounts = true, checkedAt = NOW,
        servers = listOf(ServerAddress(ServerNumber(1), "https://line.example.net")),
    )

    private fun settings(
        message: Message? = null, form: AccountForm? = null, needsPin: Boolean = false,
    ) = SettingsState(
        needsPin = needsPin, account = account, username = "anna-tv", form = form,
        status = CatalogStatus(loadingParts.mapValues { PartState.Done }, running = false, catalogSuccess = NOW, guideSuccess = NOW, guideMissed = false),
        scopes = listOf(ScopeCount(Scope.Country("DE"), 38), ScopeCount(Scope.Country("AT"), 9)),
        saved = listOf(Scope.Country("DE"), Scope.Area("Arabic")),
        publicGuides = true, guideHosts = listOf("iptv-epg.org", "open-epg.com", "epgshare01.online"),
        providerPictures = true, pictureHosts = pictureHosts, channelReference = true,
        providerHosts = listOf(
            ProviderHost("line.example.net", ProviderHost.Source.FIRST_ADDRESS),
            ProviderHost("line2.example.net", ProviderHost.Source.OTHER_ADDRESS),
            ProviderHost("stream.example.org", ProviderHost.Source.REDIRECT),
        ),
        debugLog = false, logPath = null, appVersion = "1.0", message = message,
    )

    private fun accountForm(user: String = "anna-tv", message: Message? = null, addresses: List<app.suprnova.core.screens.Field> = listOf(field("https://line.example.net"))) =
        AccountForm(addresses, field(user), field("example-password"), checking = false, message = message)

    /** Stands in while a test has not set a state. The fakes start with it. */
    val placeholderLiveTv: LiveTvState get() = live()
    val placeholderPlayer: PlayerScreenState get() = player(infoVisible = false)
    val placeholderSettings: SettingsState get() = settings()

    // The places of "Check login and address" without a frame, each after a refused login. The player has 18, 18b, T17 and T17b.

    /** The loading screen whose channels failed. */
    val loadingRefused: LoadingState get() = LoadingState(
        loadingParts.mapValues { PartState.Waiting } + (CatalogPart.CHANNELS to PartState.Failed(SyncProblem.WRONG_LOGIN)),
        canStart = false, waitsForPlayback = false,
    )

    /** Live TV without channels, screen `live_empty`. */
    val liveRefused: LiveTvState get() = live(
        rows = emptyList(), status = ScreenStatus.STILL_LOADING_CATALOG, topics = emptyList(), playing = null,
        problem = SyncProblem.WRONG_LOGIN,
    )

    /** Movies without movies. */
    val moviesRefused: MoviesState get() =
        movieWall.copy(content = MoviesState.Content.FAILED, movies = emptyList(), problem = SyncProblem.WRONG_LOGIN)

    /** The player that the provider refused. */
    val playerRefused: PlayerScreenState get() =
        player(infoVisible = false, state = PlayerState.Stopped(channel(), StopCause.LoginRefused, otherListing = null))

    /** Invented movies, newest first. Without an address each poster shows its title. */
    val movies: List<MovieCard> = listOf(
        "Paper Harbor", "Glass Tundra", "The Long Ferry", "River Machines: The Early Years", "Copper Rain", "Cinder Row",
        "Nine Quiet Harbors", "Under the Ice Road", "Ridge Rally", "Winterlinje", "Second Balcony", "The Quick Ferry",
    ).mapIndexed { index, title ->
        val year = 2026 - index
        MovieCard(MovieId(index + 1L), MovieName(title, "EN", year, null), year, "Drama", 7.0, PosterSource(ACCOUNT, null, title))
    }

    private val movieWall = MoviesState(
        MoviesState.Content.MOVIES, emptyList(), movies, hasMore = false,
        language = "en", languages = listOf("de", "en", "es", "fr", ""), own = listOf("en"), problem = null,
    )

    /** The movies of the row "Continue watching" of frames 10 and T9, without pictures. */
    val inProgress: List<MovieInProgress> = listOf(
        Triple("Paper Harbor", 99, 51), Triple("Glass Tundra", 100, 30), Triple("The Long Ferry", 110, 85), Triple("Salt Flats", 100, 38),
    ).mapIndexed { index, (title, minutes, watched) ->
        val card = MovieCard(MovieId(101L + index), MovieName(title, null, 2025, null), 2025, null, null, PosterSource(ACCOUNT, null, title))
        MovieInProgress(card, Place(watched * 60_000L, minutes * 60_000L))
    }

    /** Where the invented movie of the page was left: 48 minutes before its end. */
    val place = Place(62 * 60_000L, 110 * 60_000L)

    /** Home at the first start: no channel was watched yet, and the movies still load. */
    private val homeFirstStart = HomeState(
        HomeState.Content.ROWS, emptyList(), emptyList(), emptyList(),
        listOf(TopicRow(ChannelList.InTopic(DE, Topic.ENTERTAINMENT), 84), TopicRow(ChannelList.InTopic(DE, Topic.MOVIES), 36)),
        movies, PROFILE, HomeProgress(CatalogPart.MOVIES, PartState.Loading(12_000, total = 188_000)),
    )

    /** Home before the first channels are stored. */
    private val homeNothingLoaded = HomeState(
        HomeState.Content.NONE, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), PROFILE,
        HomeProgress(CatalogPart.CHANNELS, PartState.Loading(3_000)),
    )

    /** Home after some use: channels watched last, favorites and movies. */
    val homeWithChannels: HomeState get() = HomeState(
        HomeState.Content.ROWS, continueWatching = emptyList(), recent = favoriteRows.map { it.channel }.reversed(), favorites = favoriteRows.map { it.channel },
        topics = emptyList(), movies = movies, profile = PROFILE, progress = null,
    )

    private const val PLOT = "After her father’s funeral, a shipping clerk inherits a warehouse full of folded paper boats, " +
        "each one dated and addressed to someone still living in the city."

    /** Longer than three lines on the TV, so that its plot can take the focus. */
    private const val LONG_PLOT = "$PLOT She sets out to deliver them one by one, and learns that every boat is an answer to a " +
        "question that somebody in the harbor stopped asking long ago."

    /** The page of an invented movie with every fact, without pictures. */
    fun moviePage(plot: String? = PLOT): MoviePageState = MoviePageState(
        MovieCard(MovieId(1), MovieName("Paper Harbor", null, 2024, null), 2024, "Drama", 7.0, PosterSource(ACCOUNT, null, "Paper Harbor")),
        MovieDetails(
            plot, cast = "Ilse Marant, Teo Vance and Noor Adeyi", genre = "Drama, Mystery", year = 2024, rating = 7.4,
            seconds = 6600, picture = null, backdrop = null, extension = "mkv",
        ),
        reading = false, problem = null,
    )

    /** An invented movie to play. */
    val playedMovie = PlayableMovie(movies.first(), ACCOUNT, 1, "mkv")

    /** The movie player, by default in the middle of a movie with its controls. */
    fun moviePlayer(
        player: TitleState = TitleState.Playing(playedMovie, waiting = false), controlsVisible: Boolean = true, canSeek: Boolean = true,
        soundNotSupported: Boolean = false,
    ) = MoviePlayerScreenState(player, Progress(1_492_000, 2_580_000, canSeek, soundNotSupported), controlsVisible)

    /** The sound and subtitles of the movie of frames 12e and 12f. */
    val movieTracks = MovieTracks(
        audio = listOf(
            TrackChoice("0", "English", selected = true, supported = true, detail = "5.1"),
            TrackChoice("1", "German", selected = false, supported = true, detail = "Stereo"),
        ),
        subtitles = listOf("English", "German", "Spanish").mapIndexed { place, name ->
            TrackChoice((place + 2).toString(), name, selected = false, supported = true)
        },
    )

    private fun setMoviePlayer(m: FakeViewModels, state: MoviePlayerScreenState) { m.moviePlayerModel.state.value = state }
    private fun setMoviePage(m: FakeViewModels, state: MoviePageState) { m.moviePageModel.state.value = state }
    private fun setHome(m: FakeViewModels, state: HomeState) { m.homeModel.state.value = state }
    private fun setMovies(m: FakeViewModels, state: MoviesState) { m.moviesModel.state.value = state }
    private fun setLive(m: FakeViewModels, state: LiveTvState) { m.liveTvModel.state.value = state }
    private fun setPlayer(m: FakeViewModels, state: PlayerScreenState) { m.playerModel.state.value = state }
    private fun setSettings(m: FakeViewModels, state: SettingsState) { m.settingsModel.state.value = state }
    private fun setSetup(m: FakeViewModels, state: SetupState) { m.setupModel.state.value = state }
    private fun setPin(m: FakeViewModels, state: PinState) { m.pinModel.state.value = state }
    private fun setLoading(m: FakeViewModels, state: LoadingState) { m.loadingModel.state.value = state }

    private val schedule = ScheduleState(
        channel = card(118, 118, "Canal Brisa", "CB", category = "Entertainment"), days = DAYS, day = TODAY,
        programs = listOf(prog(-40, 10, "Kitchen Tides", "Cooking", description = "On now"), prog(10, 70, "The Long Ferry", "Drama"),
            prog(70, 115, "Harbor Market", "Documentary"), prog(115, 160, "Late Report", "News")),
        timesChecked = true,
    )

    /** Home of the frames 01c, T21 and P6: there is also a movie to go on with. */
    private val homeAfterUse: HomeState get() = homeWithChannels.copy(continueWatching = inProgress)

    private fun allFrames(): List<FrameExample> = listOf(
        // Setup, tv
        FrameExample("15", "setup_form") { setSetup(it, form()) },
        FrameExample("15c", "setup_notice") { setSetup(it, SetupState.MemoryNotice) },
        FrameExample("15d", "setup_pin") { setSetup(it, SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null)) },
        FrameExample("15e", "setup_pin_repeat") { setSetup(it, SetupState.ChoosePin(repeat = true, didNotMatch = false, message = null)) },
        FrameExample("15f", "setup_form") { setSetup(it, form(addresses = listOf(field("https://line.ex", marked = true)), user = "anna")) },
        FrameExample("15g", "setup_form") { setSetup(it, form(addresses = listOf(field("https://line.example.net")), user = "anna-tv",
            password = "example-password", message = Message(R.string.common_login_wrong))) },
        FrameExample("15h", "setup_form") { setSetup(it, form(addresses = listOf(field("https://line.example.net"), field("")))) },
        FrameExample("15i", "setup_form") { setSetup(it, form(addresses = listOf(field("http://line.example.net",
            note = Message(R.string.common_address_not_encrypted))))) },
        FrameExample("15j", "setup_pin") { setSetup(it, SetupState.ChoosePin(repeat = false, didNotMatch = true, message = null)) },
        // Setup, tablet
        FrameExample("T13", "setup_form") { setSetup(it, form()) },
        FrameExample("T13b", "setup_form") { setSetup(it, form(addresses = listOf(field("https://line.ex", marked = true)), user = "anna")) },
        FrameExample("T13c", "setup_pin") { setSetup(it, SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null)) },
        FrameExample("T13d", "setup_pin_repeat") { setSetup(it, SetupState.ChoosePin(repeat = true, didNotMatch = false, message = null)) },
        FrameExample("T13e", "setup_form") { setSetup(it, form(addresses = listOf(field("https://line.example.net"), field("")))) },
        FrameExample("T13f", "setup_form") { setSetup(it, form(addresses = listOf(field("http://line.example.net",
            note = Message(R.string.common_address_not_encrypted))))) },
        FrameExample("T13g", "setup_pin") { setSetup(it, SetupState.ChoosePin(repeat = false, didNotMatch = true, message = null)) },
        // Home
        FrameExample("01c", "home") { setHome(it, homeAfterUse) },
        FrameExample("T21", "home") { setHome(it, homeAfterUse) },
        FrameExample("P6", "home") { setHome(it, homeAfterUse) },
        FrameExample("01d", "home") { setHome(it, homeFirstStart) },
        FrameExample("01e", "home_empty") { setHome(it, homeNothingLoaded) },
        FrameExample("T21b", "home") { setHome(it, homeFirstStart) },
        FrameExample("T21c", "home_empty") { setHome(it, homeNothingLoaded) },
        // Movies
        FrameExample("10", "movies") { setMovies(it, movieWall.copy(continueWatching = inProgress)) },
        FrameExample("T9", "movies") { setMovies(it, movieWall.copy(continueWatching = inProgress)) },
        // Movie page
        FrameExample("04", "movie_page") { setMoviePage(it, moviePage(LONG_PLOT).copy(place = place)) },
        FrameExample("T3", "movie_page") { setMoviePage(it, moviePage().copy(place = place)) },
        FrameExample("P2", "movie_page") { setMoviePage(it, moviePage().copy(place = place)) },
        // Movie player. A drop and a problem have no frame of their own
        FrameExample("12", "movie_player") { setMoviePlayer(it, moviePlayer()) },
        FrameExample("12e", "movie_player") { setMoviePlayer(it, moviePlayer().copy(tracks = movieTracks)) },
        FrameExample("12f", "movie_player_options") { setMoviePlayer(it, moviePlayer().copy(tracks = movieTracks, optionsOpen = true)) },
        FrameExample("T4", "movie_player") { setMoviePlayer(it, moviePlayer()) },
        FrameExample("P3", "movie_player") { setMoviePlayer(it, moviePlayer()) },
        FrameExample("movie_drop", "movie_player_reconnecting") {
            setMoviePlayer(it, moviePlayer(TitleState.Reconnecting(playedMovie, attempt = 1), controlsVisible = false))
        },
        FrameExample("movie_problem", "movie_player_problem") {
            setMoviePlayer(it, moviePlayer(TitleState.Stopped(playedMovie, StopCause.ChannelNotResponding), controlsVisible = false))
        },
        // Loading
        FrameExample("16", "loading") { setLoading(it, LoadingState(loadingParts, canStart = true, waitsForPlayback = false)) },
        FrameExample("16b", "loading") { setLoading(it, LoadingState(
            mapOf(CatalogPart.CHANNELS to PartState.Done, CatalogPart.MOVIES to PartState.WaitingForPlayback,
                CatalogPart.SERIES to PartState.WaitingForPlayback, CatalogPart.GUIDE to PartState.WaitingForPlayback),
            canStart = true, waitsForPlayback = true)) },
        FrameExample("T14", "loading") { setLoading(it, LoadingState(loadingParts, canStart = true, waitsForPlayback = false)) },
        FrameExample("T14b", "loading") { setLoading(it, LoadingState(
            mapOf(CatalogPart.CHANNELS to PartState.Done, CatalogPart.MOVIES to PartState.WaitingForPlayback,
                CatalogPart.SERIES to PartState.WaitingForPlayback, CatalogPart.GUIDE to PartState.WaitingForPlayback),
            canStart = true, waitsForPlayback = true)) },
        // PIN prompt and Forgot PIN, tv
        FrameExample("09b", "pin") { setPin(it, pinEnter()) },
        FrameExample("09h", "pin") { setPin(it, pinEnter(wrong = true)) },
        FrameExample("22", "pin") { setPin(it, PinState.Wait(seconds = 30)) },
        FrameExample("09c", "pin_login") { setPin(it, PinState.ProveOwner("My provider", field("", ), field(""), false, null, null)) },
        FrameExample("09d", "pin_login") { setPin(it, PinState.ProveOwner("My provider", field("anna-tv", marked = true), field("example-password", marked = true), false, null,
            Message(R.string.pin_prove_wrong))) },
        FrameExample("09e", "pin_login") { setPin(it, PinState.ProveOwner("My provider", field("anna-tv"), field("example-password"), false, null,
            Message(R.string.pin_prove_no_answer))) },
        FrameExample("09f", "pin_new") { setPin(it, PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null)) },
        FrameExample("09g", "pin_repeat") { setPin(it, PinState.ChooseNewPin(repeat = true, didNotMatch = false, message = null)) },
        // PIN prompt and Forgot PIN, tablet
        FrameExample("T18", "pin") { setPin(it, pinEnter()) },
        FrameExample("T18b", "pin") { setPin(it, PinState.Wait(seconds = 30)) },
        FrameExample("T18e", "pin") { setPin(it, pinEnter(wrong = true)) },
        FrameExample("T18c", "pin_new") { setPin(it, PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null)) },
        FrameExample("T18d", "pin_repeat") { setPin(it, PinState.ChooseNewPin(repeat = true, didNotMatch = false, message = null)) },
        FrameExample("T15", "pin_login") { setPin(it, PinState.ProveOwner("My provider", field(""), field(""), false, null, null)) },
        FrameExample("T15b", "pin_login") { setPin(it, PinState.ProveOwner("My provider", field("anna-tv", marked = true), field("example-password", marked = true), false, null,
            Message(R.string.pin_prove_wrong))) },
        FrameExample("T15c", "pin_login") { setPin(it, PinState.ProveOwner("My provider", field("anna-tv"), field("example-password"), false, null,
            Message(R.string.pin_prove_no_answer))) },
        // Live TV, tv
        FrameExample("01b", "live_topics") { setLive(it, live(chip = null, topics = menuTopics)) },
        FrameExample("02", "live_grid") { setLive(it, live()) },
        FrameExample("02b", "live_grid") { setLive(it, live(now = NOW + 1500)) },
        FrameExample("02c", "live_regions") { m -> setLive(m, live(scopes = listOf(ScopeCount(Scope.Country("DE"), 38), ScopeCount(Scope.Area("Arabic"), 12)))) },
        FrameExample("02d", "live_topics") { setLive(it, live(list = ChannelList.InTopic(DE, Topic.SPORTS),
            rows = favoriteRows.take(3), events = sportEvents, chips = listOf(Chip.OfSport(Sport.FOOTBALL), Chip.OfSport(Sport.HANDBALL), Chip.OfSport(Sport.DARTS)),
            playing = TitleId(204))) },
        FrameExample("02e", "live_grid") { setLive(it, live(list = ChannelList.InTopic(DE, Topic.SPORTS), rows = favoriteRows.take(2),
            events = sportEvents, chips = listOf(Chip.OfSport(Sport.FOOTBALL), Chip.OfSport(Sport.HANDBALL)), unnamed = UnnamedSlots(24, false, emptyList()))) },
        FrameExample("02f", "live_grid") { setLive(it, live(list = ChannelList.InTopic(DE, Topic.LOCAL),
            rows = listOf(
                row(card(401, 401, "Norda Freiburg", "NF"), prog(-20, 30, "Black Forest Trails", "Documentary"), state = "Baden-Württemberg"),
                row(card(402, 402, "Norda Stuttgart", "NS"), prog(-10, 30, "Regional Report", "News"), state = "Baden-Württemberg"),
                row(card(403, 403, "Brisa Munich", "BM"), prog(-15, 25, "City Desk", "News"), state = "Bavaria"),
                row(card(404, 404, "Alpen Vier", "AV"), prog(-5, 40, "Lake Stories", "Documentary"), hasGuide = false, state = null),
            ),
            chips = listOf(Chip.State(CountryState("DE-BW", "Baden-Württemberg")), Chip.State(CountryState("DE-BY", "Bavaria"))))) },
        FrameExample("02g", "live_list") { setLive(it, live(layout = LiveTvState.Layout.PLAIN_LIST, list = ChannelList.InTopic(DE, Topic.OTHER),
            rows = listOf(row(card(3101, 3101, "DE: BLAUWERK 7 HD", "BL", category = "DE | EXTRA"), prog(-20, 20, "Studio Visit", "Arts")),
                row(card(3102, 3102, "DE: Demo Plus", "DP", category = "DE | EXTRA"), prog(-20, 20, "Two painters", "Arts"))),
            chips = listOf(Chip.ProviderCategory("de-extra", "DE | EXTRA"), Chip.ProviderCategory("de-mix", "DE | MIX HD")))) },
        FrameExample("02h", "schedule") { it.scheduleModel.state.value = schedule },
        FrameExample("02i", "live_list") { setLive(it, live(layout = LiveTvState.Layout.PLAIN_LIST, list = ChannelList.InTopic(DE, Topic.ALWAYS_ON),
            rows = listOf(row(card(2204, 2204, "Harbor Cops 24/7", "HC", category = "Crime"), hasGuide = false),
                row(card(2201, 2201, "Three Doors Down 24/7", "3D", category = "Comedy"), hasGuide = false)),
            chips = listOf(Chip.Theme("Comedy"), Chip.Theme("Crime"), Chip.Theme("Kids"), Chip.Theme("Nature")))) },
        FrameExample("02j", "live_days") { setLive(it, live(days = DAYS)) },
        FrameExample("02l", "live_grid") { setLive(it, live(now = NOW + 10_200, tomorrow = true, guideAge = 1_797_000_000L,
            rows = favoriteRows.take(4), playing = TitleId(101))) },
        FrameExample("02m", "live_grid") { setLive(it, live(list = ChannelList.InTopic(DE, Topic.NEWS),
            chips = listOf(Chip.LocalNews), rows = favoriteRows.take(4))) },
        FrameExample("02n", "live_grid") { setLive(it, live(list = ChannelList.InTopic(DE, Topic.MOVIES),
            chips = listOf(Chip.AlwaysOn), rows = favoriteRows.take(4))) },
        FrameExample("02o", "live_row_menu") { setLive(it, live(focused = TitleId(118))) },
        FrameExample("02p", "live_move") { setLive(it, live(moving = Moving(savedEntry = 3, row = 2, count = 12))) },
        FrameExample("02q", "live_details") { setLive(it, live(focused = TitleId(101),
            details = prog(10, 40, "City Desk", "News", description = "What the city council decided today, and the traffic."),
            rows = favoriteRows)) },
        FrameExample("02r", "live_empty") { setLive(it, live(rows = emptyList(), status = ScreenStatus.STILL_LOADING_CATALOG, topics = emptyList())) },
        // Player, tv
        FrameExample("07", "player_info") { setPlayer(it, player()) },
        FrameExample("07b", "player_info") { setPlayer(it, player(nowNext = NowNext(null, null),
            state = PlayerState.Playing(channel(207, 207, "Arena Two", "A2"), streamFhd))) },
        FrameExample("07c", "player_channels") { setPlayer(it, player(panel = PlayerScreenState.Panel.CHANNELS)) },
        // A favorite whose HD listing plays.
        FrameExample("07d", "player_options") { setPlayer(it, player(panel = PlayerScreenState.Panel.OPTIONS,
            state = PlayerState.Playing(channel().let { one -> one.copy(card = one.card.copy(isFavorite = true)) }, streamHd))
            .copy(stream = streamFacts.copy(current = streamHd.listing))) },
        FrameExample("07e", "player_lists") { setPlayer(it, player(panel = PlayerScreenState.Panel.LISTS)) },
        FrameExample("08", "player_reconnecting") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Reconnecting(channel(), attempt = 1))) },
        FrameExample("08b", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.ChannelNotResponding, otherListing = streamHd))) },
        FrameExample("08c", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.AllConnectionsInUse(2), otherListing = null))) },
        FrameExample("08d", "player_locked") { setPlayer(it, player(infoVisible = false, state = PlayerState.Locked(channel()))) },
        FrameExample("18", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.ProviderUnreachable, otherListing = null))) },
        FrameExample("18b", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.AccountExpired(1_795_000_000L), otherListing = null))) },
        // Settings, tv
        FrameExample("17m", "settings_account") { setSettings(it, settings()) },
        FrameExample("17n", "settings_form") { setSettings(it, settings(form = accountForm())) },
        FrameExample("17o", "settings_regions") { setSettings(it, settings()) },
        FrameExample("17p", "settings_privacy") { setSettings(it, settings()) },
        FrameExample("17q", "settings_about") { setSettings(it, settings()) },
        FrameExample("17r", "settings_servers") { setSettings(it, settings()) },
        // Live TV, tablet
        FrameExample("T1", "live_grid") { setLive(it, live()) },
        FrameExample("P1", "live_grid") { setLive(it, live()) },
        FrameExample("T1b", "live_details") { setLive(it, live(focused = TitleId(101),
            details = prog(10, 40, "City Desk", "News", description = "What the city council decided today, and the traffic."))) },
        FrameExample("T1c", "live_row_menu") { setLive(it, live(focused = TitleId(118))) },
        FrameExample("T1d", "live_grid") { setLive(it, live(list = ChannelList.InTopic(DE, Topic.SPORTS), rows = favoriteRows.take(3),
            events = sportEvents, chips = listOf(Chip.OfSport(Sport.FOOTBALL), Chip.OfSport(Sport.HANDBALL)), playing = TitleId(204))) },
        FrameExample("T1e", "live_move") { setLive(it, live(moving = Moving(savedEntry = 3, row = 2, count = 6))) },
        FrameExample("T1f", "live_empty") { setLive(it, live(rows = emptyList(), status = ScreenStatus.STILL_LOADING_CATALOG, topics = emptyList())) },
        FrameExample("T1g", "live_regions") { m -> setLive(m, live(scopes = listOf(ScopeCount(Scope.Country("DE"), 38), ScopeCount(Scope.Area("Arabic"), 12)))) },
        FrameExample("T1h", "live_days") { setLive(it, live(days = DAYS)) },
        FrameExample("T1i", "live_grid") { setLive(it, live()) },
        FrameExample("P5", "live_grid") { setLive(it, live()) },
        FrameExample("P5b", "live_topics_open") { setLive(it, live()) },
        FrameExample("T19", "schedule") { it.scheduleModel.state.value = schedule },
        // Player, tablet
        FrameExample("T5", "player_info") { setPlayer(it, player()) },
        FrameExample("T5b", "player_info") { setPlayer(it, player(state = PlayerState.Playing(channel(101, 101, "Norda News", "NN"), streamFhd), showHint = true)) },
        FrameExample("T5c", "player_info") { setPlayer(it, player(state = PlayerState.Loading(channel(101, 101, "Norda News", "NN")), showHint = true)) },
        FrameExample("T6", "player_channels") { setPlayer(it, player(panel = PlayerScreenState.Panel.CHANNELS)) },
        FrameExample("T7", "player_options") { setPlayer(it, player(panel = PlayerScreenState.Panel.OPTIONS)) },
        FrameExample("T16", "player_reconnecting") { setPlayer(it, player(infoVisible = false, state = PlayerState.Reconnecting(channel(), attempt = 1))) },
        FrameExample("T16b", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.ChannelNotResponding, otherListing = streamHd))) },
        FrameExample("T16c", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.AllConnectionsInUse(2), otherListing = null))) },
        FrameExample("T16d", "player_locked") { setPlayer(it, player(infoVisible = false, state = PlayerState.Locked(channel()))) },
        FrameExample("T17", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.ProviderUnreachable, otherListing = null))) },
        FrameExample("T17b", "player_problem") { setPlayer(it, player(infoVisible = false,
            state = PlayerState.Stopped(channel(), StopCause.AccountExpired(1_795_000_000L), otherListing = null))) },
        // Settings, tablet
        FrameExample("T20", "settings_account") { setSettings(it, settings()) },
        FrameExample("T20b", "settings_form") { setSettings(it, settings(form = accountForm())) },
        FrameExample("T20c", "settings_regions") { setSettings(it, settings()) },
        FrameExample("T20d", "settings_privacy") { setSettings(it, settings()) },
        FrameExample("T20e", "settings_about") { setSettings(it, settings()) },
        FrameExample("T20f", "settings_servers") { setSettings(it, settings()) },
        FrameExample("P4", "settings_sections") { setSettings(it, settings()) },
        FrameExample("P4b", "settings_account") { setSettings(it, settings()) },
        FrameExample("P4c", "settings_form") { setSettings(it, settings(form = accountForm())) },
        FrameExample("P4d", "settings_regions") { setSettings(it, settings()) },
        FrameExample("P4e", "settings_privacy") { setSettings(it, settings()) },
        FrameExample("P4f", "settings_about") { setSettings(it, settings()) },
        FrameExample("P4g", "settings_servers") { setSettings(it, settings()) },
    )

    /** Every frame of the table, by its name. A name appears once. */
    val frames: Map<String, FrameExample> by lazy { allFrames().associateBy { it.name } }
}
