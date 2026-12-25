package app.suprnova.core.catalog

// The browse group of every normal channel of one provider (sorter.py). It runs over the whole list at once, because
// some rules count over it.

/** A channel row of the list. [code]: its country. [parsed]: its name without prefix and quality. */
internal data class Row(val code: String?, val area: String?, val parsed: ParsedName, val raw: String, val category: String)

/** What the rules found for one row. [channel] is the iptv-org entry, [guess] if it is only a suggestion. */
internal data class Sorted(val group: String, val place: Place?, val channel: String?, val guess: Boolean, val kids: Boolean, val own: String?)

private val GENERAL = Regex(
    "(?<!$ALNUM)(?:general|generale|generalistas|algemeen|allgemein|gjenerale|ogolnotematyczne|vermaak|unterhaltung|γενικος)(?!$ALNUM)")
private const val PACKAGE_FLOOR = 15
private const val PACKAGE_GAIN = 0.15
private const val CATEGORY_VOTES = 10
private const val AGREEMENT = 0.8

/** key to group, where at least [floor] sorted channels exist and 80% of them agree. */
private fun <K> vote(pairs: List<Pair<K, String>>, floor: Int): Map<K, String> =
    pairs.groupBy({ it.first }, { it.second }).mapNotNull { (key, groups) ->
        val (group, count) = groups.groupingBy { it }.eachCount().maxBy { it.value }
        if (groups.size >= floor && count >= AGREEMENT * groups.size) key to group else null
    }.toMap()

/** Sorts [rows]. [titles] is the provider's series list from [showTitles]. */
internal class Sorter(
    reference: ChannelReference,
    private val index: NameIndex,
    tables: RuleTables,
    private val rows: List<Row>,
    private val titles: Map<String, String>,
) {
    private val categories: Map<String, List<String>> = reference.channels.associate { it.id to mainCategories(it.categories) }
    private val listing = ListingNames(tables.rows("listing-names.csv"), index)
    private val finder = PlaceFinder(reference, tables)
    private val stations = UsStations(reference, index)
    private val memo = HashMap<Pair<String, String>, String?>()
    private val families = Families(rows.map { it.code to it.parsed.name }, reference, ::known)
    private val packages = packageWords()
    private val firstWords: Map<Pair<String, String>, List<String>> by lazy { firstWordsOf(reference) }

    /** The first look at a row, without the other rows. */
    private class Look(
        val channel: String?, val network: String?, val networkTypes: Set<String>, val local: Local?, val sameElsewhere: Set<String>, val listed: String?,
    )

    /** The answer of the sources that look at the row alone, then the guesses from its name. */
    private class First(val got: String?, val guesses: List<String?>, val show: Boolean)

    private fun known(country: String, name: String): String? = memo.getOrPut(country to name) {
        NameRules.plain(name)?.let { index.find(it.copy(country = country)).channel }
    }

    private fun categoriesOf(id: String?): List<String> = id?.let { categories[it] }.orEmpty()

    private fun types(id: String?): Set<String> = categoriesOf(id).mapNotNull { IPTV_ORG_GROUPS[it] }.toSet()

    /** The types that all of [ids] show which have any. */
    private fun agreed(ids: Collection<String>): Set<String> =
        ids.map { types(it) }.filter { it.isNotEmpty() }.reduceOrNull { a, b -> a intersect b }.orEmpty()

    // NameIndex.sharedTypes and familyTypes read the categories as they are. The script drops "animation" and "family" first.
    private fun sharedTypes(name: ParsedName): Set<String> {
        for (query in listOf(name) + NameRules.variants(name.name).mapNotNull { NameRules.plain(it) }) {
            val same = if (query.looseKey.length >= 3) index.sameName(query) else emptySet()
            if (same.any { types(it).isNotEmpty() }) return agreed(same)
        }
        return emptySet()
    }

    private fun firstWordsOf(reference: ChannelReference): Map<Pair<String, String>, List<String>> {
        val map = HashMap<Pair<String, String>, MutableSet<String>>()
        for (channel in reference.channels) {
            if (!index.isActive(channel.id)) continue
            val country = channel.id.substringAfterLast('.').uppercase().let { if (it == "UK") "GB" else it }
            for (name in listOf(channel.name) + channel.altNames) {
                val tokens = NameRules.tokens(name)
                for (k in 1 until tokens.size) map.getOrPut(country to tokens.take(k).joinToString("")) { HashSet() }.add(channel.id)
            }
        }
        return map.mapValues { it.value.toList() }
    }

    private class Network(val id: String?, val types: Set<String>, val local: Local?)

    /** The network behind a local version. */
    private fun network(row: Row): Network {
        val local = families.split(row.parsed.name, row.code)
        val station = stations.network(row.raw, row.code == "US")
        if (station != null) return Network(station, types(station).ifEmpty { setOf("Entertainment") }, local)   // some have no category
        if (local == null) return Network(null, emptySet(), null)
        if (GENERIC_WORDS.containsAll(words(local.base))) return Network(null, emptySet(), local)
        val code = checkNotNull(row.code)
        val id = known(code, local.base)
        var types = types(id)
        if (types.isEmpty()) {
            val query = NameRules.plain(local.base)
            types = query?.let { sharedTypes(it.copy(country = code)) }.orEmpty().ifEmpty {
                if (local.sure) agreed(firstWords[code to NameRules.tokens(local.base).joinToString("")].orEmpty()) else emptySet()
            }
        }
        return Network(id, types, local)
    }

    private fun lookUp(row: Row): Look {
        val area = Areas.countries[row.area].orEmpty()
        val match = index.find(row.parsed, area)
        var channel = match.channel
        val network = if (channel != null && "without the note" !in match.rule) Network(null, emptySet(), null) else network(row)
        var networkId = network.id
        var networkTypes = network.types
        if (network.local != null && channel != null) {           // the note was a place: this is the network, not the local channel
            networkId = channel
            networkTypes = types(channel).ifEmpty { networkTypes }
            channel = null
        }
        val listed = if (channel != null || networkId != null) null else listing.find(row.parsed, area)
        val same = if (types(channel).isEmpty()) sharedTypes(row.parsed) else emptySet()
        return Look(channel, networkId, networkTypes, network.local, same, listed)
    }

    private fun firstAnswer(row: Row, look: Look): First {
        val word = groupFromWords(row.parsed.name)
        val show = oneShow(row.parsed.name, titles) != null
        // "FAMILY GUY" is no local version of a channel "Family".
        val networkTypes = if (show && look.channel == null) emptySet() else look.networkTypes
        val series = if (show && word != "Sports" && word != "News") "24/7" else null
        val guesses = listOf(look.sameElsewhere.minOrNull(), series, word)
        val got = types(look.channel).minOrNull() ?: networkTypes.minOrNull() ?: types(look.listed).minOrNull()
            ?: guesses.firstNotNullOfOrNull { it }
        return First(got, guesses, show)
    }

    private fun networkKey(row: Row, local: Local) = row.code to NameRules.fold(local.base)

    fun sort(): List<Sorted> {
        val looks = rows.map { lookUp(it) }
        val firsts = rows.indices.map { firstAnswer(rows[it], looks[it]) }
        val sorted = rows.indices.mapNotNull { i -> firsts[i].got?.let { i to it } }
        val sameName = vote(sorted.map { (i, group) -> (rows[i].let { it.code ?: it.area } to rows[i].parsed.looseKey) to group }, 1)
        val sameNetwork = vote(sorted.mapNotNull { (i, group) -> looks[i].local?.let { networkKey(rows[i], it) to group } }, 1)
        // Not for Entertainment, the group of everything mixed: there the vote was mostly wrong.
        val byCategory = if (rows.none { it.category.isNotEmpty() }) emptyMap()
            else vote(sorted.map { (i, group) -> rows[i].category to group }, CATEGORY_VOTES)
        return rows.indices.map { i ->
            val row = rows[i]
            val look = looks[i]
            val first = firsts[i]
            val local = look.local.takeUnless { first.show }                      // "CSI: MIAMI" is a series, not a place
            val place = if (first.show) null else place(row, look.channel)
            val group = first.got
                ?: (if (types(look.channel).isEmpty()) sameName[(row.code ?: row.area) to row.parsed.looseKey] else null)
                ?: look.local?.takeUnless { types(look.channel).isNotEmpty() || GENERIC_WORDS.containsAll(words(it.base)) }
                    ?.let { sameNetwork[networkKey(row, it)] }
                ?: unpacked(row.area ?: row.code, row.parsed)
                ?: groupFromWords(row.category)
                ?: "Local".takeIf { local != null || place != null }
                ?: byCategory[row.category]?.takeIf { it != "Entertainment" }
                ?: "Entertainment".takeIf { GENERAL.containsMatchIn(NameRules.fold(NameRules.stripDecoration(row.category))) }
                ?: "Unsorted"
            Sorted(
                group = group,
                place = place ?: local?.let { Place(emptyList(), it.place) },
                channel = look.channel ?: look.listed,
                guess = look.channel == null && look.listed != null,
                kids = look.channel != null && "kids" in categoriesOf(look.channel),
                own = look.channel,
            )
        }
    }

    private fun place(row: Row, channel: String?): Place? {
        val us = row.code == "US"
        val station = stations.network(row.raw, us) != null
        return finder.find(
            if (station) row.raw else row.parsed.name, if (station) "US" else row.code, channel, station,
            knownNetwork = { base -> row.code != null && (row.code to base) in families.networks },
            knownChannel = { base -> row.code != null && known(row.code, base) != null },
        )
    }

    /** First words that are a package, not part of the channel: "YES TLC", "HOT NAT GEO WILD". */
    private fun packageWords(): Set<Pair<String?, String>> {
        val groups = HashMap<Pair<String?, String>, MutableSet<String>>()
        for (row in rows) {
            val name = row.parsed.name
            val w = splitSpaces(name)
            for (k in 1..2) {
                if (w.size > k) groups.getOrPut((row.area ?: row.code) to NameRules.fold(w.take(k).joinToString(" "))) { HashSet() }.add(name)
            }
        }
        fun known(name: String) = NameRules.plain(name)?.let { index.sameName(it).isNotEmpty() } == true
        return groups.filter { (key, names) ->
            val head = splitSpaces(key.second)
            if (names.size < PACKAGE_FLOOR || GENERIC_HEADS.containsAll(head) || key.second.length < 3) return@filter false
            val with = names.count { known(it) }.toDouble() / names.size
            val without = names.count { known(splitSpaces(it).drop(head.size).joinToString(" ")) }.toDouble() / names.size
            without >= with + PACKAGE_GAIN && without >= 0.3
        }.keys
    }

    private fun unpacked(region: String?, name: ParsedName): String? {
        val w = splitSpaces(name.name)
        for (k in 2 downTo 1) {
            if (w.size <= k || (region to NameRules.fold(w.take(k).joinToString(" "))) !in packages) continue
            val types = NameRules.plain(w.drop(k).joinToString(" "))?.let { sharedTypes(it) }.orEmpty()
            if (types.isNotEmpty()) return types.min()
        }
        return null
    }

    private companion object {
        val GENERIC_HEADS = setOf("tv", "channel", "the", "television", "network")
    }
}
