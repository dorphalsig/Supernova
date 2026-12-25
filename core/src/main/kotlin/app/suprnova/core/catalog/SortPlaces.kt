package app.suprnova.core.catalog

// Rules that need a list of places (families.py and places.py): local versions of a network, and the states of a local
// channel. The places come from iptv-org's cities and subdivisions.

private val BRACKET = Regex("^(.*?[^\\s\\p{Z}])$SPACE*[\\[(]$SPACE*([^\\])]*[^\\])\\s\\p{Z}])$SPACE*[\\])]$SPACE*$")
private val BROADCASTER = Regex(
    "(?<!$ALNUM)(?:tv|rtv|tele$WORD_CHAR*|antena|canal|kanal$WORD_CHAR*|news|radio|omroep)(?!$ALNUM)|(?<!$WORD_CHAR)[KW][A-Z]{3}(?!$WORD_CHAR)",
    RegexOption.IGNORE_CASE)
/** Towns with these names exist, but at the end of a channel name the word means something else. */
private val NOT_PLACES = setOf("english", "home", "drama", "media", "sport", "action", "family", "life", "music", "news", "kids", "extra", "gold", "rugby")
private val ZONE_WORDS = setOf("east", "eastern", "west", "western", "pacific")
private val FILLER = setOf("tv", "channel", "the", "television", "network")
/** A base of only these words names no network: "CANAL EXTREMADURA", "TV GALICIA". */
internal val GENERIC_WORDS = FILLER +
    setOf("rtv", "canal", "kanal", "kanali", "tele", "radio", "omroep", "regio", "news", "antena", "ici", "super", "hit", "televizija", "1", "2", "3")
/** Words that may stand next to a place without saying anything else. */
private val PLAIN = GENERIC_WORDS +
    setOf("fernsehen", "television", "televisio", "televisione", "telewizja", "regional", "local", "noticias", "24", "h", "int", "internacional")
private val ABBREVIATIONS = mapOf("st" to "saint", "ste" to "sainte", "ft" to "fort", "mt" to "mount")
private val SHORT_NAME = Regex("$SPACE+(?:am|an der|bei|im|ob der|de|del|de la)$SPACE+.*$", RegexOption.IGNORE_CASE)
private val CITY_OF = Regex("^(?:ciudad|heroica|santiago de)$SPACE+", RegexOption.IGNORE_CASE)
private val IN_BRACKETS = Regex("$SPACE*\\(.*\\)")
private val US_CODE = Regex("(?<![A-Z])([A-Z]{2})(?![A-Z])")
private const val BIG_MARKET = 30
private val NOISE = Regex(
    "\\((?:[A-Z]{1,2}|\\p{Nd}+p)\\)|(?<!$WORD_CHAR)(?:D\\p{Nd}+|A3)(?!$WORD_CHAR)", RegexOption.IGNORE_CASE)
private val US_NETWORK = Regex("(?<!$WORD_CHAR)(ABC|CBS|NBC|FOX|CW|PBS|TELEMUNDO|UNIVISION|UNIMAS|MYNETWORK|ION)(?!$WORD_CHAR)", RegexOption.IGNORE_CASE)
private val US_STATION = Regex("(?<!$WORD_CHAR)[KW][A-Z]{2,3}(?:-?(?:DT|TV|CD|LD|LP|D)\\p{Nd}*)?(?!$WORD_CHAR)")
private val NETWORK_BEFORE_NUMBER = Regex("(?<!$WORD_CHAR)(ABC|CBS|NBC|FOX|CW|PBS|ION)(?=\\p{Nd})")
private val NUMBERED = Regex(
    "(?<!$WORD_CHAR)(ABC|CBS|NBC|FOX|CW|PBS|TELEMUNDO|UNIVISION|UNIMAS|ION)$SPACE?\\p{Nd}{1,2}(?!$WORD_CHAR)(?!$SPACE?/)", RegexOption.IGNORE_CASE)
private val NOT_CALLS = setOf("KIDS", "KING", "KISS", "WAR", "WARS", "WEST", "WILD", "WOW", "WORD", "WIN", "WINE", "WAVE", "WNBA", "KICK", "WILL", "KONG")
private val NETWORK_IDS = mapOf("ABC" to "ABC.us", "CBS" to "CBS.us", "NBC" to "NBC.us", "FOX" to "Fox.us", "CW" to "TheCW.us", "PBS" to "PBS.us",
    "ION" to "IonTelevision.us", "TELEMUNDO" to "Telemundo.us", "UNIVISION" to "Univision.us", "UNIMAS" to "UniMas.us", "MYNETWORK" to "MyNetworkTV.us")
private val MARKS = Regex("\\p{M}+")

private fun iso(country: String): String = if (country == "UK") "GB" else country

/** A name from a call sign, such as "KSBW" of "KSBW-DT2". */
private fun callOf(station: String): String = station.substringBefore('-')

/** The US call signs of a name. A word that looks like one counts only in brackets. */
private fun callSigns(text: String, raw: String): List<String> =
    US_STATION.findAll(text).map { it.value }.filter { it !in NOT_CALLS || "($it)" in raw }.toList()

/** A US local station counts as its network: "NBC 8 (KSBW) SALINAS", "WFTV 9 ORLANDO". */
internal class UsStations(reference: ChannelReference, private val index: NameIndex) {
    private val networks: Map<String, String> = NETWORK_IDS.values.map { it.lowercase() }.toSet().let { wanted ->
        reference.channels.filter { it.id.endsWith(".us") && it.id.lowercase() in wanted }.associate { it.id.lowercase() to it.id }
    }

    /** The network's ID, or null. [us]: the provider's country is the US. Otherwise the name must hold a network and a call sign. */
    fun network(raw: String, us: Boolean): String? {
        val name = MARKS.replace(java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKD), "")
        val calls = callSigns(US_NETWORK.replace(name, " "), name)
        val named = US_NETWORK.find(name)
        if (!us && (calls.isEmpty() || named == null)) return null
        val match = NUMBERED.find(name) ?: named.takeIf { calls.isNotEmpty() }
        if (match != null) return networks[NETWORK_IDS.getValue(match.groupValues[1].uppercase()).lowercase()]
        for (call in calls) {
            val stations = index.stations(callOf(call)).filter { it in networks.values }
            if (stations.size == 1) return stations.first()
        }
        return null
    }
}

/** A local version of a network. [sure]: the place is in brackets, or the base is a network with three local versions. */
internal data class Local(val base: String, val place: String, val sure: Boolean)

/** Learns from the provider's list which names are local versions. */
internal class Families(
    rows: List<Pair<String?, String>>,
    reference: ChannelReference,
    private val known: (country: String, name: String) -> String?,
) {
    private val names = HashMap<String, MutableSet<String>>()
    private val codes = HashMap<String, MutableSet<String>>()
    private val notes: Set<Pair<String, String>>
    val networks: Set<Pair<String, String>>

    init {
        for (city in reference.cities) names.getOrPut(city.country) { HashSet() }.add(words(city.name).joinToString(" "))
        for (state in reference.states) {
            names.getOrPut(state.country) { HashSet() }.add(words(state.name).joinToString(" "))
            codes.getOrPut(state.country) { HashSet() }.add(state.code.substringAfterLast('-').lowercase())
        }
        val bases = HashMap<Pair<String, String>, MutableSet<String>>()     // note -> the names before it
        val places = HashMap<Pair<String, String>, MutableSet<String>>()    // name -> the known places after it
        val tails = HashMap<Pair<String, String>, MutableSet<String>>()
        for ((country, name) in rows.toSet()) {
            if (country.isNullOrEmpty()) continue
            BRACKET.matchEntire(name)?.let { match ->
                val base = words(match.groupValues[1]).joinToString(" ")
                val note = words(match.groupValues[2]).joinToString(" ")
                bases.getOrPut(country to note) { HashSet() }.add(base)
                if (has(note, country, short = true)) places.getOrPut(country to base) { HashSet() }.add(note)
            }
            val w = words(name)
            for (k in 1..minOf(4, w.size - 1)) {
                val tail = w.takeLast(k).joinToString(" ")
                if (has(tail, country, short = true)) tails.getOrPut(country to w.dropLast(k).joinToString(" ")) { HashSet() }.add(tail)
            }
        }
        // A note is a place if it follows the same names as known places do.
        notes = bases.filter { (key, after) ->
            val (country, note) = key
            !(note.isNotEmpty() && note.all { it.isDigit() }) && note !in NameRules.QUALITY && after.size >= 5 &&
                after.count { places[country to it].orEmpty().size >= 3 } >= after.size / 2.0
        }.keys
        // A name that appears with three places is a network with local versions.
        networks = tails.filterValues { it.size >= 3 }.keys + places.filterValues { it.size >= 3 }.keys
    }

    private fun has(text: String, country: String, short: Boolean = false): Boolean {
        val t = words(text).joinToString(" ")
        if (t in ZONE_WORDS || t in NOT_PLACES) return false
        return t.length > 2 && t in names[country].orEmpty() || short && t in codes[country].orEmpty() && !t.all { it.isDigit() }
    }

    /** Many towns are called like words, so the rest of the name has to look like a broadcaster. */
    private fun trusted(base: String, country: String): Boolean =
        BROADCASTER.containsMatchIn(base) && ':' !in base || words(base).size < 4 && known(country, base) != null

    /** "AZTECA 7 (ENSENADA)" gives the base and the place, or null. */
    fun split(name: String, country: String?): Local? {
        if (country.isNullOrEmpty()) return null
        val bracket = BRACKET.matchEntire(name)
        if (bracket != null) {
            val (base, note) = bracket.destructured
            val isPlace = has(note, country) || (country to words(note).joinToString(" ")) in notes ||
                (country to words(base).joinToString(" ")) in networks && has(note, country, short = true)
            return if (isPlace) Local(base, note, sure = true) else null
        }
        val parts = splitSpaces(name)
        for (k in minOf(4, parts.size - 1) downTo 1) {
            val tail = parts.takeLast(k).joinToString(" ").trim('-', ' ')
            val base = parts.dropLast(k).joinToString(" ").trim(' ', '-', '|', '/')
            if (words(base).isEmpty() || parts[parts.size - k - 1] in JOINERS) continue
            val network = (country to words(base).joinToString(" ")) in networks
            val trustedPlace = network || !tail.startsWith("&") && !tail.startsWith("/") && trusted(base, country)
            if (has(tail, country, network) && trustedPlace) return Local(base, tail, network)
        }
        return null
    }

    private companion object {
        val JOINERS = setOf("&", "AND", "THE", "OF", "IN")
    }
}

/** The states (ISO 3166-2 codes) of a local channel, with the city where the name or iptv-org gives one. */
internal data class Place(val states: List<String>, val city: String?)

private data class Town(val state: String, val city: String?)

/**
 * Finds the place of a local channel. First answer wins: a US call sign, a regional broadcaster, a place in the name,
 * the broadcast area of its own iptv-org entry.
 */
internal class PlaceFinder(reference: ChannelReference, tables: RuleTables) {
    private val roots = HashMap<String, String>()                             // subdivision -> the region it counts as
    private val stateNames = HashMap<String, HashMap<String, MutableSet<String>>>()
    private val stateCodes = HashMap<String, HashMap<String, String>>()
    private val cityByCode = HashMap<String, Town>()
    private val cities = HashMap<String, HashMap<String, MutableSet<Town>>>()
    private val shortCities = HashMap<String, HashMap<String, MutableSet<Town>>>()
    private val alias = HashMap<Pair<String, String>, Pair<List<String>, String?>>()
    private val broadcasters = HashMap<Pair<String, String>, List<String>>()
    private val onAir = HashMap<Town, Int>()                                  // stations and feeds iptv-org places there
    private val areas = HashMap<String, List<String>>()                       // the reference's own lists where possible
    private val calls = HashMap<String, MutableSet<Town>>()
    private val mapped: Set<String>

    init {
        readStates(reference.states)
        readCities(reference.cities)
        for (row in tables.rows("place-aliases.csv")) {
            val country = iso(row.getValue("country"))
            alias[country to norm(row.getValue("name"))] = statesOf(row, country) to row.getValue("city").ifEmpty { null }
        }
        for (row in tables.rows("regional-broadcasters.csv")) {
            val country = iso(row.getValue("country"))
            broadcasters[country to norm(row.getValue("broadcaster"))] = statesOf(row, country)
        }
        readFeeds(reference.feeds)
        // Where iptv-org knows many station towns, a town without one is a chance hit.
        mapped = onAir.keys.groupingBy { iso(it.state.take(2)) }.eachCount().filterValues { it >= 100 }.keys
    }

    private fun statesOf(row: Map<String, String>, country: String) = row.getValue("states").split(';').map { "$country-$it" }

    private fun readStates(states: List<OrgState>) {
        val parents = states.associate { it.code to it.parent }
        for (state in states) {
            var top = state.code
            while (true) {                                                    // a Spanish province counts as its region
                val parent = parents[top]?.ifEmpty { null } ?: break
                top = if ('-' in parent) parent else "${state.country}-$parent"
            }
            roots[state.code] = top
        }
        for (state in states) {
            val root = roots.getValue(state.code)
            stateNames.getOrPut(state.country) { HashMap() }.getOrPut(norm(state.name)) { LinkedHashSet() }.add(root)
            if (root == state.code) stateCodes.getOrPut(state.country) { HashMap() }[state.code.substringAfter('-').lowercase()] = state.code
        }
    }

    private fun readCities(rows: List<OrgCity>) {
        for (row in rows) {
            val state = row.state?.let { roots[it] ?: it } ?: continue
            val town = Town(state, row.name)
            cityByCode[row.code] = town
            cities.getOrPut(row.country) { HashMap() }.getOrPut(norm(row.name)) { LinkedHashSet() }.add(town)
            val shorter = setOf(SHORT_NAME.replace(IN_BRACKETS.replace(row.name, ""), ""), CITY_OF.replace(row.name, "")) - row.name
            for (short in shorter.map { norm(it) }.filter { it.length > 3 }) {
                shortCities.getOrPut(row.country) { HashMap() }.getOrPut(short) { LinkedHashSet() }.add(town)
            }
        }
    }

    private fun readFeeds(feeds: List<OrgFeed>) {
        for (feed in feeds) {
            val area = feed.broadcastArea
            areas[feed.channel] = areas[feed.channel]?.let { (it + area).distinct() } ?: area
            for (town in area.mapNotNull { cityByCode[it.drop(3)] }.toSet()) onAir.merge(town, 1, Int::plus)
            if (!feed.channel.endsWith(".us")) continue
            val call = (FEED_CALL.find(feed.name) ?: ID_CALL.find(feed.channel))?.groupValues?.get(1) ?: continue
            val towns = calls.getOrPut(call) { LinkedHashSet() }
            towns += area.filter { it.startsWith("ct/US") }.mapNotNull { cityByCode[it.drop(3)] }
            towns += area.filter { it.startsWith("s/US-") }.map { Town(it.drop(2), null) }
        }
    }

    private fun norm(text: String): String = words(text.replace("_", " ")).joinToString(" ") { ABBREVIATIONS[it] ?: it }

    /** One name to a place, or null. [hint]: the states it can lie in. */
    private fun resolve(text: String, country: String, hint: Collection<String> = emptyList()): Place? {
        val t = norm(text)
        if (t.length < 3 || t in NOT_PLACES || t in ZONE_WORDS || t.all { it.isDigit() }) return null
        alias[country to t]?.let { (states, city) -> if (hint.isEmpty() || states.any { it in hint }) return Place(states, city) }
        var towns: Set<Town> = cities[country]?.get(t).orEmpty() + shortCities[country]?.get(t).orEmpty()
        var states: Set<String> = stateNames[country]?.get(t).orEmpty()
        if (hint.isNotEmpty()) {
            towns = towns.filter { it.state in hint }.toSet()
            states = states.filter { it in hint }.toSet()
        }
        if (states.isNotEmpty()) towns = towns.filter { it.state in states && norm(it.city.orEmpty()) == t }.toSet()  // the state, not a town in it
        var found = towns.map { it.state }.toSet() + states
        if (found.size > 1 && states.isEmpty()) {
            towns = withStations(towns)
            found = towns.map { it.state }.toSet()
        }
        if (found.size != 1) return null
        return Place(found.toList(), towns.mapNotNull { it.city }.minByOrNull { it.length })
    }

    /** Of the towns with one name, the one where the stations are. */
    private fun withStations(towns: Set<Town>): Set<Town> {
        val ranked = towns.sortedByDescending { onAir[it] ?: 0 }
        val first = onAir[ranked[0]] ?: 0
        return if (first >= 2 && first >= 2 * (onAir[ranked[1]] ?: 0)) setOf(ranked[0]) else emptySet()
    }

    /** Every run of up to 4 words, the longest first, then from left to right. */
    private fun spans(text: String): Sequence<Span> {
        val w = splitSpaces(norm(text))
        return (minOf(4, w.size) downTo 1).asSequence().flatMap { n ->
            (0..w.size - n).asSequence().filter { it == 0 || w[it - 1] != "of" }       // "DISTRICT OF COLUMBIA" is not Columbia
                .map { Span(w.subList(it, it + n).joinToString(" "), it, it + n, w) }
        }
    }

    private data class Span(val text: String, val from: Int, val to: Int, val words: List<String>)

    private fun first(text: String, country: String, hint: Collection<String> = emptyList()): Place? =
        spans(text).firstNotNullOfOrNull { resolve(it.text, country, hint) }

    /** "NBC 8 (KSBW) SALINAS", "LOUISVILLE, KY WAVE NBC 3", "FOX NET [MINOT ND]". */
    private fun station(name: String): Place? {
        val rest = US_NETWORK.replace(NETWORK_BEFORE_NUMBER.replace(NameRules.stripDecoration(name), "$1 "), " ")
        val signs = callSigns(rest, name).map { callOf(it) }
        val homes: Set<Town> = signs.firstNotNullOfOrNull { calls[it]?.takeIf { towns -> towns.isNotEmpty() } }.orEmpty()
        val homeStates = homes.map { it.state }.toSet()
        var cleaned = rest
        if (signs.isNotEmpty()) {
            val spaced = COLON.replace(rest, " , ")
            cleaned = US_STATION.replace(spaced) { m -> if ("(${m.value})" !in name && callOf(m.value) !in calls) m.value else " " }
        }
        val clean = splitSpaces(NOISE.replace(cleaned, " ")).filter { it.trim('(', ')', '[', ']', ',').lowercase() !in NameRules.QUALITY }
            .joinToString(" ")
        // A state written next to the town settles it: "MINOT ND", "LUBBOCK/TEXAS".
        val usCodes = stateCodes["US"].orEmpty()
        val written = US_CODE.findAll(clean).mapNotNull { usCodes[it.value.lowercase()] }.toList().ifEmpty {
            spans(clean).filter { it.text != "new york" && it.text != "washington" }
                .mapNotNull { stateNames["US"]?.get(it.text)?.singleOrNull() }.toList()
        }
        if (written.isNotEmpty()) first(clean, "US", written.take(1))?.let { return it }
        if (homeStates.isNotEmpty()) first(clean, "US", homeStates)?.let { return it }
        val got = first(clean, "US")
        if (got != null && (homeStates.isEmpty() && written.isEmpty() || isLargeMarket(got))) return got     // named after a large town
        if (homeStates.size == 1) return Place(homeStates.toList(), homes.first().city.takeIf { homes.size == 1 && got == null })
        return written.firstOrNull()?.let { Place(listOf(it), null) }
    }

    /** A large TV market, and iptv-org knows no station in another town of this name. */
    private fun isLargeMarket(got: Place): Boolean {
        val own = Town(got.states[0], got.city)
        val others = cities["US"]?.get(norm(got.city.orEmpty())).orEmpty() - own
        return (onAir[own] ?: 0) >= BIG_MARKET && others.none { (onAir[it] ?: 0) > 0 }
    }

    /** [name] without the provider's prefix. [channel] is the iptv-org ID of its own entry, [usStation] that it is one of a US network. */
    fun find(
        name: String, country: String?, channel: String?, usStation: Boolean,
        knownNetwork: (String) -> Boolean, knownChannel: (String) -> Boolean,
    ): Place? {
        if (country.isNullOrEmpty()) return null
        if (usStation) return station(name)
        val bare = NameRules.stripDecoration(name)
        regionalBroadcaster(norm(bare), country)?.let { return it }
        val bracket = BRACKET.matchEntire(bare)
        if (bracket != null) {
            val note = bracket.groupValues[2]                                  // "FOX NET [MINOT ND]"
            return resolve(note, country) ?: if (country == "US") station(note) else null
        }
        afterChannel(bare, country, knownChannel)?.takeIf { hasStation(it, country) }?.let { return it }
        return inName(bare, country, knownNetwork) ?: ownArea(channel, country)
    }

    private fun regionalBroadcaster(name: String, country: String): Place? {
        val head = broadcasters.keys.filter { (c, b) -> c == country && (name == b || name.startsWith("$b ")) }
            .maxByOrNull { it.second.length } ?: return null
        val states = broadcasters.getValue(head)
        val rest = name.substring(head.second.length).trim()
        return first(rest, country, states) ?: byCode(rest, country, states) ?: first(name, country, states) ?: Place(states, null)
    }

    private fun inName(name: String, country: String, knownNetwork: (String) -> Boolean): Place? {
        for ((text, from, to, w) in spans(name)) {
            val rest = (w.subList(0, from) + w.subList(to, w.size)).filter { it !in NameRules.QUALITY }
            if (rest.isEmpty() || from > 0 && to < w.size) continue
            val others = rest.joinToString(" ")
            val plain = PLAIN.containsAll(rest)
            val nextToBroadcaster = plain && (BROADCASTER.containsMatchIn(others) || rest != listOf("the") && "fernsehen" in rest)
            if (!nextToBroadcaster && !(from > 0 && knownNetwork(others))) continue
            resolve(text, country)?.takeIf { hasStation(it, country) }?.let { return it }
        }
        return null
    }

    private fun hasStation(got: Place, country: String): Boolean =
        got.city == null || country !in mapped || (onAir[Town(got.states[0], got.city)] ?: 0) > 0

    /** "SAT.1 NIEDERSACHSEN / BREMEN": the first words are a channel of this country, all others are places. */
    private fun afterChannel(name: String, country: String, known: (String) -> Boolean): Place? {
        val w = splitSpaces(name)
        for (k in w.size - 1 downTo 1) {
            val tail = w.drop(k).joinToString(" ")
            val places = PLACE_SEPARATORS.firstNotNullOfOrNull { separator ->
                val found = tail.split(separator).map { resolve(it, country) }
                found.filterNotNull().takeIf { it.size == found.size }
            } ?: continue
            if (known(w.take(k).joinToString(" "))) {
                return Place(places.flatMap { it.states }.distinct(), places[0].city.takeIf { places.size == 1 })
            }
        }
        return null
    }

    private fun byCode(text: String, country: String, states: List<String>): Place? =
        splitSpaces(text).firstNotNullOfOrNull { word -> stateCodes[country]?.get(word)?.takeIf { it in states } }
            ?.let { Place(listOf(it), null) }

    private fun ownArea(channel: String?, country: String): Place? {
        val area = areas[channel].orEmpty().distinct()
        if (area.isEmpty() || area.any { !it.startsWith("s/") && !it.startsWith("ct/") }) return null
        val towns = area.mapNotNull { cityByCode[it.drop(3)] }.toSet()
        val states = towns.map { it.state } + area.filter { it.startsWith("s/") }.map { roots[it.drop(2)] ?: it.drop(2) }
        val distinct = states.toSortedSet()
        if (distinct.isEmpty() || distinct.size > 4 || distinct.any { !it.startsWith("$country-") }) return null
        return Place(distinct.toList(), towns.singleOrNull()?.city?.takeIf { area.size == 1 })
    }

    private companion object {
        val FEED_CALL = Regex("^([KW][A-Z]{2,3})(?!$WORD_CHAR)")
        val ID_CALL = Regex("^([KW][A-Z]{2,3})(?:TV|DT|CD|LD)?\\p{Nd}")
        val COLON = Regex("(?<=[^\\s\\p{Z}]):")
        val PLACE_SEPARATORS = listOf(Regex("$SPACE*[/,]$SPACE*"), Regex("$SPACE*[-/,]$SPACE*"))
    }
}
