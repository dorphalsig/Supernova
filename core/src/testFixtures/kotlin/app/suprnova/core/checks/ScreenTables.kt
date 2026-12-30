package app.suprnova.core.checks

/** The two user interfaces of the app. [column] is their name in the tables. */
enum class Device(val column: String) { TV("tv"), TABLET("tablet") }

/** Width and height in dp. */
data class Area(val width: Double, val height: Double) {
    val isUpright get() = width <= height
    override fun toString() = "${width.toInt()}x${height.toInt()}"

    companion object {
        fun of(text: String) = text.split("x").let { (width, height) -> Area(width.toDouble(), height.toDouble()) }
    }
}

/** Place and size in dp, from the left and upper edge of the screen. */
data class Box(val x: Double, val y: Double, val width: Double, val height: Double) {
    val right get() = x + width
    val bottom get() = y + height
}

/** One row of `layout.csv`: a named part of a Figma frame. [box] is in dp of [area]. */
data class LayoutRow(
    val frame: String, val device: String, val screen: String, val part: String, val area: Area, val box: Box,
    val horizontal: String, val vertical: String, val over: Boolean, val mayCut: Boolean, val otherSizes: List<Area>, val task: String,
)

/** One row of `actions.csv`: what an action on a screen calls, and which screen shows next. */
data class ActionRow(
    val id: String, val device: String, val screen: String, val action: String, val part: String, val condition: String,
    val call: String, val then: String, val next: String, val waitsForFrame: String, val task: String,
) {
    /** The screen after the action. `stays` is the same one. */
    val target get() = if (next == "stays") screen else next
    override fun toString() = listOf("$id $screen: $action $part".trim(), condition).filter { it.isNotEmpty() }.joinToString(", ")
}

/** The copies of the two tables of the build spec. `ScreenTablesTest` compares them with the originals. */
object ScreenTables {
    val layout: List<LayoutRow> by lazy {
        read("layout.csv").map { row ->
            val area = Area.of(row.getValue("area"))
            fun share(name: String) = row.getValue(name).toDouble()
            LayoutRow(
                row.getValue("frame"), row.getValue("path"), row.getValue("screen"), row.getValue("part"), area,
                Box(share("x") * area.width, share("y") * area.height, share("width") * area.width, share("height") * area.height),
                row.getValue("horizontal"), row.getValue("vertical"), row["over"] == "yes", row["may_cut"] == "yes",
                row.getValue("other_sizes").split(" ").filter { it.isNotEmpty() }.map(Area::of), row.getValue("task"),
            )
        }
    }

    val actions: List<ActionRow> by lazy {
        read("actions.csv").map { row ->
            ActionRow(
                row.getValue("id"), row.getValue("path"), row.getValue("screen"), row.getValue("action"), row.getValue("part"),
                row.getValue("condition"), row.getValue("call"), row.getValue("then"), row.getValue("next"),
                row.getValue("waits_for_frame"), row.getValue("task"),
            )
        }
    }

    fun text(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("screen-tests/$name")) { "No screen-tests/$name in the test fixtures" }.readText()

    private fun read(name: String): List<Map<String, String>> {
        val lines = text(name).lines().filter { it.isNotEmpty() }.map(::cells)
        return lines.drop(1).map { lines.first().zip(it).toMap() }
    }

    /** The cells of one line. A cell with a comma stands in quotes, and a quote inside it is doubled. No cell has a line break. */
    internal fun cells(line: String): List<String> =
        Regex(""",("(?:[^"]|"")*"|[^,]*)""").findAll(",$line")
            .map { it.groupValues[1] }
            .map { if (it.startsWith('"')) it.substring(1, it.length - 1).replace("\"\"", "\"") else it }
            .toList()
}

/**
 * The name of a part without its number: `program_1_2` and `program_3_1` are both `program`. Topics have their name in
 * place of a number, and `chip_all` is the first chip.
 */
internal fun kindOf(part: String): String = when {
    part.startsWith("topic_") -> "topic"
    part == "chip_all" -> "chip"
    else -> part.replace(Regex("(_\\d+)+$"), "")
}

/** `live_grid` and `live_days` belong together. The small picture belongs to Live TV. */
internal fun pageOf(screen: String): String = when (screen) {
    "movie_languages" -> "movies"
    // Pages of their own, whose names have two words.
    "movie_page", "movie_player" -> screen
    "movie_player_reconnecting", "movie_player_problem", "movie_player_options" -> "movie_player"
    else -> when (val first = screen.substringBefore('_')) {
        "live", "small" -> "live_tv"
        else -> first
    }
}

/** What the build spec says about a part that lies on the given screen, also if only another number of it is in a frame. */
internal class PartFacts(device: Device, private val screen: String) {
    private val rows = ScreenTables.layout.filter { it.device == device.column && pageOf(it.screen) == pageOf(screen) }

    /** First the rows of the screen itself, because `title` can mean another part on the screen below an open panel. */
    private fun known(part: String): List<LayoutRow> {
        val sameKind = rows.filter { kindOf(it.part) == kindOf(part) }
        return sameKind.filter { it.screen == screen }.ifEmpty { sameKind }
    }

    fun over(part: String) = known(part).any { it.over }
    fun mayCut(part: String) = known(part).any { it.mayCut }
}
