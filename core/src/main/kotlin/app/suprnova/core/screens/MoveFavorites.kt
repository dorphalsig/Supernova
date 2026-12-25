package app.suprnova.core.screens

/** Moves rows of the list Favorites. The rules follow with "Sorting favorites" in the build spec. Until then it does nothing. */
internal class MoveFavorites {
    /** Picks up the row of [savedEntry]. */
    fun start(savedEntry: Long) = Unit

    /** Moves the row in hand to [row], from 0 in the whole list. */
    fun moveTo(row: Int) = Unit

    /** Ends moving. With [save] the new order stays, otherwise the old one returns. */
    fun finish(save: Boolean) = Unit
}
