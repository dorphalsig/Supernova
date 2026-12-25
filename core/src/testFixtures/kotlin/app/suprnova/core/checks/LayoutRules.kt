package app.suprnova.core.checks

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.unit.isUnspecified
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.round

/** The largest difference in dp to a Figma frame. The smallest step in the frames is 4 dp. */
internal const val TOLERANCE = 3.0

/** The guide needs the width of one program cell beside the channels. */
private const val GUIDE_WIDTH = 212.0
private const val TOUCH_SIZE = 48.0

private const val SMALL_PICTURE = "small_picture"

/** Rows and cells of the lists and the grid. */
private val LIST_ROWS = setOf("channel", "program", "event", "row", "heading", "no_guide", "gone_favorite", "unnamed_slots")

// Compose rounds to whole pixels, 0.5 dp at `xhdpi`.
private const val ROUNDING = 0.6

internal fun dp(value: Double) = "${round(value * 10) / 10}"

/** Collects the differences of one part. */
private class Differences {
    val found = mutableListOf<String>()

    fun compare(what: String, now: Double, wanted: Double) {
        if (round(abs(now - wanted) * 10) / 10 > TOLERANCE) found += "$what is ${dp(now)} dp, not ${dp(wanted)} dp"
    }
}

/**
 * Compares a part with its frame at the size of the frame. [panel] is the part `panel` on the screen, [panelRow] in the frame.
 * A text decides the size of a part with the rule `begin`, so only its place counts, and the height if it has an action.
 */
internal fun compareWithFrame(row: LayoutRow, now: Box, hasAction: Boolean, places: Boolean): List<String> = Differences().apply {
    val wanted = row.box
    val textDecides = row.horizontal == "begin" || row.horizontal == "center_begin"
    if (!textDecides) compare("width", now.width, wanted.width)
    if (!textDecides || hasAction) compare("height", now.height, wanted.height)
    if (!places) return@apply
    if (row.horizontal != "row") compare("left edge", now.x, wanted.x)
    when (row.vertical) {
        "row" -> Unit
        "end" -> compare("lower edge", now.bottom, wanted.bottom)
        else -> compare("upper edge", now.y, wanted.y)
    }
}.found

/** Compares a part with the horizontal rule of its frame on a screen of another size. */
internal fun compareOnOtherSize(row: LayoutRow, now: Box, area: Area, places: Boolean, panelRow: LayoutRow?, panel: Box?): List<String> = Differences().apply {
    val wanted = row.box
    val toRight = row.area.width - wanted.right
    fun width(largest: Double = Double.MAX_VALUE) = compare("width", now.width, min(wanted.width, largest))
    fun left() = if (places) compare("distance to the left edge", now.x, wanted.x) else Unit
    fun right() = if (places) compare("distance to the right edge", area.width - now.right, toRight) else Unit
    when (row.horizontal) {
        "start" -> { left(); width() }
        "end" -> { right(); width() }
        "fill" -> { left(); right(); if (!places) compare("width", now.width, area.width - wanted.x - toRight) }
        "center" -> {
            if (places) compare("distance from the middle", now.x + now.width / 2 - area.width / 2, wanted.x + wanted.width / 2 - row.area.width / 2)
            width(area.width)
        }
        "center_begin" -> if (places) compare("distance of the left edge from the middle", now.x - area.width / 2, wanted.x - row.area.width / 2)
        "begin" -> left()
        "start_half" -> { left(); width(area.width / 2) }
        "end_half" -> { right(); width(area.width / 2) }
        "in_panel" -> if (panelRow != null && panel != null) {
            compare("distance to the left edge of `panel`", now.x - panel.x, wanted.x - panelRow.box.x)
            compare("distance to the right edge of `panel`", panel.right - now.right, panelRow.box.right - wanted.right)
        } else found += "there is no `panel` to compare it with"
        "row" -> width()
        else -> error("Unknown rule ${row.horizontal} in layout.csv")
    }
}.found

/** The checks that need no frame. [parts] stand in the order in which they are drawn. Each check returns what is wrong, with the name of the part. */
internal class ScreenRules(private val device: Device, private val screen: String, private val area: Area, private val parts: List<Part>) {
    private val facts = PartFacts(device, screen)
    private fun isOver(part: Part) = part.names.any(facts::over)

    /** The open panel that a part lies in. */
    private fun panelOf(part: Part) = part.around.firstOrNull { facts.over(checkNotNull(it.partName)) }?.id

    /** The small picture lies over the end of the lists on the tablet. They can be scrolled above it. */
    private fun mayBeCovered(part: Part) = device == Device.TABLET && part.names.any { kindOf(it) in LIST_ROWS }

    fun overlaps(): List<String> {
        val solid = parts.filter { it.name !in BEHIND }
        return solid.flatMapIndexed { index, one ->
            // The second one is drawn later, so it covers the first one.
            solid.drop(index + 1).mapNotNull { two ->
                val a = one.visible ?: return@mapNotNull null
                val b = two.visible ?: return@mapNotNull null
                val width = min(a.right, b.right) - maxOf(a.x, b.x)
                val height = min(a.bottom, b.bottom) - maxOf(a.y, b.y)
                val samePanel = panelOf(one).let { it != null && it == panelOf(two) }
                when {
                    width <= 1 || height <= 1 || one.isInside(two) || two.isInside(one) -> null
                    // A menu or dialog in a window of its own lies over the whole screen.
                    !one.isInWindowOf(two) -> null
                    two.name == SMALL_PICTURE -> if (mayBeCovered(one)) null else "`$SMALL_PICTURE` covers `${one.name}`"
                    isOver(two) && !samePanel -> null
                    one.name == SMALL_PICTURE -> "`${two.name}` covers `$SMALL_PICTURE`"
                    else -> "`${one.name}` and `${two.name}` overlap by ${dp(width)} x ${dp(height)} dp"
                }
            }
        }
    }

    fun offScreen(): List<String> = parts.mapNotNull { part ->
        val box = part.box
        val sides = listOfNotNull(
            "left".takeIf { !part.scrollsSideways && box.x < -ROUNDING }, "right".takeIf { !part.scrollsSideways && box.right > area.width + ROUNDING },
            "upper".takeIf { !part.scrollsUpAndDown && box.y < -ROUNDING }, "lower".takeIf { !part.scrollsUpAndDown && box.bottom > area.height + ROUNDING },
        )
        if (sides.isEmpty()) null else "`${part.name}` goes over the ${sides.joinToString(" and ")} edge of the screen"
    }

    fun cutParts(): List<String> = parts.mapNotNull { part ->
        val scrolls = part.scrollsSideways || part.scrollsUpAndDown
        val visible = part.visible
        val cut = when {
            part.box.width <= 0 || part.box.height <= 0 -> false
            visible == null -> !scrolls
            else -> !part.scrollsSideways && visible.width < part.box.width - ROUNDING || !part.scrollsUpAndDown && visible.height < part.box.height - ROUNDING
        }
        if (cut) "`${part.name}` is cut off: ${visible?.let { "${dp(it.width)} x ${dp(it.height)}" } ?: "nothing"} of ${dp(part.box.width)} x ${dp(part.box.height)} dp is visible" else null
    }

    fun cutTexts(texts: List<SemanticsNode>): List<String> = texts.mapNotNull { node ->
        val layout = node.textLayout() ?: return@mapNotNull null
        val names = (sequenceOf(node) + node.above).mapNotNull { it.partName }.toList()
        val text = "the text “${layout.layoutInput.text.text.take(30)}” in ${names.firstOrNull()?.let { "`$it`" } ?: "an element without a name"}"
        when {
            // Compose then gives the test a text of 14 pixels instead of the one on the screen.
            layout.layoutInput.style.fontSize.isUnspecified -> "$text has no font size, so the test cannot see whether it is cut off"
            layout.isCutOff && names.none(facts::mayCut) -> "$text is cut off"
            else -> null
        }
    }

    fun touchTargets(): List<String> = if (device == Device.TV) emptyList() else parts.filter { it.action != null }.mapNotNull { part ->
        val touch = checkNotNull(part.touch)
        val scrolls = part.scrollsSideways || part.scrollsUpAndDown
        if (scrolls && part.visible.let { it == null || it.width < part.box.width - ROUNDING || it.height < part.box.height - ROUNDING }) null
        else if (touch.width >= TOUCH_SIZE - ROUNDING && touch.height >= TOUCH_SIZE - ROUNDING) null
        else "`${part.name}` can be touched on ${dp(touch.width)} x ${dp(touch.height)} dp, not on 48 x 48 dp"
    }

    fun actionsWithoutName(nodes: List<SemanticsNode>): List<String> = nodes.filter { it.hasAction }.mapNotNull { node ->
        val part = node.partOfAction()
        if (part != null && part.actionOfPart()?.id == node.id) null else "${describe(node)} has an action but no test tag"
    }

    fun roomForContent(): List<String> = buildList {
        val channel = parts.find { it.name == "channel_1" }
        if (pageOf(screen) == "live_tv" && channel != null && area.width - channel.box.right < GUIDE_WIDTH - ROUNDING) {
            add("the guide beside `channel_1` has only ${dp(area.width - channel.box.right)} dp, not 212 dp")
        }
        val panel = parts.find { it.name == "panel" }
        if (pageOf(screen) == "player" && panel != null && panel.box.width > area.width / 2 + ROUNDING) {
            add("`panel` covers ${dp(panel.box.width)} dp, more than half of the picture")
        }
    }
}
