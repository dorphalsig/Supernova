package app.suprnova.core.parts

import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Sport
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.CountryInUse
import app.suprnova.core.storage.EventRow
import app.suprnova.core.storage.FavoriteMove
import app.suprnova.core.storage.GridPage
import app.suprnova.core.storage.ListFacts
import app.suprnova.core.storage.ListPlace
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PageKey
import app.suprnova.core.storage.PageRequest
import app.suprnova.core.storage.PictureFacts
import app.suprnova.core.storage.PictureStore
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.ProgramStore
import app.suprnova.core.storage.Schedule
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.SortBasis
import app.suprnova.core.storage.TitleStore
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.storage.UserStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class FakeLiveStore(val calls: Calls = Calls()) : LiveStore {
    override fun scopes(filter: Filter, account: AccountId): Flow<List<ScopeCount>> = calls.answer("scopes", filter, account)
    override fun topics(filter: Filter, account: AccountId, scopes: List<Scope>): Flow<List<TopicRow>> =
        calls.answer("topics", filter, account, scopes)
    override suspend fun facts(filter: Filter, account: AccountId, list: ChannelList, now: Long): ListFacts =
        calls.answer("facts", filter, account, list, now)
    override suspend fun page(filter: Filter, request: PageRequest): GridPage = calls.answer("page", filter, request)
    override suspend fun find(filter: Filter, request: PageRequest, title: TitleId): ListPlace? = calls.answer("find", filter, request, title)
    override suspend fun chips(filter: Filter, account: AccountId, scopes: List<Scope>, topic: Topic?, now: Long): List<Chip> =
        calls.answer("chips", filter, account, scopes, topic, now)
    override suspend fun channelToPlay(filter: Filter, title: TitleId, now: Long): PlayableChannel? = calls.answer("channelToPlay", filter, title, now)
    override suspend fun channelByNumber(filter: Filter, account: AccountId, number: Int): TitleId? =
        calls.answer("channelByNumber", filter, account, number)
    override suspend fun neighbor(filter: Filter, account: AccountId, list: OpenList, now: Long, from: TitleId, step: Int): TitleId? =
        calls.answer("neighbor", filter, account, list, now, from, step)
    override val changes: Flow<Unit> get() = calls.answer("changes")
}

class FakePictureStore(val calls: Calls = Calls()) : PictureStore {
    override suspend fun facts(address: String): PictureFacts? = calls.answer("facts", address)
    override suspend fun failed(address: String, at: Long): Written<Unit> = calls.answer("failed", address, at)
    override suspend fun saveDarkPlate(address: String, dark: Boolean): Written<Unit> = calls.answer("saveDarkPlate", address, dark)
}

class FakeProgramStore(val calls: Calls = Calls()) : ProgramStore {
    override suspend fun events(filter: Filter, account: AccountId, scopes: List<Scope>, now: Long, sport: Sport?): List<EventRow> =
        calls.answer("events", filter, account, scopes, now, sport)
    override suspend fun schedule(filter: Filter, title: TitleId, from: Long): Schedule = calls.answer("schedule", filter, title, from)
    override suspend fun nowAndNext(filter: Filter, title: TitleId, now: Long): NowNext = calls.answer("nowAndNext", filter, title, now)
}

class FakeSettings(val calls: Calls = Calls()) : Settings {
    override fun flag(name: SettingName): StateFlow<Boolean> = calls.answer("flag", name)
    override suspend fun set(name: SettingName, value: String): Written<Unit> = calls.answer("set", name, value)
    override suspend fun get(name: SettingName): String? = calls.answer("get", name)
}

class FakeTitleStore(val calls: Calls = Calls()) : TitleStore {
    override suspend fun rawChannels(account: AccountId): List<RawChannel> = calls.answer("rawChannels", account)
    override suspend fun seriesTitles(account: AccountId): List<SeriesTitle> = calls.answer("seriesTitles", account)
    override suspend fun sortingDue(account: AccountId, basis: SortBasis): Boolean = calls.answer("sortingDue", account, basis)
    override suspend fun saveChannels(
        account: AccountId, basis: SortBasis, sorted: List<SortedChannel>, titles: List<ChannelTitle>,
    ): Written<Unit> = calls.answer("saveChannels", account, basis, sorted, titles)
}

class FakeUserStore(val calls: Calls = Calls()) : UserStore {
    override suspend fun createOwner(): Written<ProfileId> = calls.answer("createOwner")
    override suspend fun addFavorite(profile: ProfileId, title: TitleId): Written<Unit> = calls.answer("addFavorite", profile, title)
    override suspend fun removeFavorite(profile: ProfileId, title: TitleId): Written<Unit> = calls.answer("removeFavorite", profile, title)
    override suspend fun moveFavorites(profile: ProfileId, moves: List<FavoriteMove>): Written<Unit> = calls.answer("moveFavorites", profile, moves)
    override suspend fun removeGoneFavorite(profile: ProfileId, savedEntry: Long): Written<Unit> =
        calls.answer("removeGoneFavorite", profile, savedEntry)
    override suspend fun watched(profile: ProfileId, title: TitleId, at: Long): Written<Unit> = calls.answer("watched", profile, title, at)
    override fun profile(id: ProfileId): Flow<Profile> = calls.answer("profile", id)
    override suspend fun saveScopes(profile: ProfileId, scopes: List<Scope>): Written<Unit> = calls.answer("saveScopes", profile, scopes)
    override suspend fun saveLastScope(profile: ProfileId, scope: String): Written<Unit> = calls.answer("saveLastScope", profile, scope)
    override suspend fun saveMovieLanguage(profile: ProfileId, language: String): Written<Unit> =
        calls.answer("saveMovieLanguage", profile, language)
    override suspend fun savePlayerLanguages(profile: ProfileId, audio: String?, subtitles: String?): Written<Unit> =
        calls.answer("savePlayerLanguages", profile, audio, subtitles)
    override suspend fun countriesInUse(): List<CountryInUse> = calls.answer("countriesInUse")
}

/** The owner's profile with the languages that the player keeps. */
fun profileWithLanguages(audio: String? = null, subtitles: String? = null) =
    Profile(ProfileId(1), ProfileType.OWNER, "", 0, false, null, null, null, audio, subtitles, null, emptyList())
