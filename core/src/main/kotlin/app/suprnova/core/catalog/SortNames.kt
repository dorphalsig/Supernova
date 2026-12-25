package app.suprnova.core.catalog

import app.suprnova.core.common.SeriesTitle

// What the words of a name say: groups (live_groups.py), series of the provider (families.py, vod_groups.py), the
// listing-site names (listing_names.py) and the 24/7 chips (always_on_topic.py). Group names are the ones of the scripts.

/** iptv-org category to group. */
internal val IPTV_ORG_GROUPS: Map<String, String> = listOf(
    "Entertainment" to "general entertainment series comedy classic public interactive animation family",
    "Movies" to "movies",
    "Sports" to "sports",
    "News" to "news business weather legislative",
    "Kids" to "kids",
    "Documentary" to "documentary science education culture",
    "Lifestyle" to "lifestyle cooking travel outdoor auto woman relax",
    "Music" to "music",
    "Religion" to "religious",
    "Shopping" to "shop",
    "Adult" to "xxx",
).flatMap { (group, categories) -> categories.split(' ').map { it to group } }.toMap()

/** Animation and family say little about the topic: any other category of the entry wins. */
private val AUDIENCE = setOf("animation", "family")

internal fun mainCategories(categories: List<String>): List<String> = categories.filter { it !in AUDIENCE }.ifEmpty { categories }

private val WORD_RULES: List<Pair<String, Regex>> = GROUP_WORDS.map { (group, words) ->
    val alternatives = words.split(' ').joinToString("|") { word -> word.split('*').joinToString("$ALNUM*") { Regex.escape(it) } }
    group to Regex("(?<!$ALNUM)(?:$alternatives)(?!$ALNUM)")
}
private val NOT_ADULT = Regex("(?<!$WORD_CHAR)(?:adult swim|young adults?)(?!$WORD_CHAR)")
private val SERIE_LEAGUE = Regex("(?<!$WORD_CHAR)serie [abc](?!$WORD_CHAR)")

/** The group that a word in a channel or category name stands for, or null. */
internal fun groupFromWords(name: String): String? {
    val folded = SERIE_LEAGUE.replace(NameRules.fold(NameRules.stripDecoration(name)), " liga ")
    val text = NOT_ADULT.replace(folded, " ")
    return WORD_RULES.firstOrNull { (_, rule) -> rule.containsMatchIn(text) }?.first
}

// --- genres -----------------------------------------------------------------------------------------------------------

private val GENRE_RULES: Map<String, Regex> = GENRE_STEMS.associate { (group, stems) ->
    group to Regex(splitSpaces(NameRules.fold(stems)).joinToString("|") { stem ->
        if (stem.startsWith("=")) "(?<!$WORD_CHAR)${Regex.escape(stem.drop(1))}(?!$WORD_CHAR)"
        else "(?<!$WORD_CHAR)${Regex.escape(stem)}"
    })
}
private val ANIME = Regex("(?<!$WORD_CHAR)animee?(?!$WORD_CHAR)|انمي|انیمه")
private val GENRE_SEPARATOR = Regex("$SPACE*[/,|،]$SPACE*")
private val ADULT_SWIM = Regex("adult[\\s\\p{Z}-]swim")

private fun genresIn(text: String): Set<String> {
    val folded = NameRules.fold(text)
    val found = GENRE_RULES.filterValues { it.containsMatchIn(folded) }.keys
    return if (ANIME.containsMatchIn(folded)) found - "Animation" else found
}

private fun genresOfField(field: String): Set<String> = field.split(GENRE_SEPARATOR).flatMap { genresIn(it) }.toSet()

private fun genresOfCategory(category: String): Set<String> =
    genresIn(ADULT_SWIM.replace(NameRules.fold(NameRules.stripDecoration(category)), " animation "))

// --- series of the provider -------------------------------------------------------------------------------------------

private val YEAR = Regex("$SPACE*[\\[(](?:19|20)\\p{Nd}\\p{Nd}[\\])]|$SPACE*[\\[(][A-Z]{2}[\\])]")
private val TITLE_PREFIX = Regex("^$SPACE*[^\\s\\p{Z}:|]{1,8}$SPACE*(?:[-:|]$SPACE+|\\|)")
private val BY_MAKER = Regex("$SPACE+BY$SPACE+[A-Z&+ ]+$", RegexOption.IGNORE_CASE)
private val SEASON = Regex("[\\s\\p{Z}(]*(?:(?<!$WORD_CHAR)S(?:EASON)?$SPACE?)?\\p{Nd}{1,4}\\)?$", RegexOption.IGNORE_CASE)
private val ARTICLES = setOf("the", "a", "an")

private fun titleKey(title: String): String = words(title).filter { it !in NameRules.QUALITY && it !in ARTICLES }.joinToString("")

/**
 * The provider's series list: cleaned title to genre field. Titles of one word or under 7 letters are left out, because
 * about half of such matches were channels like "TNT" and "NOW".
 */
internal fun showTitles(series: List<SeriesTitle>): Map<String, String> {
    val titles = HashMap<String, String>()
    for ((name, genre) in series) {
        val title = YEAR.replace(name, "")
        for (form in listOf(title, TITLE_PREFIX.replaceFirst(title, ""))) {
            val key = titleKey(form)
            if (key.length >= 7 && words(form).size >= 2) titles[key] = titles[key].orEmpty().ifEmpty { genre.orEmpty() }
        }
    }
    return titles
}

/** The key of the series that the channel is named after, or null. A trailing season, year or "BY A&E" does not count. */
internal fun oneShow(name: String, titles: Map<String, String>): String? {
    val short = SEASON.replace(BY_MAKER.replace(name, ""), "")
    return sequenceOf(name, short).map { titleKey(it) }.firstOrNull { it in titles }
}

// --- 24/7 channels ----------------------------------------------------------------------------------------------------

private val ALWAYS_ON_TOPICS = setOf("Kids", "Movies", "Entertainment")
private val OTHER_GENRES = setOf("Documentary", "Music", "Sports")
private val NO_TOPIC = Regex(
    "(?<!$WORD_CHAR)(?:disney|discovery)$SPACE?(?:\\+|plus(?!$WORD_CHAR))|(?<!$WORD_CHAR)jr(?!$WORD_CHAR)", RegexOption.IGNORE_CASE)

/** The theme of a 24/7 channel: the first genre of its series, otherwise the word group of the name, otherwise null. */
internal fun alwaysOnTheme(name: String, titles: Map<String, String>): String? {
    val groups = oneShow(name, titles)?.let { genresOfField(titles.getValue(it)) }.orEmpty()
    return GENRE_STEMS.firstOrNull { it.first in groups }?.first ?: groupFromWords(name)
}

/** The chip of a set of genres. A family series without animation next to other genres is a sitcom or the like. */
private fun chipOfGenres(groups: Set<String>, forKids: Boolean, cartoons: String): String? = when {
    groups.isEmpty() || OTHER_GENRES.containsAll(groups) -> null
    groups == setOf("Animation") -> if (forKids) "Kids" else cartoons
    groups == setOf("Family & kids") || "Animation" in groups && ("Family & kids" in groups || forKids) -> "Kids"
    else -> "Entertainment"
}

/** "Kids", "Movies", "Entertainment" or null for a 24/7 channel. It never makes a channel a Kids channel for a profile. */
internal fun alwaysOnChip(cleanName: String, providerCategory: String, titles: Map<String, String>): String? {
    val name = NO_TOPIC.replace(cleanName, " ")
    val category = NO_TOPIC.replace(providerCategory, " ")
    val word = groupFromWords(name)
    val listed = groupFromWords(category)
    val listedGenres = genresOfCategory(category)
    val show = oneShow(name, titles)
    if (show != null && word != "Movies") {
        val groups = genresOfField(titles.getValue(show))
        val fallback = listed?.takeIf { it in ALWAYS_ON_TOPICS } ?: "Entertainment"
        return if (groups.isEmpty()) fallback else chipOfGenres(groups, "Family & kids" in listedGenres, fallback)
    }
    return word?.takeIf { it in ALWAYS_ON_TOPICS } ?: listed?.takeIf { it in ALWAYS_ON_TOPICS }
        ?: chipOfGenres(listedGenres, forKids = false, cartoons = "Kids")
}

// --- listing-site names -----------------------------------------------------------------------------------------------

/**
 * Names that TV listing sites use for iptv-org channels. Used only when iptv-org's own names give neither a channel nor a
 * network; the match is then a suggestion.
 */
internal class ListingNames(rows: List<Map<String, String>>, private val index: NameIndex) {
    private val byCountry = HashMap<Pair<String, String>, MutableSet<String>>()
    private val anywhere = HashMap<String, MutableSet<String>>()

    init {
        for (row in rows) {
            val channel = row.getValue("channel")
            if (!index.isActive(channel)) continue
            val country = channel.substringAfterLast('.').uppercase().let { if (it == "UK") "GB" else it }
            for (key in NameRules.keys(row.getValue("name"), true).toList()) {
                if (key.length < 3) continue
                byCountry.getOrPut(country to key) { LinkedHashSet() }.add(channel)
                anywhere.getOrPut(key) { LinkedHashSet() }.add(channel)
            }
        }
    }

    /** The one channel of this country or language area, or else broadcast there, with this listing name. */
    fun find(name: ParsedName, area: Set<String>): String? {
        val country = name.country?.ifEmpty { null }
        for (query in listOf(name) + NameRules.variants(name.name).mapNotNull { NameRules.plain(it) }) {
            for (key in listOf(query.key, query.looseKey)) {
                val found = (country?.let { setOf(it) } ?: area).flatMap { byCountry[it to key].orEmpty() }.toSet().ifEmpty {
                    anywhere[key].orEmpty().filter { country != null && index.seenIn(it, country) }.toSet()
                }
                if (found.size == 1) return found.first()
                if (found.isNotEmpty()) return null
            }
        }
        return null
    }
}
