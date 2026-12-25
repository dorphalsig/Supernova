package app.suprnova.core.checks

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.toSize

internal const val AREA = "checks:area"
private const val SCREEN = "screen:"
private const val PAGE = "page:"

/** The video, and the free place beside an open panel, lie behind everything else. */
internal val BEHIND = setOf("picture", "beside", "fake_video")

internal val SemanticsNode.tag: String? get() = config.getOrNull(SemanticsProperties.TestTag)
internal val SemanticsNode.partName: String? get() = tag?.takeUnless { ':' in it }
internal val SemanticsNode.screenName: String? get() = tag?.takeIf { it.startsWith(SCREEN) }?.removePrefix(SCREEN)
internal val SemanticsNode.pageName: String? get() = tag?.takeIf { it.startsWith(PAGE) }?.removePrefix(PAGE)
internal val SemanticsNode.above: Sequence<SemanticsNode> get() = generateSequence(parent) { it.parent }
internal val SemanticsNode.isPart get() = partName != null

internal val SemanticsNode.canClick get() = SemanticsActions.OnClick in config
internal val SemanticsNode.canHold get() = SemanticsActions.OnLongClick in config
internal val SemanticsNode.hasAction get() = (canClick || canHold) && SemanticsProperties.Disabled !in config
internal val SemanticsNode.isFocused get() = config.getOrNull(SemanticsProperties.Focused) == true

/** All elements below this one that are on the screen, itself included. */
internal fun SemanticsNode.all(): List<SemanticsNode> =
    if (!layoutInfo.isPlaced) emptyList() else listOf(this) + children.flatMap { it.all() }

/**
 * The part that an element with an action belongs to: the element itself, or the closest part around it. A component may
 * have its action on an element inside the one with the tag.
 */
internal fun SemanticsNode.partOfAction(): SemanticsNode? = (sequenceOf(this) + above.takeWhile { !it.hasAction }).firstOrNull { it.isPart }

/** The element with the action of this part, see [partOfAction]. */
internal fun SemanticsNode.actionOfPart(): SemanticsNode? =
    if (hasAction) this else all().filter { it.hasAction && it.partOfAction()?.id == id }.singleOrNull()

/** A named part on the screen, measured in dp from the corner of the area under test, also if it stands in the window of a menu. */
internal class Part(val node: SemanticsNode, area: SemanticsNode, density: Float) {
    val name = checkNotNull(node.partName)
    // The corner of the area, seen from the window of the part.
    private val corner = area.positionOnScreen - node.windowPlace
    private val scale = density

    // The bounds of the SemanticsNode would be those of its click, behind all paddings and scales. The tag knows the whole part.
    private val place = node.layoutInfo.getModifierInfo().let { all -> (all.find { it.modifier == Modifier.testTag(name) } ?: all.first()).coordinates }
    private val root = place.findRootCoordinates()

    /** The whole part, also where it is cut off. A focused part grows around its middle, so the middle and the own size tell the box without the scale. */
    val box = root.localBoundingBoxOf(place, clipBounds = false).center.let { rect(Rect(it - Offset(place.size.width / 2f, place.size.height / 2f), place.size.toSize())) }

    /** What is left of the part after all clips around it, also without the scale. Null if nothing is left. */
    val visible = root.localBoundingBoxOf(place, clipBounds = true).takeUnless { it.isEmpty }?.let(::rect)?.let { seen ->
        val (x, y) = maxOf(seen.x, box.x) to maxOf(seen.y, box.y)
        Box(x, y, minOf(seen.right, box.right) - x, minOf(seen.bottom, box.bottom) - y).takeIf { it.width > 0 && it.height > 0 }
    }

    /** The element with the action, if the part has one, and the place where a finger reaches it. It ends at the edges of the screen and of the window. */
    val action = node.actionOfPart()
    val touch = action?.touchBoundsInRoot?.let { rect(it.intersect(Rect(corner, area.size.toSize())).intersect(Rect(Offset.Zero, root.size.toSize()))) }

    // The part itself may scroll. Then only its content moves.
    val scrollsSideways = node.above.any { SemanticsProperties.HorizontalScrollAxisRange in it.config }
    val scrollsUpAndDown = node.above.any { SemanticsProperties.VerticalScrollAxisRange in it.config }

    /** The parts around it, the closest first. */
    val around = node.above.filter { it.isPart }.toList()
    val names = listOf(name) + around.map { checkNotNull(it.partName) }

    fun isInWindowOf(other: Part) = node.root === other.node.root
    fun isInside(other: Part) = node.above.any { it.id == other.node.id }

    private fun rect(it: Rect) =
        Box(((it.left - corner.x) / scale).toDouble(), ((it.top - corner.y) / scale).toDouble(), (it.width / scale).coerceAtLeast(0f).toDouble(), (it.height / scale).coerceAtLeast(0f).toDouble())
}

/** How the text of an element is laid out, or null if it is no text or a text field, whose content may scroll. */
internal fun SemanticsNode.textLayout(): TextLayoutResult? {
    if (SemanticsActions.SetText in config) return null
    val results = mutableListOf<TextLayoutResult>()
    config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
    return results.firstOrNull()
}

/**
 * Whether a part of the text cannot be seen. `hasVisualOverflow` cannot be used: for a text given as a String, Compose makes the result
 * anew for the test, and that one always has the width of the whole place, so each short text would count as cut off.
 */
internal val TextLayoutResult.isCutOff: Boolean
    get() = didOverflowHeight || (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1 }
