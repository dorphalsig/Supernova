package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.hosts.HostList
import app.suprnova.core.profiles.Gate
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.CoroutineScope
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
 * The logic of the loading screen: the state of each part of the catalog, when Live TV can start, and the notice about
 * pictures.
 *
 * @param background outlives this screen, so that the seen notice is saved after the screen is left
 */
class RealLoadingViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val live: LiveStore,
    private val sync: SyncQueue,
    private val hosts: HostList,
    private val background: CoroutineScope,
) : ViewModel(), LoadingViewModel {
    private val shown = MutableStateFlow(LoadingState(emptyMap(), canStart = false, pictureHosts = emptyList(), waitsForPlayback = false))
    override val state: StateFlow<LoadingState> get() = shown

    private var account: AccountId? = null

    init {
        viewModelScope.launch {
            sync.status.collect { status ->
                val waits = PartState.WaitingForPlayback in status.parts.values
                shown.update { it.copy(parts = status.parts, waitsForPlayback = waits) }
            }
        }
        viewModelScope.launch {
            combine(hosts.pictureNoticeNeeded, hosts.pictureHosts) { needed, names -> if (needed == true) names else emptyList() }
                .collect { names -> shown.update { it.copy(pictureHosts = names) } }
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
        val movies = sync.status.map { hasMovies(it.parts[CatalogPart.MOVIES]) }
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

    /** A list that is done may be empty, so only a count says that there is a movie. */
    private fun hasMovies(state: PartState?) = state is PartState.Loading && state.stored > 0

    override fun retry(part: CatalogPart) {
        account?.let { sync.retry(it, part) }
    }

    override fun startLiveTv() {
        background.launch { hosts.pictureNoticeSeen() }
    }
}
