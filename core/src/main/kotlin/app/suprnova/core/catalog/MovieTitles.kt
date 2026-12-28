package app.suprnova.core.catalog

/** What the app reads from the names of movies and of their categories. */
interface MovieTitles {
    /** Cuts the name of a movie as the provider sends it. No part is lost: what is not the title is the mark or the rest. */
    fun cut(rawName: String): MovieName

    /** Is a category of movies or series with this name for adults? */
    fun isAdultCategory(name: String): Boolean
}

/** The parts of a movie's name, such as "FR - Cinder Row (2015) VOSTFR". */
data class MovieName(val title: String, val mark: String?, val year: Int?, val rest: String?)

private val SPACES = Regex("[\\s\\p{Z}]+")

// "EN - ", "4K-FR-HDR - ", "D+ - ", "FR| ". Capital letters and digits.
private val DASH = Regex("""([A-Z0-9+]+(?:[-/ ][A-Z0-9+]+)*)\s*(?:\s[-–]\s*|\|\s*)(?=\S)""")
private val COLON = Regex("""([A-Z]{2,3}):\s+(?=\S)""")
private val YEAR = Regex("""[(\[]\s*((?:19|20)\d\d)\s*[)\]]""")
private val CAPITAL = Regex("[A-Z]")
private const val MARK_LIMIT = 12
private val EDGES = charArrayOf(' ', '\t', '-', '–', '|', ':')

/** The rules of `movie_names.py` of the build spec. */
class RealMovieTitles : MovieTitles {
    override fun cut(rawName: String): MovieName {
        var name = rawName.split(SPACES).filter { it.isNotEmpty() }.joinToString(" ")
        var mark: String? = null
        val found = DASH.matchAt(name, 0) ?: COLON.matchAt(name, 0)
        if (found != null) {
            val code = found.groupValues[1]
            if (code.length <= MARK_LIMIT && CAPITAL.containsMatchIn(code)) {
                mark = code
                name = name.substring(found.range.last + 1).trim()
            }
        }
        var year: Int? = null
        var rest: String? = null
        // The last year in brackets counts, and only if a title stands before it.
        val last = YEAR.findAll(name).lastOrNull()
        if (last != null && name.substring(0, last.range.first).trim(*EDGES).isNotEmpty()) {
            year = last.groupValues[1].toInt()
            rest = name.substring(last.range.last + 1).trim(*EDGES).ifEmpty { null }
            name = name.substring(0, last.range.first).trim(*EDGES)
        }
        return MovieName(name.ifEmpty { rawName.trim() }, mark, year, rest)
    }

    override fun isAdultCategory(name: String): Boolean = groupFromWords(name) == "Adult"
}
