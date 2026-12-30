package app.suprnova.core.screens

import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** The logic of Home, for TV and tablet. */
interface HomeViewModel {
    val state: StateFlow<HomeState>

    /** The screen goes to full-screen video. After [watch]. */
    val playerOpens: SharedFlow<Unit>

    /** Reads all rows again. Called each time Home comes to the front. The rows that show stay until the new ones are there. */
    fun open()

    /** Plays the channel. [list] is the row that it stands in, so channel up and down go through that row's list. */
    fun watch(title: TitleId, list: ChannelList)
}

/**
 * What Home shows. A row that is empty does not show. [continueWatching] has the movie watched last first. [topics] has rows only while [recent] and [favorites] are empty, and each
 * is a [ChannelList.InTopic] with its number of channels. [profile] is the one of the rows, for the lists of [watch].
 *
 * With [Content.NONE] there is nothing to show: [progress] then tells apart "still loading" from "the provider has nothing".
 */
data class HomeState(
    val content: Content, val continueWatching: List<MovieInProgress>, val recent: List<ChannelCard>, val favorites: List<ChannelCard>, val topics: List<TopicRow>,
    val movies: List<MovieCard>, val profile: ProfileId?, val progress: HomeProgress?,
) {
    enum class Content { READING, ROWS, NONE }   // READING: only the title and the menu show
}

/** The one part that the progress place names, while a list was never read to its end. */
data class HomeProgress(val part: CatalogPart, val state: PartState)
