package app.suprnova.core.parts

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.common.ProfileId
import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.MovieAlphaKey
import app.suprnova.core.storage.MovieAlphaRows
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.StoredDetails
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.storage.MovieRows
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.core.storage.MovieKey
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.guide.ChannelForGuide
import app.suprnova.core.guide.Choice
import app.suprnova.core.profiles.Pass
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.Cleanup
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.GuideChoiceStore
import app.suprnova.core.storage.GuideRefresh
import app.suprnova.core.storage.GuideStore
import app.suprnova.core.storage.HostStore
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.ListState
import app.suprnova.core.storage.SaveCount
import app.suprnova.core.storage.StoredCandidate
import app.suprnova.core.storage.StoredHost
import app.suprnova.core.storage.StoredProgram
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

class FakeMovieStore(val calls: Calls = Calls()) : MovieStore {
    override suspend fun newest(filter: Filter, account: AccountId, language: String?, after: MovieKey?, limit: Int): MovieRows =
        calls.answer("newest", filter, account, language, after, limit)
    override suspend fun alphabetical(filter: Filter, account: AccountId, language: String?, after: MovieAlphaKey?, limit: Int): MovieAlphaRows =
        calls.answer("alphabetical", filter, account, language, after, limit)
    override suspend fun languages(filter: Filter, account: AccountId): List<String> = calls.answer("languages", filter, account)
    override suspend fun movie(filter: Filter, movie: MovieId): MovieCard? = calls.answer("movie", filter, movie)
    override suspend fun movieToPlay(filter: Filter, movie: MovieId): PlayableMovie? = calls.answer("movieToPlay", filter, movie)
}

class FakeDetailsStore(val calls: Calls = Calls()) : DetailsStore {
    override suspend fun details(movie: MovieId): StoredDetails? = calls.answer("details", movie)
    override suspend fun saveDetails(movie: MovieId, details: MovieDetails, at: Long): Written<Unit> =
        calls.answer("saveDetails", movie, details, at)
}

class FakeHistoryStore(val calls: Calls = Calls()) : HistoryStore {
    override suspend fun savePlace(profile: ProfileId, movie: MovieId, place: Place, at: Long): Written<Unit> =
        calls.answer("savePlace", profile, movie, place, at)
    override suspend fun place(profile: ProfileId, movie: MovieId): Place? = calls.answer("place", profile, movie)
    override fun continueWatching(filter: Filter, account: AccountId): Flow<List<MovieInProgress>> =
        calls.answer("continueWatching", filter, account)
}

class FakeAccountStore(val calls: Calls = Calls()) : AccountStore {
    override suspend fun create(name: String, addresses: List<String>, worked: ServerNumber, facts: AccountFacts): Written<AccountId> =
        calls.answer("create", name, addresses, worked, facts)
    override suspend fun delete(account: AccountId): Written<Unit> = calls.answer("delete", account)
    override suspend fun deleteUnfinished() = calls.done("deleteUnfinished")
    override fun account(id: AccountId): Flow<Account?> = calls.answer("account", id)
    override suspend fun saveFacts(account: AccountId, status: AccountStatus, facts: AccountFacts?): Written<Unit> =
        calls.answer("saveFacts", account, status, facts)
    override suspend fun saveCatalogCounts(account: AccountId, on: Boolean): Written<Unit> = calls.answer("saveCatalogCounts", account, on)
    override suspend fun saveServers(pass: Pass, account: AccountId, addresses: List<String>): Written<Boolean> =
        calls.answer("saveServers", pass, account, addresses)
    override suspend fun lastWorked(account: AccountId): ServerNumber? = calls.answer("lastWorked", account)
    override suspend fun saveWorked(account: AccountId, server: ServerNumber): Written<Unit> = calls.answer("saveWorked", account, server)
}

class FakeCatalogStore(val calls: Calls = Calls()) : CatalogStore {
    override suspend fun saveCategories(account: AccountId, type: ListType, categories: List<CategoryEntry>): Written<Unit> =
        calls.answer("saveCategories", account, type, categories)
    override suspend fun saveEntries(account: AccountId, type: ListType, batch: List<ProviderEntry>): Written<SaveCount> =
        calls.answer("saveEntries", account, type, batch)
    override suspend fun finishRead(account: AccountId, type: ListType, category: String?, ids: LongArray): Written<Int> =
        calls.answer("finishRead", account, type, category, ids)
    override suspend fun listState(account: AccountId, type: ListType): ListState = calls.answer("listState", account, type)
    override suspend fun saveListState(account: AccountId, type: ListType, state: ListState): Written<Unit> =
        calls.answer("saveListState", account, type, state)
    override suspend fun categoryToCheck(account: AccountId, type: ListType, ids: LongArray): String? =
        calls.answer("categoryToCheck", account, type, ids)
    override suspend fun categories(account: AccountId, type: ListType): List<CategoryEntry> = calls.answer("categories", account, type)
    override suspend fun counts(account: AccountId): Map<ListType, Int> = calls.answer("counts", account)
}

class FakeCleanup(val calls: Calls = Calls()) : Cleanup {
    override suspend fun weekly(): Written<Unit> = calls.answer("weekly")
    override suspend fun freeSpace(): Boolean = calls.answer("freeSpace")
}

class FakeGuideChoiceStore(val calls: Calls = Calls()) : GuideChoiceStore {
    override suspend fun channelsForGuide(account: AccountId): List<ChannelForGuide> = calls.answer("channelsForGuide", account)
    override suspend fun saveCandidates(refresh: GuideRefresh, titles: Set<TitleId>, candidates: Map<TitleId, StoredCandidate>): Written<Unit> =
        calls.answer("saveCandidates", refresh, titles, candidates)
    override suspend fun candidates(account: AccountId): Map<TitleId, List<StoredCandidate>> = calls.answer("candidates", account)
    override suspend fun choices(account: AccountId): Map<TitleId, Choice> = calls.answer("choices", account)
    override suspend fun saveChoices(account: AccountId, choices: Map<TitleId, Choice>): Written<Unit> = calls.answer("saveChoices", account, choices)
    override suspend fun filesInUse(account: AccountId): Set<String> = calls.answer("filesInUse", account)
    override val changed: SharedFlow<Set<TitleId>> get() = calls.answer("changed")
}

class FakeGuideStore(val calls: Calls = Calls()) : GuideStore {
    override suspend fun beginRefresh(key: String, account: AccountId?): Written<GuideRefresh> = calls.answer("beginRefresh", key, account)
    override suspend fun saveGuideChannels(refresh: GuideRefresh, channels: List<GuideNames>): Written<Map<String, GuideChannelId>> =
        calls.answer("saveGuideChannels", refresh, channels)
    override suspend fun saveShifts(refresh: GuideRefresh, minutes: Map<GuideChannelId, Int?>): Written<Unit> =
        calls.answer("saveShifts", refresh, minutes)
    override suspend fun savePrograms(refresh: GuideRefresh, batch: List<StoredProgram>): Written<Unit> =
        calls.answer("savePrograms", refresh, batch)
    override suspend fun finishRefresh(refresh: GuideRefresh): Written<Unit> = calls.answer("finishRefresh", refresh)
    override suspend fun programs(channel: GuideChannelId, from: Long, to: Long): List<GuideEntry> = calls.answer("programs", channel, from, to)
    override suspend fun hasPrograms(key: String): Boolean = calls.answer("hasPrograms", key)
    override suspend fun publicFiles(): List<String> = calls.answer("publicFiles")
    override suspend fun deleteFile(key: String): Written<Unit> = calls.answer("deleteFile", key)
}

class FakeHostStore(val calls: Calls = Calls()) : HostStore {
    override fun hosts(account: AccountId): Flow<List<StoredHost>> = calls.answer("hosts", account)
    override suspend fun met(account: AccountId, host: String, purpose: HostPurpose): Written<Unit> = calls.answer("met", account, host, purpose)
}

class FakeJobStore(val calls: Calls = Calls()) : JobStore {
    override fun jobs(account: AccountId): Flow<List<JobState>> = calls.answer("jobs", account)
    override suspend fun tried(step: DueStep): Written<Unit> = calls.answer("tried", step)
    override suspend fun finished(step: DueStep): Written<Unit> = calls.answer("finished", step)
    override suspend fun failed(step: DueStep, problem: SyncProblem): Written<Unit> = calls.answer("failed", step, problem)
}
