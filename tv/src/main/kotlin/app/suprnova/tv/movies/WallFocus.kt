package app.suprnova.tv.movies

import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.MoviesState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The keys of the two items of the grid above the posters. */
internal const val RAIL_KEY = "wall:continue"
internal const val HEADING_KEY = "wall:recent"

private const val NONE = -1L

private val DIRECTIONS = mapOf(
    Key.DirectionUp to View.FOCUS_UP, Key.DirectionDown to View.FOCUS_DOWN,
    Key.DirectionLeft to View.FOCUS_LEFT, Key.DirectionRight to View.FOCUS_RIGHT,
)

/** The parts of Movies that can have the focus: the button of the language, "Continue watching" and the wall. */
internal enum class Part { BUTTON, RAIL, WALL }

/** One place for the focus. [movie] is the movie of the card, and has no meaning for the button. */
internal data class Spot(val part: Part, val movie: Long = NONE)

/** What stays of [WallFocus] while the page of a movie lies over Movies: the part, and the last card in both parts with cards. */
internal class WallMemory(var part: Part = Part.RAIL, var onWall: Long = NONE, var onRail: Long = NONE, var railIndex: Int = 0) {
    companion object {
        val Saver = listSaver<WallMemory, Any>(
            save = { listOf(it.part.name, it.onWall, it.onRail, it.railIndex) },
            restore = { (part, onWall, onRail, index) -> WallMemory(Part.valueOf(part as String), onWall as Long, onRail as Long, index as Int) },
        )
    }
}

/**
 * Decides where the focus of Movies is.
 *
 * **The rule:** the page has one [goal], the place that has the focus or is about to get it. A key, Back, a choice and a new list
 * change only the goal, and each key counts from the goal, not from the card that has the focus at that moment. [move] alone gives the
 * focus to the goal. So it doesn't matter how far the page has scrolled when a key comes.
 *
 * | Who has the focus | Who may move it |
 * | --- | --- |
 * | The button, a card of "Continue watching" or of the wall | The keys and Back. A new list only if the card is gone or the language is another |
 * | The menu ([isAway]) | Nobody here. A new list changes the goal, and the focus goes there when the menu closes |
 * | Nobody, because the card with the focus is gone | The goal gets it with the new list |
 *
 * A press while the page moves changes the goal at once. Only a Down for which no row is loaded yet waits for the next page, and each
 * other key, Back, OK and the menu end that wait.
 *
 * The focus search of Compose is not used, because it finds wrong cards in a grid that scrolls: a card outside of the screen, also
 * the one with the focus, is laid out alone in the first column. The card to its right then lies below it (#328, #288).
 */
internal class WallFocus(
    private val memory: WallMemory, private val grid: LazyGridState, private val scope: CoroutineScope,
    private val sound: (Int) -> Unit, private val onMenu: () -> Unit,
) {
    // The lists as they are composed now.
    private var movies = emptyList<Long>()
    private var inProgress = emptyList<Long>()
    private var hasMore = false
    private var hasButton = false

    private val requesters = mutableMapOf<Spot, FocusRequester>()

    /** What has the focus, as Compose reports it. */
    private var focused: Spot? = null

    /** True from the opening of the menu until the focus is back. */
    var isAway by mutableStateOf(false)

    /** How many rows Down has still to go once they are loaded. */
    private var waitingDowns = 0

    private var isMoving = false
    private var moving: Job? = null

    val hasRail get() = inProgress.isNotEmpty()

    /** The items of the grid before the first poster. */
    val headers get() = if (hasRail) 2 else 1

    private val columns get() = grid.layoutInfo.maxSpan

    private val first get() = if (hasRail) Spot(Part.RAIL, inProgress.first()) else Spot(Part.WALL, movies.first())

    val isAtFirst get() = goal == first

    /** Where the focus is or goes. If that place is gone it is the card that took its place in "Continue watching", or the first card. */
    private var goal: Spot
        get() = when {
            memory.part == Part.BUTTON && hasButton -> Spot(Part.BUTTON)
            memory.part == Part.RAIL && hasRail -> railSpot()
            memory.part == Part.WALL && memory.onWall in movies -> Spot(Part.WALL, memory.onWall)
            // "Continue watching" is gone, so the focus goes to what is below it.
            else -> first
        }
        set(value) {
            memory.part = value.part
            when (value.part) {
                Part.BUTTON -> Unit
                Part.WALL -> memory.onWall = value.movie
                Part.RAIL -> {
                    memory.onRail = value.movie
                    memory.railIndex = inProgress.indexOf(value.movie)
                }
            }
        }

    private fun railSpot(): Spot {
        val index = inProgress.indexOf(memory.onRail).takeIf { it >= 0 } ?: memory.railIndex.coerceAtMost(inProgress.lastIndex)
        return Spot(Part.RAIL, inProgress[index])
    }

    private fun isThere(spot: Spot) = when (spot.part) {
        Part.BUTTON -> hasButton
        Part.RAIL -> spot.movie in inProgress
        Part.WALL -> spot.movie in movies
    }

    /** Goes on the element of [spot]. */
    fun requester(spot: Spot) = requesters.getOrPut(spot) { FocusRequester() }

    /** Notes the lists while they are composed, so that a key or a focus change from now on is seen with them. */
    fun compose(state: MoviesState) {
        // The first row has no further pages. They come with the movie list, which then sets [hasMore].
        movies = state.rows.firstOrNull()?.movies.orEmpty().map { it.movie.value }
        inProgress = state.continueWatching.map { it.card.movie.value }
        hasMore = false
        hasButton = hasLanguageButton(state)
    }

    /** The lists of [compose] are on the page. With [isOtherLanguage] the wall is another one and starts at its top. */
    fun onNewLists(isOtherLanguage: Boolean) {
        val isOtherWall = isOtherLanguage || memory.onWall != NONE && memory.onWall !in movies
        if (isOtherWall) {
            memory.onWall = NONE
            waitingDowns = 0
        }
        move(fromTop = isOtherWall)
    }

    /** A key on the page. True for the direction keys, which nothing else may handle. */
    fun onKey(event: KeyEvent): Boolean {
        val direction = DIRECTIONS[event.key]
        if (event.type == KeyEventType.KeyDown) {
            if (event.key != Key.DirectionDown) waitingDowns = 0
            // The page gets keys only while it has the focus.
            isAway = false
            if (direction != null) press(direction)
        }
        return direction != null
    }

    private fun press(direction: Int) {
        val from = goal
        val next = when (from.part) {
            Part.BUTTON -> if (direction == View.FOCUS_DOWN) { if (hasRail) railSpot() else topOfWall() } else null
            Part.RAIL -> fromRail(inProgress.indexOf(from.movie), direction)
            Part.WALL -> fromWall(movies.indexOf(from.movie), direction)
        }
        if (next != null) {
            goal = next
            sound(SoundEffectConstants.getContantForFocusDirection(direction))
            move()
        } else if (direction == View.FOCUS_LEFT) {
            openMenu()
        }
    }

    private fun fromRail(index: Int, direction: Int): Spot? = when (direction) {
        View.FOCUS_UP -> Spot(Part.BUTTON).takeIf { hasButton }
        View.FOCUS_DOWN -> topOfWall()
        View.FOCUS_LEFT -> inProgress.getOrNull(index - 1)?.let { Spot(Part.RAIL, it) }
        else -> inProgress.getOrNull(index + 1)?.let { Spot(Part.RAIL, it) }
    }

    private fun fromWall(index: Int, direction: Int): Spot? {
        val next = when (direction) {
            View.FOCUS_UP -> {
                if (index < columns) return if (hasRail) railSpot() else Spot(Part.BUTTON).takeIf { hasButton }
                index - columns
            }
            View.FOCUS_DOWN -> {
                // Those that wait go first.
                val below = if (waitingDowns == 0) below(index) else null
                if (below == null && hasMore) waitingDowns++
                below
            }
            View.FOCUS_LEFT -> (index - 1).takeIf { index % columns != 0 }
            else -> (index + 1).takeIf { it % columns != 0 }
        }
        return next?.let(movies::getOrNull)?.let { Spot(Part.WALL, it) }
    }

    /** One row down in the same column. A last row that is shorter takes its last card. Null: no such row is loaded. */
    private fun below(index: Int): Int? = when {
        index + columns <= movies.lastIndex -> index + columns
        hasMore || index / columns == movies.lastIndex / columns -> null
        else -> movies.lastIndex
    }

    /** From above, the wall is entered in its first row, at the card that was left there. */
    private fun topOfWall() = Spot(Part.WALL, movies.take(columns).let { row -> memory.onWall.takeIf { it in row } ?: row.first() })

    /** Left from the first column, from the button and from the text in the place of the posters. */
    fun openMenu() {
        leave()
        onMenu()
    }

    private fun leave() {
        isAway = true
        waitingDowns = 0
        stop()
    }

    /** OK on [spot]. Returns what is chosen: while the focus is on its way that is the goal, because the owner saw it coming. */
    fun choose(spot: Spot): Spot {
        val chosen = if (isMoving) goal else spot
        waitingDowns = 0
        stop()
        goal = chosen
        return chosen
    }

    fun toFirst() {
        memory.onWall = NONE
        waitingDowns = 0
        goal = first
        isAway = false
        move(fromTop = true)
    }

    fun toButton() {
        goal = Spot(Part.BUTTON)
        isAway = false
        move()
    }

    /** The app is left. */
    fun forgetDowns() {
        waitingDowns = 0
    }

    /**
     * The focus is on [spot]. If [move] didn't send it, a service such as TalkBack did, and it counts. But when the page had no focus
     * before, Android chose the element by itself, because the card with the focus is gone or the menu closed.
     */
    fun onFocused(spot: Spot) {
        val hadFocus = focused != null
        focused = spot
        if (!isMoving && hadFocus) goal = spot
    }

    /** The page as a whole got or lost the focus. */
    fun onPageFocus(hasFocus: Boolean) {
        if (!hasFocus) {
            // The element is still there, so something else took the focus from it.
            if (focused?.let(::isThere) == true) leave()
            focused = null
        } else if (isAway) {
            // Android may give the focus to the page while the menu opens. The menu has it one frame later.
            scope.launch {
                withFrameNanos {}
                if (!isAway || focused == null) return@launch
                isAway = false
                move()
            }
        }
    }

    private fun stop() {
        moving?.cancel()
        isMoving = false
    }

    /** Gives the focus to the [goal], and scrolls there first if it is not on the screen. A new call replaces the one before. */
    private fun move(fromTop: Boolean = false) {
        moving?.cancel()
        isMoving = true
        // At once, so that the focus is there before the next key if its card is.
        moving = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            snapshotFlow { grid.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
            if (fromTop) grid.scrollToItem(0)
            while (!isAway && !arrive()) withFrameNanos {}
            isMoving = false
        }
    }

    /** One try of [move]. False if the element is not composed yet. */
    private suspend fun arrive(): Boolean {
        val before = goalAfterWait().first
        if (!isShown(before)) grid.scrollToItem(scrollPlace(before))
        // Read again, because a key may have come while the page scrolled. Nothing can come between here and the end.
        val (spot, stillWaiting) = goalAfterWait()
        if (!isShown(spot)) return false
        if (focused != spot) requester(spot).requestFocus()
        if (focused != spot) return false
        goal = spot
        waitingDowns = if (hasMore) stillWaiting else 0
        return true
    }

    /** The goal with the rows that have been loaded for the waiting presses, and how many of these are left. */
    private fun goalAfterWait(): Pair<Spot, Int> {
        val goal = goal
        if (goal.part != Part.WALL) return goal to 0
        var index = movies.indexOf(goal.movie)
        var left = waitingDowns
        while (left > 0) {
            index = below(index) ?: break
            left--
        }
        return Spot(Part.WALL, movies[index]) to left
    }

    /** The item that has to be at the top so that the whole card of [spot] shows: the row above it, or the top of the page. */
    private fun scrollPlace(spot: Spot): Int {
        // A movie of "Continue watching" stands on the wall too, so its place there says nothing.
        val above = if (spot.part == Part.WALL) movies.indexOf(spot.movie) - columns else -1
        return if (above < 0) 0 else above + headers
    }

    private fun isShown(spot: Spot) = when (spot.part) {
        Part.BUTTON -> true
        // With its title, which stands at the top of the page.
        Part.RAIL -> !grid.canScrollBackward && isShown(RAIL_KEY)
        Part.WALL -> isShown(spot.movie)
    }

    private fun isShown(key: Any) = grid.layoutInfo.visibleItemsInfo.any { it.key == key }
}

/** Whether the button of the language shows. */
internal fun hasLanguageButton(state: MoviesState) = state.content == MoviesState.Content.MOVIES && state.languages.size >= 2

internal fun railSpot(movie: MovieId) = Spot(Part.RAIL, movie.value)

internal fun wallSpot(movie: MovieId) = Spot(Part.WALL, movie.value)
