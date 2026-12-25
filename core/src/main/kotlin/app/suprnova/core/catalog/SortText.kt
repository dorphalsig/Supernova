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
