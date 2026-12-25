package app.suprnova.core.catalog

import java.io.File
import java.io.InputStream
import java.text.Normalizer
import java.util.regex.Pattern
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("catalog")

/**
 * The iptv-org reference of one download. Logos, countries, cities and states are read on first use, so a sorting
 * that needs none of them keeps no memory of them.
 */
class ChannelReference(val version: Long,                                   // UTC seconds of the download. 0 for EMPTY
                       val channels: List<OrgChannel>, val feeds: List<OrgFeed>,
                       private val logosLoader: Lazy<List<OrgLogo>>, val regions: Map<String, Set<String>>,
                       private val countriesLoader: Lazy<List<OrgCountry>>, private val citiesLoader: Lazy<List<OrgCity>>,
                       private val statesLoader: Lazy<List<OrgState>>) {
    val logos: List<OrgLogo> get() = logosLoader.value
    val countries: List<OrgCountry> get() = countriesLoader.value
    val cities: List<OrgCity> get() = citiesLoader.value
    val states: List<OrgState> get() = statesLoader.value

    companion object {
        val EMPTY = ChannelReference(0, emptyList(), emptyList(), lazyOf(emptyList()), emptyMap(), lazyOf(emptyList()),
            lazyOf(emptyList()), lazyOf(emptyList()))
    }
}

data class OrgChannel(val id: String, val name: String, val altNames: List<String>, val country: String, val categories: List<String>,
                      val isNsfw: Boolean, val isClosed: Boolean, val replacedBy: String?)

data class OrgFeed(val channel: String, val id: String, val name: String, val altNames: List<String>, val isMain: Boolean, val broadcastArea: List<String>)

data class OrgLogo(val channel: String, val feed: String?, val inUse: Boolean, val format: String, val url: String)

data class OrgCountry(val code: String, val name: String)

data class OrgCity(val country: String, val state: String?, val code: String, val name: String)

data class OrgState(val country: String, val code: String, val name: String, val parent: String?)

interface ReferenceReader { fun read(folder: File, version: Long): ChannelReference? }              // null: missing, or a column is missing

class RuleTables(private val open: (String) -> InputStream) {               // the shipped CSV files in core/src/main/assets/rules/
    fun rows(file: String): List<Map<String, String>> =
        open(file).use { parseCsv(it.readBytes().toString(Charsets.UTF_8)).rows }
}

interface NameIndex {                                                       // rules.Reference. One is made for each sorting and each guide round
    fun find(name: ParsedName, area: Set<String> = emptySet()): IndexMatch
    fun match(name: ParsedName): IndexMatch
    fun seenIn(channel: String, country: String): Boolean
    fun sameName(name: ParsedName): Set<String>
    fun sharedTypes(name: ParsedName, groups: Map<String, String>): Set<String>
    fun familyTypes(base: String, country: String, groups: Map<String, String>): Set<String>
    fun stations(callSign: String): Set<String>
    fun channel(id: String): OrgChannel?
    fun isActive(id: String): Boolean
}

data class IndexMatch(val channel: String?, val rule: String)               // rule: the reason if channel is null

interface NameIndexMaker { fun make(reference: ChannelReference): NameIndex }

object Areas {                                                              // live_groups.AREA_COUNTRIES
    private fun codes(s: String): Set<String> = s.split(" ").toSet()
    val countries: Map<String, Set<String>> = mapOf(
        "Kurdish" to codes("IQ IR SY TR"),
        "Arabic" to codes("AE BH DJ DZ EG IQ JO KW LB LY MA MR OM PS QA SA SD SO SY TN YE"),
        "South Asia" to codes("AF BD BT IN LK MV NP PK"),
        "Ex-Yugoslavia" to codes("RS HR BA SI MK ME XK"),
        "Latin America" to codes("AR BO BR CL CO CR CU DO EC GT HN MX NI PA PE PR PY SV UY VE"),
        "Africa" to codes("AO BF BI BJ BW CD CF CG CI CM CV DJ DZ EG ER ET GA GH GM GN GQ GW KE KM LR LS LY MA MG ML MR MU MW MZ NA NE NG RE RW " +
            "SC SD SL SN SO SS ST SZ TD TG TN TZ UG ZA ZM ZW"),
        "Caribbean" to codes("AG AI AW BB BL BS CU CW DM DO GD GP HT JM KN KY LC MF MQ MS PR SX TC TT VC VG VI"),
    )
}

/**
 * Reads the iptv-org tables (db_<name>.csv) of one download folder. Channels, feeds and regions are read now; logos,
 * countries, cities and states are read from the same folder when first used.
 *
 * Memory: equal strings and equal lists are shared, and logos that are not in use or are SVG are dropped, because no
 * rule and no picture of the app uses them.
 */
class RealReferenceReader : ReferenceReader {
    override fun read(folder: File, version: Long): ChannelReference? {
        log.info("Reading the iptv-org tables of version {}", version)
        val channels = table(folder, "channels", CHANNEL_COLUMNS) ?: return null
        val feeds = table(folder, "feeds", FEED_COLUMNS) ?: return null
        val regions = table(folder, "regions", "code countries") ?: return null
        for ((name, columns) in PLACE_COLUMNS) {
            if (!hasColumns(folder, name, columns)) return null
        }
        val sharing = Sharing()
        val reference = ChannelReference(
            version = version,
            channels = channels.map {
                OrgChannel(sharing.text(it.getValue("id")), sharing.text(it.getValue("name")), sharing.items(it.getValue("alt_names")),
                    sharing.text(it.getValue("country")), sharing.items(it.getValue("categories")), it.getValue("is_nsfw") == "TRUE",
                    it.getValue("closed").isNotEmpty(), it.getValue("replaced_by").ifEmpty { null }?.let(sharing::text))
            },
            feeds = feeds.map {
                OrgFeed(sharing.text(it.getValue("channel")), sharing.text(it.getValue("id")), sharing.text(it.getValue("name")),
                    sharing.items(it.getValue("alt_names")), it.getValue("is_main") == "TRUE", sharing.items(it.getValue("broadcast_area")))
            },
            logosLoader = lazy { readLogos(folder) },
            regions = regions.associate { sharing.text(it.getValue("code")) to sharing.items(it.getValue("countries")).toSet() },
            countriesLoader = lazy { readCountries(folder) },
            citiesLoader = lazy { readCities(folder) },
            statesLoader = lazy { readStates(folder) },
        )
        log.info("Read {} channels and {} feeds; places and logos load on first use", reference.channels.size, reference.feeds.size)
        return reference
    }

    private fun readLogos(folder: File): List<OrgLogo> {
        val sharing = Sharing()
        val rows = checkNotNull(table(folder, "logos", "channel feed in_use format url"))
        val logos = rows.filter { it.getValue("in_use") == "TRUE" && it.getValue("format") != "SVG" }.map {
            OrgLogo(sharing.text(it.getValue("channel")), it.getValue("feed").ifEmpty { null }?.let(sharing::text), true,
                sharing.text(it.getValue("format")), it.getValue("url"))
        }
        log.info("Read {} logos in use", logos.size)
        return logos
    }

    private fun readCountries(folder: File): List<OrgCountry> {
        val sharing = Sharing()
        return checkNotNull(table(folder, "countries", "name code")).map {
            OrgCountry(sharing.text(it.getValue("code")), it.getValue("name"))
        }
    }

    private fun readCities(folder: File): List<OrgCity> {
        val sharing = Sharing()
        return checkNotNull(table(folder, "cities", "country subdivision code name")).map {
            OrgCity(sharing.text(it.getValue("country")), it.getValue("subdivision").ifEmpty { null }?.let(sharing::text),
                sharing.text(it.getValue("code")), it.getValue("name"))
        }
    }

    private fun readStates(folder: File): List<OrgState> {
        val sharing = Sharing()
        return checkNotNull(table(folder, "subdivisions", "country code name parent")).map {
            OrgState(sharing.text(it.getValue("country")), sharing.text(it.getValue("code")), it.getValue("name"),
                it.getValue("parent").ifEmpty { null }?.let(sharing::text))
        }
    }

    private fun table(folder: File, name: String, columns: String): List<Map<String, String>>? {
        val file = File(folder, "db_$name.csv")
        if (!file.isFile) {
            log.info("Table {} is missing in the download", name)
            return null
        }
        log.debug("Reading {}", file.name)
        val table = parseCsv(file.readText(Charsets.UTF_8))
        val missing = columns.split(' ').filter { it !in table.header }
        if (missing.isNotEmpty()) {
            log.info("Table {} lacks the columns {}", name, missing)
            return null
        }
        return table.rows
    }

    /** Checks only the first line, so that a table read later is known to be complete. */
    private fun hasColumns(folder: File, name: String, columns: String): Boolean {
        val file = File(folder, "db_$name.csv")
        if (!file.isFile) return false.also { log.info("Table {} is missing in the download", name) }
        val header = file.bufferedReader(Charsets.UTF_8).use { it.readLine().orEmpty() } + "\n"
        val missing = columns.split(' ').filter { it !in parseCsv(header).header }
        if (missing.isNotEmpty()) log.info("Table {} lacks the columns {}", name, missing)
        return missing.isEmpty()
    }

    private companion object {
        const val CHANNEL_COLUMNS = "id name alt_names country categories is_nsfw closed replaced_by"
        const val FEED_COLUMNS = "channel id name alt_names is_main broadcast_area"
        val PLACE_COLUMNS = listOf(
            "logos" to "channel feed in_use format url",
            "countries" to "name code",
            "cities" to "country subdivision code name",
            "subdivisions" to "country code name parent",
        )
    }
}

/** Keeps one String and one List for each equal value, while one table is read. */
private class Sharing {
    private val texts = HashMap<String, String>()
    private val lists = HashMap<List<String>, List<String>>()

    fun text(value: String): String = texts.getOrPut(value) { value }

    fun items(value: String): List<String> {
        val items = list(value).map { text(it) }
        return if (items.isEmpty()) emptyList() else lists.getOrPut(items) { items }
    }
}

/** Builds the [NameIndex] of one reference. One index is made for each sorting and each guide round. */
class RealNameIndexMaker : NameIndexMaker {
    override fun make(reference: ChannelReference): NameIndex = ReferenceNames(reference)
}

/**
 * The lookup of rules.Reference: channel names, feeds, areas and call signs, each mapped to the ids of the channels
 * that carry it. Postings are arrays, so each key costs one array, not a set of its own.
 */
internal class Postings(private val map: Map<String, Array<String>>) {
    /** The ids for [key], or an empty list. */
    operator fun get(key: String): List<String> = map[key]?.asList() ?: emptyList()
}

/** Collects ids per key while the index is built; [freeze] turns it into [Postings]. */
internal class PostingsBuilder(private val keys: MutableMap<String, String>) {
    private val map = HashMap<String, MutableSet<String>>()

    /** Adds [id] under [key]. Equal keys of all builders share one String, which saves memory. */
    fun add(key: String, id: String) {
        map.getOrPut(keys.getOrPut(key) { key }) { HashSet() }.add(id)
    }

    fun freeze(): Postings = Postings(map.mapValues { (_, ids) -> ids.toTypedArray() })
}

/** The index of rules.Reference. Only the columns that the rules read are used. */
private class ReferenceNames(reference: ChannelReference) : NameIndex {
    private val channels: Map<String, OrgChannel> = reference.channels.associateBy { it.id }
    private val regions: Map<String, Set<String>> = reference.regions
    private val active: Set<String> = channels.values.filter { !it.isClosed && it.replacedBy == null }.map { it.id }.toSet()
    private val area: Postings
    private val exact: Postings
    private val loose: Postings
    private val soft: Postings
    private val feed: Postings
    private val region: Postings
    private val call: Postings
    private val station: Postings
    private val firstWords: Map<Pair<String, String>, Set<String>> by lazy {
        val map = HashMap<Pair<String, String>, MutableSet<String>>()
        for (id in active) {
            val c = channels.getValue(id)
            for (n in listOf(c.name) + c.altNames) {
                val t = NameRules.tokens(n)
                for (k in 1 until t.size) map.getOrPut(countryOf(id) to t.take(k).joinToString("")) { HashSet() }.add(id)
            }
        }
        map
    }

    init {
        val started = System.nanoTime()
        val keys = HashMap<String, String>()
        val areaB = PostingsBuilder(keys)
        val exactB = PostingsBuilder(keys)
        val looseB = PostingsBuilder(keys)
        val softB = PostingsBuilder(keys)
        val feedB = PostingsBuilder(keys)
        val regionB = PostingsBuilder(keys)
        val callB = PostingsBuilder(keys)
        val stationB = PostingsBuilder(keys)
        for (f in reference.feeds) {
            if (f.channel !in channels) continue
            val m = FEED_STATION.matcher(f.name)
            if (m.lookingAt() && f.channel.endsWith(".us")) stationB.add(checkNotNull(m.group(1)), f.channel)
            for (a in f.broadcastArea) areaB.add(f.channel, a)
            val base = channels.getValue(f.channel).name
            val names = listOf("$base ${f.name}") + f.altNames
            if (!f.isMain) for (n in names) for (k in NameRules.keys(n, true).toList()) feedB.add(k, f.channel)
        }
        for (c in channels.values) {
            for (n in listOf(c.name) + c.altNames) {
                val (e, l) = NameRules.keys(n, true)
                exactB.add(e, c.id)
                looseB.add(l, c.id)
                softB.add(NameRules.softKey(n, true), c.id)
                val w = words(n)
                var k = w.size
                while (k > 1 && NameRules.fold(w[k - 1]) in NameRules.REGION_WORDS) k--
                if (k < w.size) regionB.add(NameRules.keys(w.take(k).joinToString(" "), true).second, c.id)
            }
            val m = CHANNEL_CALL.matcher(c.name)
            if (m.lookingAt() && c.id.endsWith(".us")) callB.add(checkNotNull(m.group(1)), c.id)
        }
        area = areaB.freeze()
        exact = exactB.freeze()
        loose = looseB.freeze()
        soft = softB.freeze()
        feed = feedB.freeze()
        region = regionB.freeze()
        call = callB.freeze()
        station = stationB.freeze()
        log.debug("Name index built for {} active channels in {} ms", active.size, (System.nanoTime() - started) / 1_000_000)
    }

    override fun find(name: ParsedName, area: Set<String>): IndexMatch {
        val names = listOf(name) + NameRules.variants(name.name).mapNotNull { NameRules.plain(it) }
        var last = "no country"
        for ((n, base) in names.withIndex()) {
            val q = base.copy(country = name.country, callSign = if (n == 0) name.callSign else null)
            val country = name.country
            if (!country.isNullOrEmpty()) {
                val (i, why) = match(q).let { it.channel to it.rule }
                if (i != null) return IndexMatch(i, if (n == 0) why else "without the note, $why")
                val own = if (why == "ambiguous") ownName(q, setOf(country)) else null
                if (own != null) return IndexMatch(own, "own name, not an alternative one")
                if (why in setOf("ambiguous", "regional version exists", "call sign unknown")) return IndexMatch(null, why)
                last = why
            }
            val home: Set<String> = if (!country.isNullOrEmpty()) setOf(country) else area
            val steps = listOf(Triple("area", exact, q.key), Triple("area", loose, q.looseKey),
                Triple("soft name", soft, NameRules.softKey(q.name)))
            for ((rule, table, key) in steps) {
                if (key.length < 3 || rule == "area" && !country.isNullOrEmpty()) continue
                val c = table[key].filter { it in active && countryOf(it) in home }
                if (c.size == 1) return IndexMatch(c[0], rule)
                if (c.isNotEmpty()) {
                    val own = ownName(q, home)
                    return if (own != null) IndexMatch(own, "own name, not an alternative one") else IndexMatch(null, "ambiguous")
                }
            }
            if (home.isNotEmpty()) last = "no candidate"
        }
        return IndexMatch(null, if (names.any { sameName(it).isNotEmpty() }) "same name in other countries" else last)
    }

    override fun match(name: ParsedName): IndexMatch {
        val country = name.country
        if (country.isNullOrEmpty()) return IndexMatch(null, "no country")
        name.callSign?.let { sign ->
            val c = call[sign]
            return if (c.size == 1) IndexMatch(c.first(), "call sign") else IndexMatch(null, "call sign unknown")
        }
        val forms = mutableListOf(name.key to name.looseKey)
        val short = NameRules.keys(NameRules.splitZone(name.name, country).first)
        if (short != forms[0]) forms.add(short)
        for (scope in listOf("home", "broadcast")) {
            for ((key, looseKey) in forms) {
                val tables = listOf("exact" to exact[key], "loose" to loose[looseKey], "feed" to feed[key] + feed[looseKey])
                for ((rule, ids) in tables) {
                    var c: List<String> = if (scope == "home") ids.filter { countryOf(it) == country }
                        else ids.filter { seenIn(it, country) }
                    c = c.filter { it in active }.ifEmpty { c }
                    if (scope == "broadcast" && region[looseKey].any { it in active && seenIn(it, country) }) {
                        return IndexMatch(null, "regional version exists")   // Colors (India) or Colors MENA: ask the user
                    }
                    if (c.size == 1) {
                        val new = channels.getValue(c[0]).replacedBy?.split("@")?.first()
                        return IndexMatch(if (new != null && new in channels) new else c[0], "$rule, $scope")
                    }
                    if (c.size > 1) return IndexMatch(null, "ambiguous")
                }
            }
        }
        return IndexMatch(null, "no candidate")
    }

    override fun seenIn(channel: String, country: String): Boolean {
        val iso = if (country == "UK") "GB" else country
        val a = area[channel]
        if (a.any { it.startsWith("s/$iso-") }) return true
        return a.any { it in setOf("c/$country", "c/$iso", "r/WW") } ||
            a.any { it.startsWith("r/") && iso in regions[it.substring(2)].orEmpty() }
    }

    override fun sameName(name: ParsedName): Set<String> =
        (exact[name.key] + loose[name.looseKey]).filter { it in active }.toSet()

    override fun sharedTypes(name: ParsedName, groups: Map<String, String>): Set<String> {
        for (q in listOf(name) + NameRules.variants(name.name).mapNotNull { NameRules.plain(it) }) {
            val c = if (q.looseKey.length >= 3) sameName(q) else emptySet()
            val types = c.map { typesOf(it, groups) }.filter { it.isNotEmpty() }
            if (types.isNotEmpty()) return types.reduce { a, b -> a intersect b }
        }
        return emptySet()
    }

    override fun familyTypes(base: String, country: String, groups: Map<String, String>): Set<String> {
        val types = firstWords[country to NameRules.tokens(base).joinToString("")].orEmpty()
            .map { typesOf(it, groups) }.filter { it.isNotEmpty() }
        return if (types.isEmpty()) emptySet() else types.reduce { a, b -> a intersect b }
    }

    override fun stations(callSign: String): Set<String> = station[callSign].toSet()

    override fun channel(id: String): OrgChannel? = channels[id]

    override fun isActive(id: String): Boolean = id in active

    /** The browse groups of a channel's iptv-org categories. Categories without a group are skipped. */
    private fun typesOf(id: String, groups: Map<String, String>): Set<String> =
        channels.getValue(id).categories.mapNotNull { groups[it] }.toSet()

    /** The one active channel of this country whose main name, not an alternative one, is [name]. */
    private fun ownName(name: ParsedName, home: Set<String>): String? =
        exact[name.key].filter {
            it in active && countryOf(it) in home && NameRules.keys(channels.getValue(it).name, true).first == name.key
        }.singleOrNull()

    private fun countryOf(id: String): String = id.substringAfterLast('.').uppercase()

    private fun words(s: String): MutableList<String> = WHITESPACE.split(s.trim()).filter { it.isNotEmpty() }.toMutableList()

    companion object {
        private val FEED_STATION: Pattern = Pattern.compile("([KW][A-Z]{2,3})(?:-(?:TV|DT|CD|LD))?$", Pattern.UNICODE_CHARACTER_CLASS)
        private val CHANNEL_CALL: Pattern = Pattern.compile("([KW][A-Z]{2,3})(?:-?(?:DT|TV|CD|LD))?1? \\d+\\.1$", Pattern.UNICODE_CHARACTER_CLASS)
        private val WHITESPACE: Pattern = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS)
    }
}

/** Parses the rule tables of Suprnova's shipped CSV files. Python's csv module, for the files we ship. */
internal class CsvTable(val header: List<String>, val rows: List<Map<String, String>>)

internal fun parseCsv(text: String): CsvTable {
    val records = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            quoted -> if (c == '"') {
                if (i + 1 < text.length && text[i + 1] == '"') {
                    field.append('"')
                    i++
                } else {
                    quoted = false
                }
            } else {
                field.append(c)
            }
            c == '"' && field.isEmpty() -> quoted = true
            c == ',' -> {
                row.add(field.toString())
                field.setLength(0)
            }
            c == '\n' -> {
                row.add(field.toString())
                field.setLength(0)
                records.add(row)
                row = ArrayList()
            }
            c == '\r' -> Unit
            else -> field.append(c)
        }
        i++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) {
        row.add(field.toString())
        records.add(row)
    }
    if (records.isEmpty()) return CsvTable(emptyList(), emptyList())
    val header = records[0]
    val rows = ArrayList<Map<String, String>>(records.size)
    for (r in records.subList(1, records.size)) {
        if (r.size == 1 && r[0].isEmpty()) continue
        rows.add(header.withIndex().associate { (k, name) -> name to r.getOrElse(k) { "" } })
    }
    return CsvTable(header, rows)
}

private fun list(s: String): List<String> = s.split(';').filter { it.isNotEmpty() }

/**
 * The name rules that the index needs, from rules.py: fold, tokens, keys, soft_key, variants, split_zone and plain.
 * Python's regular expressions are unicode-aware, so every pattern here uses UNICODE_CHARACTER_CLASS.
 */
internal object NameRules {
    val QUALITY: Set<String> = setOf(
        "4k", "8k", "uhd", "fhd", "qhd", "hd", "sd", "hdr", "hevc", "h264", "h265", "x265", "avc", "raw", "lq", "hq",
        "uhd4k", "fullhd", "hdtv", "50fps", "60fps", "vip", "backup", "bkp", "multi", "dolby", "3840p", "2160p",
        "1080p", "1080i", "1080", "720p", "720", "576p", "576i", "540p", "480p", "480i", "360p",
    )
    private val REFERENCE_KEEP = setOf("4k", "8k", "uhd")
    private val NUMBER_WORDS = mapOf("one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6",
        "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10")
    private val ZONES = mapOf("east" to "east", "eastern" to "east", "west" to "west", "western" to "west", "pacific" to "west")
    val REGION_WORDS: Set<String> = setOf("europe", "european", "asia", "africa", "latinamerica", "latin", "america", "international",
        "global", "central", "eastern", "middle", "east", "mena", "balkan", "balkans", "nordic", "adria", "world")
    private val COUNTRY_WORDS: Map<String, Set<String>> = mapOf("UK" to setOf("uk"), "US" to setOf("us", "usa"),
        "DE" to setOf("germany", "deutschland", "de"), "FR" to setOf("france", "fr"), "ES" to setOf("spain", "espana"),
        "IT" to setOf("italy", "italia"), "PL" to setOf("poland", "polska", "pl"), "TR" to setOf("turkey", "turkiye"),
        "IN" to setOf("india"), "NL" to setOf("netherlands", "nederland"), "CA" to setOf("canada"), "BR" to setOf("brasil", "brazil"),
        "PT" to setOf("portugal"), "AT" to setOf("austria"), "MX" to setOf("mexico"))
    private val FILLER = setOf("tv", "channel", "the", "television", "network")
    private val JOINING = setOf("and", "et", "und", "y", "e", "og", "och", "en", "ve", "i")
    private const val BARS = "\u2503\u2502\u258e\u258f\u2758\u2759\u275a\u2726\u25cf\u25ba\u00bb\u2022"
    private val SMALL_CAPS: Map<Char, Char> = ("\u1d00\u0299\u1d04\u1d05\u1d07\ua730\u0262\u029c\u026a\u1d0a\u1d0b\u029f\u1d0d\u0274" +
        "\u1d0f\u1d18\u0280\ua731\u1d1b\u1d1c\u1d20\u1d21\u028f\u1d22").zip("ABCDEFGHIJKLMNOPRSTUVWYZ").toMap()
    private val SHIFT = Pattern.compile("(?:\\+|\\bplus\\s?)([1-9]|2[0-4])\\s?h?$|\\btimeshift\\b",
        Pattern.UNICODE_CHARACTER_CLASS or Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
    private val CALLSIGN = Pattern.compile("\\(([KW][A-Z]{2,3})\\)", Pattern.UNICODE_CHARACTER_CLASS)
    private val SEPARATOR = Pattern.compile("^\\W*([#=*\\u2550\\u2501-]{2,}).*\\1\\W*$", Pattern.UNICODE_CHARACTER_CLASS)
    private val WORD = Pattern.compile("\\w", Pattern.UNICODE_CHARACTER_CLASS)
    private val WORD_TOKEN = Pattern.compile("[^\\W_]+", Pattern.UNICODE_CHARACTER_CLASS)
    private val PLUS_AFTER_WORD = Pattern.compile("(?<=\\w)\\s*\\+(?!\\s*\\d)", Pattern.UNICODE_CHARACTER_CLASS)
    private val PLUS_DIGIT = Pattern.compile("\\+(\\d)", Pattern.UNICODE_CHARACTER_CLASS)
    private val BRACKETED = Pattern.compile("\\s*[\\[(][^\\])]*[\\])]\\s*", Pattern.UNICODE_CHARACTER_CLASS)
    private val BRACKETS = Pattern.compile("\\[[^\\]]*\\]", Pattern.UNICODE_CHARACTER_CLASS)
    private val QUALITY_NOTE = Pattern.compile(
        "\\((?:[^)]*\\b(?:${QUALITY.joinToString("|")})\\b[^)]*)\\)", Pattern.UNICODE_CHARACTER_CLASS or Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
    private val WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS)
    private val ZONE_SPLIT = Pattern.compile("[\\s\\-()]+", Pattern.UNICODE_CHARACTER_CLASS)

    fun fold(s: String): String {
        val n = Normalizer.normalize(s.replace("\u00df", "ss"), Normalizer.Form.NFKD).lowercase()
        return buildString { for (c in n) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) append(c) }
    }

    fun tokens(s: String): List<String> {
        var t = fold(s).replace("&", " and ")
        t = PLUS_AFTER_WORD.matcher(t).replaceAll(" plus ")
        t = PLUS_DIGIT.matcher(t).replaceAll(" plus \$1")
        return WORD_TOKEN.matcher(t).results().map { it.group() }.toList()
    }

    /** Exact key and loose key. The loose key ignores filler words and writes numbers as digits. */
    fun keys(name: String, reference: Boolean = false): Pair<String, String> {
        val drop = if (reference) QUALITY - REFERENCE_KEEP else QUALITY
        val t = tokens(name).filter { it !in drop }
        val loose = t.filter { it !in FILLER }.joinToString("") { NUMBER_WORDS[it] ?: it }
        val exact = t.joinToString("")
        return exact to (if (loose.length >= 3 && !loose.all { it.isDigit() }) loose else exact)
    }

    /** Weaker than the loose key: no joining words, and "sports" is "sport". */
    fun softKey(name: String, reference: Boolean = false): String {
        val drop = if (reference) QUALITY - REFERENCE_KEEP else QUALITY
        return tokens(name).filter { it !in drop && it !in FILLER && it !in JOINING }
            .joinToString("") { val w = NUMBER_WORDS[it] ?: it; if (w == "sports") "sport" else w }
    }

    /** The name without notes in brackets and without a time shift. */
    fun variants(name: String): List<String> {
        val bare = BRACKETED.matcher(name).replaceAll(" ").trim()
        val out = listOf(bare, SHIFT.matcher(name).replaceAll("").trim(), SHIFT.matcher(bare).replaceAll("").trim())
        return out.filter { it.isNotEmpty() && it != name }.distinct()
    }

    /** Takes a trailing feed word ("HBO HD - East" gives "HBO" and east) and a trailing country word off. */
    fun splitZone(name: String, country: String?): Pair<String, String?> {
        val w = ZONE_SPLIT.split(name).filter { it.isNotEmpty() }.toMutableList()
        var zone: String? = null
        while (w.size > 1) {
            val last = fold(w.last())
            when {
                last == "feed" || last in QUALITY -> w.removeAt(w.lastIndex)
                (country == "US" || country == "CA") && last in ZONES -> {
                    zone = ZONES[last]
                    w.removeAt(w.lastIndex)
                }
                country != null && last in COUNTRY_WORDS[country].orEmpty() -> w.removeAt(w.lastIndex)
                else -> break
            }
        }
        return w.joinToString(" ") to zone
    }

    /**
     * rules.plain: a name without a country prefix, or null for a separator row or a name without a key.
     * It is parse("UK: " + name) with the prefix taken off, which only changes the country.
     */
    fun plain(raw: String): ParsedName? {
        val cleaned = translate(raw)
        if (SEPARATOR.matcher(cleaned).find() || !WORD.matcher(cleaned).find()) return null
        var s = stripDecoration(cleaned)
        s = BRACKETS.matcher(s).replaceAll(" ")
        s = QUALITY_NOTE.matcher(s).replaceAll(" ")
        val words = WHITESPACE.split(s).filter { it.isNotEmpty() && fold(it).trim { c -> c in "()[].,-" } !in QUALITY }
        s = words.joinToString(" ").trim { it == ' ' || it == '-' || it == '|' || it == ':' }
        val (exact, loose) = keys(s)
        if (exact.isEmpty()) return null
        return ParsedName(
            country = null, name = s, key = exact, looseKey = loose, hasShift = SHIFT.matcher(s).find(),
            zone = null, callSign = callSign(s),
        )
    }

    /** The call sign in brackets, such as "(KSBW)". */
    fun callSign(s: String): String? = CALLSIGN.matcher(s).let { if (it.find()) it.group(1) else null }

    /** Badge characters, such as superscript letters, symbols and emoji, become spaces. Letters with accents stay. */
    fun stripDecoration(s: String): String {
        val drop = setOf(Character.MODIFIER_LETTER, Character.OTHER_SYMBOL, Character.MODIFIER_SYMBOL, Character.OTHER_NUMBER,
            Character.FORMAT, Character.NON_SPACING_MARK, Character.PRIVATE_USE).map { it.toInt() }.toSet()
        return buildString {
            s.codePoints().forEach { cp -> if (cp < 128 || Character.getType(cp) !in drop) appendCodePoint(cp) else append(' ') }
        }
    }

    private fun translate(s: String): String = buildString(s.length) {
        for (c in s) append(SMALL_CAPS[c] ?: if (BARS.indexOf(c) >= 0) '|' else c)
    }
}
