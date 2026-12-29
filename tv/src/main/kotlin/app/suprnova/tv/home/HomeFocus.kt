package app.suprnova.tv.home

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester

/** What stands on Home that can hold the focus: the rows with the keys of their cards, and the progress place. */
internal data class HomeParts(val rows: List<RowKeys>, val hasProgress: Boolean)

/** The row with the tag [tag] and the keys of its cards, from left to right. */
internal data class RowKeys(val tag: String, val keys: List<String>)

/** The place of a card. */
internal data class CardPlace(val row: String, val key: String)

/**
 * Where the focus is on Home. A row or a card that comes, goes or moves can take the focus away, and Home is composed again
 * after the player and the movie page. So the place is remembered, and [restore] gives the focus back to it.
 */
internal class HomeFocus(
    private val rowState: MutableState<String?>,
    private val keyState: MutableState<String?>,
    private val progressState: MutableState<Boolean>,
) {
    /** For the card at [card] of the parts on the screen. */
    val card = FocusRequester()
    val cardInView = BringIntoViewRequester()
    val progress = FocusRequester()

    /** Holds the focus while there is nothing to choose, so that Left still opens the menu. */
    val holder = FocusRequester()

    /** Whether the focus is on Home. */
    var hasFocus by mutableStateOf(false)

    /** True from the opening of the side menu until the focus is back: rows that change meanwhile must not take it from the menu. */
    var menuAsked = false

    /** The parts that are composed, and those that had their focus back. While they differ, a focus change is not the user's. */
    var composed: HomeParts? = null
    private var settled: HomeParts? = null

    private val isUsers get() = !menuAsked && settled == composed

    /** The card that was left, or the first of its row if it is gone, or the first of all if the row is gone. */
    fun cardPlace(parts: HomeParts): CardPlace? {
        val row = parts.rows.firstOrNull { it.tag == rowState.value } ?: parts.rows.firstOrNull() ?: return null
        val key = keyState.value?.takeIf { row.tag == rowState.value && it in row.keys } ?: row.keys.first()
        return CardPlace(row.tag, key)
    }

    fun onCardFocused(place: CardPlace) {
        if (isUsers) remember(place)
    }

    fun onProgressFocused() {
        if (isUsers) progressState.value = true
    }

    private fun remember(place: CardPlace) {
        rowState.value = place.row
        keyState.value = place.key
        progressState.value = false
    }

    /** Gives the focus to the place that was left. Call it once [parts] are on the screen. */
    suspend fun restore(parts: HomeParts) {
        val place = cardPlace(parts)
        if (parts.hasProgress && (progressState.value || place == null)) {
            progress.requestFocus()
            progressState.value = true
        } else if (place != null) {
            card.requestFocus()
            remember(place)
            // The focus may have stayed while the card moved.
            cardInView.bringIntoView()
        } else {
            holder.requestFocus()
        }
        settled = parts
        menuAsked = false
    }
}
