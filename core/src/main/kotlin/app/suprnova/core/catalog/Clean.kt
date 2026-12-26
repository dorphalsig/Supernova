package app.suprnova.core.catalog

import app.suprnova.core.common.Quality
import app.suprnova.core.common.Slot
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("catalog")

/**
 * Cleans the names of a provider, in the order of [raw]: the country and area of each row, its name without prefix and
 * quality, its keys, time shift and zone, and its kind. Ports rules.py and live_groups.py (`provider_parse`, `slot`,
 * `pattern`), so the expressions and word lists are the Python ones.
 */
internal fun RealChannelRules.cleanChannels(raw: List<RawChannel>, today: LocalDate, zone: ZoneId): List<CleanChannel> {
    log.info("Cleaning {} channel names", raw.size)
    val countries = CountryNames(reference)
    val cleaned = raw.map { cleanChannel(it, countries, today, zone) }
    log.info("Cleaned {} channel names", cleaned.size)
    return cleaned
}

/** Makes the rules of a reference. The name index and the sport rules are passed on to [RealChannelRules]. */
class RealChannelRulesMaker(
    private val names: NameIndexMaker,
    private val tables: RuleTables,
    private val sports: SportRules,
) : ChannelRulesMaker {
    override fun make(reference: ChannelReference): ChannelRules = RealChannelRules(reference, names, tables, sports)
}

private fun cleanChannel(raw: RawChannel, countries: CountryNames, today: LocalDate, zone: ZoneId): CleanChannel {
    val provided = providerParse(raw.name, raw.category, countries)
    val parsed = provided.parsed
    val eventSlot = if (parsed == null) null else eventSlot(raw.name, raw.category, today)
    val kind = when {
        parsed == null -> CleanChannel.Kind.SEPARATOR
        eventSlot != null -> CleanChannel.Kind.EVENT_SLOT
        else -> when (shapeOf(raw.name, raw.category)) {
            Shape.ALWAYS_ON -> CleanChannel.Kind.ALWAYS_ON
            Shape.RADIO -> CleanChannel.Kind.RADIO
            else -> CleanChannel.Kind.CHANNEL
        }
    }
    return CleanChannel(
        raw = raw,
        kind = kind,
        parsed = parsed,
        country = provided.country,
        area = provided.area,
        feed = feedOf(raw.name, provided.country),
        quality = qualityOf(raw.name),
        slot = eventSlot ?: Slot.NONE,
        eventStart = if (kind == CleanChannel.Kind.EVENT_SLOT) eventStart(raw.name, today, zone) else null,
    )
}

// --- the country of a row -----------------------------------------------------------------------------------------------

/** rules.COUNTRY: a provider prefix to its country code, in the order of the Python table. "UK" is "GB" here. */
private val PROVIDER_COUNTRIES: Map<String, String> = mapOf(
    "uk" to "GB", "gb" to "GB", "eng" to "GB", "us" to "US", "usa" to "US", "ca" to "CA",
    "can" to "CA", "au" to "AU", "aus" to "AU", "nz" to "NZ", "ie" to "IE", "irl" to "IE",
    "de" to "DE", "ger" to "DE", "deu" to "DE", "at" to "AT", "aut" to "AT", "ch" to "CH",
    "fr" to "FR", "fra" to "FR", "it" to "IT", "ita" to "IT", "es" to "ES", "esp" to "ES",
    "spa" to "ES", "pt" to "PT", "por" to "PT", "nl" to "NL", "ned" to "NL", "be" to "BE",
    "bel" to "BE", "pl" to "PL", "pol" to "PL", "tr" to "TR", "tur" to "TR", "gr" to "GR",
    "ro" to "RO", "rou" to "RO", "se" to "SE", "swe" to "SE", "no" to "NO", "nor" to "NO",
    "dk" to "DK", "den" to "DK", "fi" to "FI", "fin" to "FI", "in" to "IN", "ind" to "IN",
    "br" to "BR", "bra" to "BR", "mx" to "MX", "mex" to "MX", "arg" to "AR", "ru" to "RU",
    "rus" to "RU", "ua" to "UA", "cz" to "CZ", "sk" to "SK", "hu" to "HU", "hr" to "HR",
    "rs" to "RS", "si" to "SI", "bg" to "BG", "al" to "AL", "lu" to "LU", "ee" to "EE",
    "lv" to "LV", "lt" to "LT", "is" to "IS", "il" to "IL", "za" to "ZA", "sa" to "SA",
    "ae" to "AE", "hk" to "HK", "id" to "ID", "kr" to "KR", "jp" to "JP", "cn" to "CN",
    "tw" to "TW", "th" to "TH", "vn" to "VN", "ph" to "PH", "my" to "MY", "sg" to "SG",
    "eg" to "EG", "ma" to "MA", "dz" to "DZ", "tn" to "TN", "lb" to "LB", "iq" to "IQ",
    "ir" to "IR", "qa" to "QA", "kw" to "KW", "pk" to "PK", "bd" to "BD", "lk" to "LK",
    "co" to "CO", "cl" to "CL", "pe" to "PE", "ve" to "VE", "ec" to "EC", "uy" to "UY",
    "py" to "PY", "bo" to "BO", "cr" to "CR", "do" to "DO", "gt" to "GT", "hn" to "HN",
    "sv" to "SV", "ni" to "NI", "pa" to "PA", "pr" to "PR", "cu" to "CU", "xk" to "XK",
    "mk" to "MK", "ba" to "BA", "me" to "ME", "by" to "BY", "md" to "MD", "ge" to "GE",
    "am" to "AM", "az" to "AZ", "kz" to "KZ", "mt" to "MT", "cy" to "CY", "ng" to "NG",
    "ke" to "KE", "gh" to "GH",
)

/** live_groups.AREA: a prefix that stands for a language area rather than a country. */
private val AREA = mapOf(
    "AR" to "Arabic", "ASIA" to "South Asia", "EXYU" to "Ex-Yugoslavia", "LA" to "Latin America", "AFR" to "Africa",
    "KU" to "Kurdish", "CR" to "Caribbean",
)

/** The country and area that a provider category gives. [written] is true when the category spells a country out. */
private class Region(val code: String?, val area: String?, val written: Boolean)

/** The country names of the reference, folded, in the order the rules try them. Regions are kept per category. */
private class CountryNames(reference: ChannelReference) {
    private val names: List<Pair<Regex, String>>
    private val regions = HashMap<String, Region>()

    init {
        val byName = LinkedHashMap<String, String>()
        for (country in reference.countries) byName[NameRules.fold(country.name)] = country.code
        names = byName.map { (name, code) -> Regex("(?<!$WORD_CHAR)${Regex.escape(name)}(?!$WORD_CHAR)") to code }
    }

    /** live_groups._region: "CH| CHINA 4K" gives CN. A country spelled out in the category wins over its short prefix. */
    fun region(category: String): Region = regions.getOrPut(category) {
        val match = CATEGORY.find(NameRules.stripDecoration(translateBars(category))) ?: return@getOrPut Region(null, null, false)
        val prefix = match.groupValues[1]
        val text = ALNUM_RUNS.findAll(NameRules.fold(match.groupValues[2])).joinToString(" ") { it.value }
        val named = names.firstOrNull { (name, _) -> name.containsMatchIn(text) }?.second
        val fallback = if (prefix in AREA) null else PROVIDER_COUNTRIES[prefix.lowercase()]
        val code = named ?: fallback
        Region(code, AREA[prefix].takeIf { named != "AR" }, code != null && code != PROVIDER_COUNTRIES[prefix.lowercase()])
    }
}

/** The parsed name of a provider row, with the country and area its category gives. [parsed] is null for a separator. */
private class Provided(val parsed: ParsedName?, val country: String?, val area: String?)

/** live_groups.provider_parse: the country comes from the category, unless the name carries another known one. */
private fun providerParse(name: String, category: String, countries: CountryNames): Provided {
    val region = countries.region(category)
    val text = translateBars(name).replace(BEIN_SPORTS, "O")
    val p = parseName(text, category) ?: return Provided(null, region.code, region.area)
    val stripped = NameRules.stripDecoration(text)
    var own = OWN_COUNTRY.find(stripped)?.let { PROVIDER_COUNTRIES[it.groupValues[1].lowercase()] }
    var bare = NAME_TAG.replaceFirst(stripped, "")
    val other = COUNTRY_TAG.find(stripped)
    val otherCountry = other?.let { PROVIDER_COUNTRIES[it.groupValues[1].lowercase()] }
    if (own == null && other != null && otherCountry != null) {       // "DE| X", "DE - X": only for a known country
        own = otherCountry
        bare = stripped.substring(other.range.last + 1)
    }
    val named = plain(bare) ?: p                                       // the package tag "STC:" is not part of the name
    val area = region.area
    if (area != null && region.code == null) {                         // "BE: beIN" inside "AR|": BE is no country here
        val code = own?.takeIf { it in Areas.countries[area].orEmpty() }
        return Provided(withCountry(named, bare, code), code, area)
    }
    if (region.written || own == null) {
        val code = region.code ?: p.country
        return Provided(withCountry(named, bare, code), code, area)
    }
    return Provided(p, p.country, area)
}

/** live_groups.with_country: the name parsed again with the country as its prefix, or the name with that country. */
private fun withCountry(p: ParsedName, bare: String, code: String?): ParsedName {
    val tag = code?.let { c -> PROVIDER_COUNTRIES.entries.firstOrNull { it.value == c }?.key }
    val reparsed = if (tag != null) parseName("$tag: $bare") else p.copy(country = code)
    return reparsed ?: p
}

/** rules.parse plus rules.plain: the name of a row without its prefix, quality, notes and shift. Null for a separator. */
private fun parseName(raw: String, category: String = ""): ParsedName? {
    val text = translateSmallCaps(translateBars(raw))
    if (SEPARATOR.containsMatchIn(text) || !WORD.containsMatchIn(text)) return null
    var s = NameRules.stripDecoration(text)
    var country: String? = null
    prefixOf(s)?.let { match ->
        PROVIDER_COUNTRIES[match.groupValues[1].lowercase()]?.let { code ->
            country = code
            s = s.substring(match.range.last + 1)
        }
    }
    if (country == null) {
        country = prefixOf(NameRules.stripDecoration(translateBars(category)))?.let { PROVIDER_COUNTRIES[it.groupValues[1].lowercase()] }
    }
    s = BRACKETS.replace(s, " ")
    s = QUALITY_NOTE.replace(s, " ")
    s = splitSpaces(s).filter { NameRules.fold(it).trim { c -> c in "()[].,-" } !in NameRules.QUALITY }.joinToString(" ")
        .trim { it in " -|:" }
    val (exact, loose) = NameRules.keys(s)
    if (exact.isEmpty()) return null
    return ParsedName(
        country = country, name = s, key = exact, looseKey = loose, hasShift = SHIFT.containsMatchIn(s),
        zone = NameRules.splitZone(s, country).second, callSign = NameRules.callSign(s),
    )
}

/** rules.plain: a name without a country prefix. "TV: X" and "BE One" stay whole. */
private fun plain(raw: String): ParsedName? = parseName("UK: $raw")?.copy(country = null)

/** The prefix of a name: "[BE]", "DE|" or "DE -", for a country that is written short. */
private fun prefixOf(text: String): MatchResult? = BRACKET_PREFIX.find(text) ?: PREFIX.find(text)

// --- what the words of a provider's name say ---------------------------------------------------------------------------

private enum class Shape { RADIO, ALWAYS_ON, EVENTS }

/** live_groups.pattern: radio, round-the-clock lists and event slots, by how the provider writes them. */
private fun shapeOf(name: String, category: String): Shape? = when {
    RADIO.containsMatchIn(category) || RADIO.containsMatchIn(name) && !TV.containsMatchIn(name) -> Shape.RADIO
    ALWAYS.containsMatchIn(category) || ALWAYS.containsMatchIn(name) && groupFromWords(name) != "News" -> Shape.ALWAYS_ON
    EVENT.containsMatchIn(name) || EVENT.containsMatchIn(category) -> Shape.EVENTS
    VERSUS.containsMatchIn(name) && (CLOCK.containsMatchIn(name) || DATE.containsMatchIn(name)) -> Shape.EVENTS
    else -> null
}

/**
 * live_groups.slot: the state of an event slot, or null if the row is not one. The date is the one in the name, and the
 * day of today is taken as today.
 */
private fun eventSlot(name: String, category: String, today: LocalDate): Slot? {
    if (SLOT_EMPTY.containsMatchIn(name)) return Slot.EMPTY
    if (shapeOf(name, category) != Shape.EVENTS) return null
    val day = stampOf(name)
    if (day != null && day.substring(0, 4).toInt() > today.year + 1) return Slot.EMPTY       // a start date in 2098 is filler
    if (SLOT_OVER.containsMatchIn(name) || day != null && day < today.toString()) return Slot.OVER
    if (day != null || CLOCK.containsMatchIn(name) || VERSUS.containsMatchIn(name) || DATE.containsMatchIn(name)) return Slot.EVENT
    if (SLOT_LIVE.containsMatchIn(name)) return Slot.EVENT
    // Only a service name and a number, such as "FLO COLLEGE 57", says nothing. A name without a number is a normal channel.
    return if (DIGIT.containsMatchIn(SLOT_WORD.replace(NameRules.stripDecoration(name), " "))) Slot.UNNAMED else null
}

/** The date in the name as "YYYY-MM-DD", or null. Both the year-first and the day-first forms count. */
private fun stampOf(name: String): String? {
    val g = STAMP.find(name)?.groupValues ?: return null
    return if (g[1].isNotEmpty()) "${g[1]}-${g[2]}-${g[3]}" else "${g[6]}-${g[5].padStart(2, '0')}-${g[4].padStart(2, '0')}"
}

/**
 * The start of an event: the date in the name, otherwise [today], at the time in the name, in [zone]. Null without a time.
 * The date is taken out of the name first, so that no part of it counts as the time.
 */
private fun eventStart(name: String, today: LocalDate, zone: ZoneId): Long? {
    val (day, rest) = NAME_DATE.findAll(name).firstNotNullOfOrNull { dateAndRest(name, it, today) } ?: (today to name)
    val time = clockOf(rest) ?: return null
    return LocalDateTime.of(day, time).atZone(zone).toEpochSecond()
}

/** The day that a match of [NAME_DATE] stands for, and the name without it. Null if it is no date. */
private fun dateAndRest(name: String, match: MatchResult, today: LocalDate): Pair<LocalDate, String>? {
    val (isoYear, _, isoMonth, isoDay, first, separator, second, year, monthName, monthDay) = match.destructured
    val day = when {
        isoYear.isNotEmpty() -> dayOf(isoYear.toInt(), isoMonth.toInt(), isoDay.toInt())
        monthName.isNotEmpty() -> nearest(today, MONTHS.indexOf(monthName.take(3).lowercase()) + 1, monthDay.toInt())
        year.isEmpty() -> nearest(today, second.toInt(), first.toInt())
        else -> dayOf(if (year.length == 2) 2000 + year.toInt() else year.toInt(), second.toInt(), first.toInt())
    } ?: return null
    val rest = name.replaceRange(match.range, " ")
    // "20.10" or "9-10" without a year is a date only if a time stands beside it in the name.
    if (separator.isNotEmpty() && year.isEmpty() && clockOf(rest) == null) return null
    return day to rest
}

private fun dayOf(year: Int, month: Int, day: Int): LocalDate? = runCatching { LocalDate.of(year, month, day) }.getOrNull()

/** The date with this month and day, in the year that puts it nearest to [today]. */
private fun nearest(today: LocalDate, month: Int, day: Int): LocalDate? =
    (today.year - 1..today.year + 1).mapNotNull { dayOf(it, month, day) }.minByOrNull { abs(ChronoUnit.DAYS.between(today, it)) }

/** The first time of the day in the name, "20:45", "20.45", "20h45", "8:45 pm" or "9 pm". */
private fun clockOf(name: String): LocalTime? {
    val g = CLOCK_PARTS.find(name)?.groupValues ?: return null
    return runCatching {
        if (g[1].isNotEmpty()) LocalTime.of(hourOf(g[1].toInt(), g[3]), g[2].toInt())
        else LocalTime.of(hourOf(g[4].toInt(), g[5]), 0)
    }.getOrNull()
}

/** The hour of the day for [hour] with "am", "pm" or nothing behind it. "20:45 pm" stays 20. */
private fun hourOf(hour: Int, half: String): Int =
    if (half.isEmpty() || hour > 12) hour else hour % 12 + if (half.lowercase() == "pm") 12 else 0

private val QUALITY_OF: Map<String, Quality> = mapOf(
    "8k" to Quality.UHD_8K,
    "4k" to Quality.UHD_4K, "uhd" to Quality.UHD_4K, "uhd4k" to Quality.UHD_4K, "3840p" to Quality.UHD_4K, "2160p" to Quality.UHD_4K,
    "fhd" to Quality.FHD, "fullhd" to Quality.FHD, "1080p" to Quality.FHD, "1080i" to Quality.FHD, "1080" to Quality.FHD, "qhd" to Quality.FHD,
    "hd" to Quality.HD, "hdtv" to Quality.HD, "720p" to Quality.HD, "720" to Quality.HD,
    "sd" to Quality.SD, "576p" to Quality.SD, "576i" to Quality.SD, "540p" to Quality.SD, "480p" to Quality.SD, "480i" to Quality.SD,
    "360p" to Quality.SD,
)

/** The highest quality word in the name, such as "4K" or "HD". Quality is ordered from SD to 8K. */
private fun qualityOf(name: String): Quality = NameRules.tokens(name).mapNotNull { QUALITY_OF[it] }.maxOrNull() ?: Quality.NONE

// --- text helpers, as in Python ----------------------------------------------------------------------------------------

/** Python's `\W`: a character that is not a letter, a digit or "_". */
private const val NOT_WORD = "[^\\p{L}\\p{N}_]"

/** Python's `\S`. */
private const val NOT_SPACE = "[^\\s\\p{Z}]"

/** Python's `[^\W_]`: a letter or a digit. */
private const val ALNUM_CHARS = ALNUM

/** rules.BARS: the bar symbols of the providers become "|". */
private const val BAR_SYMBOLS = "\u2503\u2502\u258e\u258f\u2758\u2759\u275a\u2726\u25cf\u25ba\u00bb\u2022"

/** rules.SMALL_CAPS: small capitals become the letters they stand for. */
private val SMALL_CAPS: Map<Char, Char> = ("\u1d00\u0299\u1d04\u1d05\u1d07\ua730\u0262\u029c\u026a\u1d0a\u1d0b\u029f\u1d0d\u0274" +
    "\u1d0f\u1d18\u0280\ua731\u1d1b\u1d1c\u1d20\u1d21\u028f\u1d22").zip("ABCDEFGHIJKLMNOPRSTUVWYZ").toMap()

private fun translateBars(s: String): String = buildString(s.length) { for (c in s) append(if (c in BAR_SYMBOLS) '|' else c) }

private fun translateSmallCaps(s: String): String = buildString(s.length) { for (c in s) append(SMALL_CAPS[c] ?: c) }

private val WORD = Regex(WORD_CHAR)
private val ALNUM_RUNS = Regex("$ALNUM_CHARS+")
private val DIGIT = Regex("\\p{Nd}")
private val TV = Regex("(?<!$WORD_CHAR)tv(?!$WORD_CHAR)", RegexOption.IGNORE_CASE)

/** The start of a word, and the end of one, as Python's `\b` gives them. */
private const val WB = "(?<!$WORD_CHAR)"
private const val WE = "(?!$WORD_CHAR)"

private val SEPARATOR = Regex("^$NOT_WORD*([#=*\\u2550\\u2501-]{2,}).*\\1$NOT_WORD*$")
private val BRACKET_PREFIX = Regex("^$SPACE*[\\[(|]$SPACE*([A-Za-z]{2,3})$SPACE*[\\])|]$SPACE*")
private val PREFIX = Regex("^$NOT_WORD*([A-Za-z]{2,3})$NOT_WORD*?$SPACE*[|:\\-\\u2013\\u2014/]+$SPACE*(?=$NOT_SPACE)")
private val OWN_COUNTRY = Regex("^$NOT_WORD*([A-Z]{2,3})$NOT_WORD*:")
private val NAME_TAG = Regex("^$NOT_WORD*[A-Z0-9][A-Z0-9&+/ \\-]{0,11}:$SPACE*(?=$NOT_SPACE)")
private val COUNTRY_TAG = Regex("^$NOT_WORD*([A-Z]{2,3})(?:$SPACE*\\||$SPACE+[-\\u2013]$SPACE)$SPACE*(?=$NOT_SPACE)")
private val CATEGORY = Regex("^$NOT_WORD*([A-Z0-9]{2,5})$SPACE*\\|$SPACE*(.*)$")
private val BEIN_SPORTS = Regex("(?<=$WORD_CHAR)\u26bd(?=$WORD_CHAR)")
private val BRACKETS = Regex("\\[[^\\]]*\\]")
private val QUALITY_NOTE = Regex(
    "\\((?:[^)]*$WB(?:${NameRules.QUALITY.joinToString("|")})$WE[^)]*)\\)", RegexOption.IGNORE_CASE)
private val SHIFT = Regex("(?:\\+|${WB}plus$SPACE?)([1-9]|2[0-4])$SPACE?h?$|${WB}timeshift$WE", RegexOption.IGNORE_CASE)

private val SLOT_EMPTY = Regex("${WB}no (?:live )?events?$WE|${WB}no (?:game|match)s?$WE", RegexOption.IGNORE_CASE)
private val SLOT_OVER = Regex("^$NOT_WORD*(?:end|ended)$WE$SPACE*\\|", RegexOption.IGNORE_CASE)
private val SLOT_LIVE = Regex("^$NOT_WORD*(?:live|next)$WE$SPACE*\\|", RegexOption.IGNORE_CASE)
private val SLOT_WORD = Regex("${WB}(?:4k|8k|f1|\\p{Nd}+p)$WE", RegexOption.IGNORE_CASE)
private val STAMP = Regex(
    "${WB}(20\\p{Nd}\\p{Nd})-(\\p{Nd}\\p{Nd})-(\\p{Nd}\\p{Nd})$WE|${WB}(\\p{Nd}{1,2})-(\\p{Nd}{1,2})-(20\\p{Nd}\\p{Nd})$WE")
private val CLOCK = Regex(
    "${WB}(?:[01]?\\p{Nd}|2[0-3])[:.h][0-5]\\p{Nd}$WE|${WB}\\p{Nd}{1,2}$SPACE?(?:am|pm)$WE", RegexOption.IGNORE_CASE)
private val CLOCK_PARTS = Regex(
    "${WB}([01]?\\p{Nd}|2[0-3])[:.h]([0-5]\\p{Nd})(?:$SPACE?(am|pm))?$WE|${WB}(\\p{Nd}{1,2})$SPACE?(am|pm)$WE",
    RegexOption.IGNORE_CASE)
private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

/**
 * A date of an event: year first, day first with or without a year, or a month name and a day. The month names are whole
 * words here, so that "Marseille 2" is no date. A day and month may not touch a time: in "11:30-12:30" and "9-10 pm"
 * there is none.
 */
private val NAME_DATE = Regex(
    "$WB(20\\p{Nd}\\p{Nd})([/.-])(\\p{Nd}{1,2})\\2(\\p{Nd}{1,2})$WE" +
        "|$WB(?<!\\p{Nd}[:.h])(\\p{Nd}{1,2})([/.-])(\\p{Nd}{1,2})(?![:h]\\p{Nd}|$SPACE?(?:am|pm)$WE)(?:\\6(20\\p{Nd}\\p{Nd}|\\p{Nd}\\p{Nd})(?![:.h]\\p{Nd}))?$WE" +
        "|$WB(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?" +
        "|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)$SPACE+(\\p{Nd}{1,2})$WE(?![:.h]\\p{Nd})", RegexOption.IGNORE_CASE)
private val DATE = Regex(
    "${WB}\\p{Nd}{1,2}[/.-]\\p{Nd}{1,2}(?:[/.-]\\p{Nd}{2,4})?$WE" +
        "|${WB}(?:mon|tue|wed|thu|fri|sat|sun)[a-z]*$WE" +
        "|${WB}(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*$SPACE+\\p{Nd}{1,2}$WE", RegexOption.IGNORE_CASE)
private val VERSUS = Regex("$NOT_SPACE$SPACE+(?:vs?\\.?|x|@)$SPACE+$NOT_SPACE", RegexOption.IGNORE_CASE)
private val EVENT = Regex(
    "${WB}ppv$WE|${WB}events?$SPACE?(?:only|\\p{Nd}+)$WE|${WB}no event$WE|${WB}live event$WE", RegexOption.IGNORE_CASE)
private val ALWAYS = Regex("${WB}24$SPACE?[/-]$SPACE?7$WE|${WB}24/7$WE", RegexOption.IGNORE_CASE)
private val RADIO = Regex("(?<!$ALNUM_CHARS)radio(?!$ALNUM_CHARS)", RegexOption.IGNORE_CASE)
