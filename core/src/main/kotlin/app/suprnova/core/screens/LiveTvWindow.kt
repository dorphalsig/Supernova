package app.suprnova.core.screens

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Tunables
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.GridPage
import app.suprnova.core.storage.GridRow
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PageKey
import app.suprnova.core.storage.PageRequest
import java.util.concurrent.TimeUnit

/** So many rows show above the channel at which a list opens. */
private const val ROWS_ABOVE = 10

/** At most 90 rows stay in memory. */
private const val PAGES_IN_MEMORY = 3

private val HALF_HOUR = TimeUnit.MINUTES.toSeconds(30)

/**
 * The part of a list that is in memory. It consists of whole pages, because only a page has the keys of its neighbors.
 *
 * @param request the request of the first page of the list. All pages have its times
 * @param firstRow place of the first row in the whole list, from 0
 */
internal class ListWindow(val request: PageRequest, val pages: List<GridPage>, val firstRow: Int) {
    val rows: List<GridRow> = pages.flatMap { it.rows }

    operator fun contains(title: TitleId): Boolean = rows.any { it.channel.title == title }

    /** The row of [title], or the closest one below it, then above it, that [newer] still has. */
    fun closest(title: TitleId, newer: ListWindow): TitleId? {
        val titles = rows.map { it.channel.title }
        val at = titles.indexOf(title)
        if (at < 0) return title
        return (titles.drop(at) + titles.take(at).asReversed()).firstOrNull { it in newer } ?: newer.rows.firstOrNull()?.channel?.title
    }
}

/** Reads the [ListWindow] of a list and moves it. */
internal class ListWindows(
    private val live: LiveStore, private val filter: Filter, private val account: AccountId, private val now: () -> Long,
) {
    /** Opens [list] at [title], or at its beginning if the list does not have this channel. */
    suspend fun open(list: OpenList, title: TitleId?): ListWindow {
        val request = request(list)
        return title?.let { around(request, it) } ?: read(request, after = null, firstRow = 0)
    }

    /** Adds the next page at one end and drops the farthest one at the other. Null at the end of the list. */
    suspend fun more(window: ListWindow, forward: Boolean): ListWindow? {
        if (forward) {
            val key = window.pages.last().next ?: return null
            val pages = window.pages + live.page(filter, window.request.copy(after = key))
            val dropped = pages.dropLast(PAGES_IN_MEMORY)
            return ListWindow(window.request, pages.drop(dropped.size), window.firstRow + dropped.sumOf { it.rows.size })
        }
        val key = window.pages.first().previous ?: return null
        val page = live.page(filter, window.request.copy(after = key, backward = true))
        return ListWindow(window.request, (listOf(page) + window.pages).take(PAGES_IN_MEMORY), window.firstRow - page.rows.size)
    }

    /**
     * Reads the window again after a change in the database. It begins at the same channel, so nothing moves on the screen.
     * If [focused] was in it and is now somewhere else in the list, the window moves there.
     */
    suspend fun again(window: ListWindow, focused: TitleId?): ListWindow {
        val request = request(window.request.list)
        val isAtTop = window.pages.first().previous == null
        val place = if (isAtTop) null else live.find(filter, request, window.rows.first().channel.title)
        if (!isAtTop && place == null) return open(request.list, focused)
        val newer = read(request, place?.before, place?.row ?: 0, window.pages.size)
        val isLost = focused != null && focused in window && focused !in newer
        return if (isLost) around(request, focused) ?: newer else newer
    }

    /** The window that begins [ROWS_ABOVE] rows before [title]. Null if the list does not have this channel. */
    suspend fun around(request: PageRequest, title: TitleId): ListWindow? {
        val place = live.find(filter, request, title) ?: return null
        if (place.row <= ROWS_ABOVE) return read(request, after = null, firstRow = 0)
        // The store gives the key of the row directly before a channel. So the first channel of the window comes first:
        // the page before that key ends two rows before the title.
        val above = live.page(filter, request.copy(after = place.before, backward = true)).rows
        val first = above.getOrNull(above.size - (ROWS_ABOVE - 1))?.let { live.find(filter, request, it.channel.title) } ?: place
        return read(request, first.before, first.row)
    }

    private suspend fun read(request: PageRequest, after: PageKey?, firstRow: Int, count: Int = 1): ListWindow {
        val pages = mutableListOf(live.page(filter, request.copy(after = after)))
        while (pages.size < count) {
            val key = pages.last().next ?: break
            pages += live.page(filter, request.copy(after = key))
        }
        return ListWindow(request, pages, firstRow)
    }

    private fun request(list: OpenList): PageRequest {
        val time = now()
        val from = time - time % HALF_HOUR
        return PageRequest(account, list, after = null, from, to = from + TimeUnit.HOURS.toSeconds(Tunables.PAGE_HOURS.toLong()), now = time)
    }
}
