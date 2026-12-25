package app.suprnova.core.catalog

// The text helpers that several sorting rules share. The patterns are Python's, written so that the JVM and Android
// (ICU) read them alike: no flag for Unicode classes, but the classes written out.

/** One letter or digit, Python's `[^\W_]`. */
internal const val ALNUM = "[\\p{L}\\p{N}]"

/** Python's `\w`: letters, digits and "_". */
internal const val WORD_CHAR = "[\\p{L}\\p{N}_]"

/** Python's `\s`. */
internal const val SPACE = "[\\s\\p{Z}]"

private val SPACES = Regex("$SPACE+")
private val RUNS = Regex("$ALNUM+")

/** The words of a folded name, `families.words`. */
internal fun words(text: String): List<String> = RUNS.findAll(NameRules.fold(text)).map { it.value }.toList()

/** The parts between white space, Python's `str.split()`. */
internal fun splitSpaces(text: String): List<String> = text.split(SPACES).filter { it.isNotEmpty() }

private const val HOURS = "\\s?(?:h|hrs?|hours?|horas?|std|uhr)\\b"
private val SHIFT = Regex("(?:(?<=\\s)\\+\\s|\\+)(\\d{1,2})(?:$HOURS)?\\s*\\)?$|(?<!\\w)([+-])\\s?(\\d{1,2})$HOURS|" +
    "(?<!canal )\\bplus\\s?(1)$|\\btime\\s?shift\\b", RegexOption.IGNORE_CASE)
private val FEED_ZONES = mapOf("east" to "east", "eastern" to "east", "west" to "west", "western" to "west", "pacific" to "west")

/** guide_match.feed: the time shift and the zone that a channel name says. The zone counts only in North America. */
internal fun feedOf(name: String, country: String?): Feed {
    val match = SHIFT.find(name)
    val shift = match?.let {
        val (plus, sign, hours, one) = it.destructured
        when {
            plus.isNotEmpty() -> "+${plus.toInt()}"
            sign.isNotEmpty() -> "$sign${hours.toInt()}"
            one.isNotEmpty() -> "+${one.toInt()}"
            else -> "?"
        }
    }
    val words = words(match?.let { name.substring(0, it.range.first) } ?: name).dropLastWhile { it in setOf("feed", "hd", "sd") }
    val northAmerica = country == null || country in setOf("US", "CA", "MX")
    val zone = if (words.size > 1 && northAmerica) FEED_ZONES[words.last()] else null
    return Feed(shift, zone.takeIf { it != "east" })      // the normal feed of a US network is the eastern one
}
