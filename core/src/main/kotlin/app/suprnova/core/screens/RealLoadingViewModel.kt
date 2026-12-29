package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.profiles.Gate
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The logic of the loading screen: the state of each part of the catalog, and when Live TV can start.
 */
class RealLoadingViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val live: LiveStore,
    private val sync: SyncQueue,
    private val catalog: CatalogStore,
) : ViewModel(), LoadingViewModel {
    private val shown = MutableStateFlow(LoadingState(emptyMap(), canStart = false, waitsForPlayback = false))
    override val state: StateFlow<LoadingState> get() = shown

    private var account: AccountId? = null

    init {
        viewModelScope.launch {
            sync.status.collect { status ->
                val waits = PartState.WaitingForPlayback in status.parts.values
                shown.update { it.copy(parts = status.parts, waitsForPlayback = waits) }
            }
        }
        viewModelScope.launch { followContent() }
    }

    /** Live TV can start as soon as sorted channels are stored, whatever happens to the load. Movies need no sorting. */
    private suspend fun followContent() {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        val id = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
        if (profile == null || id == null) {
            log.error("The loading screen has no account or no profile")
            return
        }
        account = id
        val channels = live.topics(gate.filter(profile), id, listOf(Scope.Everything)).map { rows -> rows.any { it.channels > 0 } }
        val movies = sync.status.map { it.parts[CatalogPart.MOVIES] }.distinctUntilChanged().map { hasMovies(id, it) }
        // What was there before this screen stands is no news: the user came here to see the progress.
        var before: Ready? = null
        combine(channels, movies, ::Ready).distinctUntilChanged().collect { now ->
            val first = before ?: now.also { before = it }
            val opens = when {
                first.channels -> null
                now.channels -> CatalogPart.CHANNELS
                now.movies && !first.movies -> CatalogPart.MOVIES
                else -> null
            }
            shown.update { it.copy(canStart = now.channels, opens = it.opens ?: opens) }
        }
    }

    private data class Ready(val channels: Boolean, val movies: Boolean)

    /** A list that is done may be empty. A short one can be done before any progress was seen. */
    private suspend fun hasMovies(account: AccountId, state: PartState?) = when (state) {
        is PartState.Loading -> state.stored > 0
        PartState.Done -> (catalog.counts(account)[ListType.MOVIE] ?: 0) > 0
        else -> false
    }

    override fun retry(part: CatalogPart) {
        account?.let { sync.retry(it, part) }
    }
}
