package app.suprnova.core.catalog

import app.suprnova.core.common.Sport
import java.util.Locale
import java.util.regex.Pattern

interface SportRules {                                                      // null: not known, or a sport without a chip
    fun find(title: String, genres: List<String>, channel: String, country: String?, description: String): Sport?
}

/**
 * Port of `program_sport.py`. The words come from `sport-words.csv`, read on first use.
 * Sure words come before weak ones (strength 3), each in the order genre, title, channel name; the description is last.
 */
class RealSportRules(private val tables: RuleTables) : SportRules {
    /** [sport] is null for the sport "-", which is known but has no chip. */
    private data class Entry(val sport: Sport?, val strength: Int, val countries: Set<String>, val everywhereElse: Boolean)

    private data class Found(val sport: Sport?, val strength: Int)

    /** By cleaned word or phrase; a key ending in `*` also matches a longer last word. */
    private val table: Map<String, List<Entry>> by lazy {
        buildMap<String, MutableList<Entry>> {
            tables.rows("sport-words.csv").forEach { row ->
                val countries = row.getValue("countries")
                val entry = Entry(
                    sportOf(row.getValue("sport")), row.getValue("strength").toInt(),
                    // The file writes the United Kingdom as UK, the app as GB.
                    words(countries.removePrefix("!")).map { if (it == "UK") "GB" else it }.toSet(),
                    countries.startsWith("!"),
                )
                (words(row.getValue("words")) + row.getValue("phrases").split("|").filter { it.isNotEmpty() }).forEach {
                    getOrPut(clean(it) + if (it.endsWith("*")) "*" else "") { mutableListOf() }.add(entry)
                }
            }
        }
    }

    /** The number of words of the longest phrase. */
    private val longest: Int by lazy { table.keys.maxOf { key -> key.count { it == ' ' } + 1 } }

    override fun find(title: String, genres: List<String>, channel: String, country: String?, description: String): Sport? {
        val (unsure, sure) = genres.partition { clean(it) in UNSURE_GENRES }
        val found = listOf(sure.joinToString(" | "), title, channel, unsure.joinToString(" | ")).mapNotNull { inText(it, country) }
        val best = found.firstOrNull { it.strength != WEAK } ?: found.firstOrNull()
        if (best != null) return best.sport
        return inText(description, country)?.takeIf { it.strength != WEAK }?.sport
    }

    /** The strongest words of a text. Null without a word, or if the strongest ones name several sports. */
    private fun inText(text: String, country: String?): Found? {
        val words = clean(text).split(" ")
        val entries = mutableListOf<Entry>()
        var start = 0
        while (start < words.size) {
            val match = matchAt(words, start)
            if (match == null) {
                start++
                continue
            }
            entries += table.getValue(match).filter { it.countries.isEmpty() || (country in it.countries) != it.everywhereElse }
            start += match.count { it == ' ' } + 1
        }
        val strength = entries.minOfOrNull { it.strength } ?: return null
        // A null sport ("-") is a real answer too: it stops the search, as in the script. So count the distinct values, not singleOrNull().
        val sports = entries.filter { it.strength == strength }.map { it.sport }.distinct()
        if (sports.size != 1) return null
        return Found(sports.single(), strength)
    }

    /** The table key that fits the words from [start] on. The longest one wins: "table tennis" is not tennis. */
    private fun matchAt(words: List<String>, start: Int): String? {
        val keys = mutableListOf<String>()
        var phrase = ""
        for (end in start until minOf(start + longest, words.size)) {
            val before = if (end == start) 0 else phrase.length + 1
            phrase = if (end == start) words[end] else "$phrase ${words[end]}"
            if (phrase in table) keys += phrase
            // A starred word may end anywhere inside the last word of the phrase.
            for (length in before + 1..phrase.length) {
                val starred = phrase.substring(0, length) + "*"
                if (starred in table) keys += starred
            }
        }
        // Equal lengths go by the alphabet, as in the script.
        return keys.minWithOrNull(compareByDescending<String> { it.length }.thenBy { it })
    }

    private companion object {
        const val WEAK = 3

        /** A genre of only this word says nothing sure: guides use it for both sports. */
        val UNSURE_GENRES = setOf("football", "hockey", "racing")
        val SPACES = Pattern.compile("\\s+")
        val WORD = Pattern.compile("[\\p{L}\\p{N}]+")

        /** "the", "and the", "with the", "for the" in front of a word, and "for", "and", "with" in front of "ball". */
        val ARABIC_PREFIX = Pattern.compile("^(?:(?:\u0648\u0627\u0644|\u0628\u0627\u0644|\u0644\u0644|\u0627\u0644)(?=...?)|[\u0648\u0644\u0628](?=\u0643\u0631\u0647))")

        fun words(text: String): List<String> = SPACES.split(text).filter { it.isNotEmpty() }

        /** Lower case, no accents, single spaces, no Arabic article: "Live: Fu\u00dfball - 2. Liga" gives "live fussball 2 liga". */
        fun clean(text: String): String {
            // Ta marbuta, alef maqsura and the alefs with a mark are written in several ways. Folding removes the alef marks.
            val folded = NameRules.fold(text).replace('\u0629', '\u0647').replace('\u0649', '\u064a')
            val found = WORD.matcher(folded)
            // Not Matcher.results(), which Android has only from API 34.
            return generateSequence { if (found.find()) ARABIC_PREFIX.matcher(found.group()).replaceFirst("") else null }.joinToString(" ")
        }

        fun sportOf(name: String): Sport? = when (name) {
            "-" -> null
            "Boxing and martial arts" -> Sport.BOXING
            "Snooker and pool" -> Sport.SNOOKER
            "Swimming and water sports" -> Sport.SWIMMING
            else -> Sport.valueOf(name.uppercase(Locale.ROOT).replace(' ', '_'))
        }
    }
}
