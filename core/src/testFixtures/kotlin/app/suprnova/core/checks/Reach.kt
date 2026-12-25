package app.suprnova.core.checks

private val DIRECTIONS = listOf("key_right", "key_down", "key_left", "key_up")

/**
 * Walks a TV screen with the four direction keys, from its first focus, and finds the parts with an action that never get the focus.
 *
 * It tries every direction on every part that it has reached. [screen] is the one whose parts count: an open panel or menu is a screen of
 * its own, and beside the grid the topics have their own state. [drawAgain] brings the first state back if a key leads to another screen.
 */
internal class ReachWalk(private val hand: Hand, private val screen: String, private val drawAgain: () -> Unit) {
    private val shown = screens()

    /** What is wrong, with the name of each part that the remote does not reach. */
    fun faults(): List<String> {
        val wanted = partsToReach()
        if (wanted.isEmpty()) return emptyList()
        val first = here() ?: return listOf("nothing has the focus at first, so the remote reaches none of ${wanted.map { "`$it`" }}")
        val reached = mutableSetOf(first)
        val open = ArrayDeque(listOf(first))
        while (open.isNotEmpty() && !reached.containsAll(wanted)) {
            val from = open.removeFirst()
            for (direction in DIRECTIONS) {
                if (!goTo(from)) break
                val next = press(direction) ?: continue
                if (reached.add(next)) open += next
            }
        }
        return (wanted - reached).map { "the direction keys never reach `$it`" }
    }

    /** The parts of the screen that a row of `actions.csv` chooses or holds. */
    private fun partsToReach(): Set<String> {
        val kinds = ScreenTables.actions.filter { it.device == hand.device.column && it.screen == screen && it.part.isNotEmpty() }.map { kindOf(it.part) }.toSet()
        return hand.all().filter { node -> node.hasAction && !hand.isBehind(node) && node.above.firstNotNullOfOrNull { it.screenName } == screen }
            .mapNotNull { it.partOfAction()?.partName }.filter { kindOf(it) in kinds }.toSet()
    }

    /** The part with the focus after the key, or null if there is none or the key led to another screen. */
    private fun press(direction: String): String? {
        hand.key(direction)
        hand.compose.waitForIdle()
        if (screens() == shown) return here()
        drawAgain()
        if (screens() != shown) throw NotPossible("$direction leads to ${screens()}, and drawing the state again does not bring $shown back")
        return null
    }

    /** Back to a part that the keys have reached before. False if it is gone, for example scrolled away. */
    private fun goTo(part: String): Boolean {
        if (here() == part) return true
        return try {
            hand.focus(part)
            true
        } catch (_: NotPossible) {
            false
        }
    }

    // An element without a name can stand on the way to the next part.
    private fun here(): String? = hand.focused()?.let { it.partOfAction()?.partName ?: it.partName ?: "element ${it.id}" }
    private fun screens(): Set<String> = hand.all().mapNotNull { it.screenName }.toSet()
}
