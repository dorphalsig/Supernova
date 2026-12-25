package app.suprnova.core.catalog

import java.text.Normalizer
import java.util.Locale

/** The iptv-org channel of a listing, if it is certain. A suggestion joins no titles and is not stored. */
internal val SortedChannel.certainChannel: String? get() = iptvOrgChannel.takeUnless { matchIsSuggestion }

/** A name for sorting: small letters without accents, and one space for each run of other characters. */
internal fun sortKey(name: String): String =
    Normalizer.normalize(name.replace("ß", "ss"), Normalizer.Form.NFKD)
        .replace(MARKS, "").lowercase(Locale.ROOT).replace(NO_LETTERS, " ").trim()
        .ifEmpty { name.lowercase(Locale.ROOT) }

private val MARKS = Regex("""\p{M}+""")
private val NO_LETTERS = Regex("""[^\p{L}\p{N}]+""")

/** The keys of the three rules for joining. Listings with equal keys are one title. */
private sealed interface TitleKey {
    data class SameChannel(val channel: String, val feed: Feed) : TitleKey
    data class SameName(val looseKey: String?, val country: String?, val area: String?, val feed: Feed, val kind: CleanChannel.Kind) : TitleKey
    data class Alone(val listing: Long) : TitleKey
}

/** Joins the listings of one account to titles (DEC-20). The titles and the listings of each one come by number, the lowest first. */
internal fun channelTitles(channels: List<SortedChannel>): List<ChannelTitle> {
    val ordered = channels
        .filter { it.clean.kind != CleanChannel.Kind.SEPARATOR }
        .sortedWith(compareBy({ it.clean.raw.number ?: Int.MAX_VALUE }, { it.clean.raw.listing.value }))
    // For each name the one iptv-org channel among its listings. Null if there is none or more than one.
    val channelOfName = ordered.groupBy { nameKey(it.clean) }
        .mapValues { (_, sameName) -> sameName.mapNotNull { it.certainChannel }.distinct().singleOrNull() }
    return ordered.groupBy { titleKey(it, channelOfName) }.values.map { listings ->
        val first = listings.first()
        val name = first.clean.cleanName
        ChannelTitle(listings.map { it.clean.raw.listing }, name, sortKey(name), first)
    }
}

/** The name without prefix and quality. */
internal val CleanChannel.cleanName: String get() = parsed?.name ?: raw.name

private fun nameKey(clean: CleanChannel) = TitleKey.SameName(clean.parsed?.looseKey, clean.country, clean.area, clean.feed, clean.kind)

private fun titleKey(channel: SortedChannel, channelOfName: Map<TitleKey.SameName, String?>): TitleKey {
    val clean = channel.clean
    if (clean.kind == CleanChannel.Kind.EVENT_SLOT) return TitleKey.Alone(clean.raw.listing.value)
    val name = nameKey(clean)
    val known = channel.certainChannel ?: channelOfName[name] ?: return name
    return TitleKey.SameChannel(known, clean.feed)
}
