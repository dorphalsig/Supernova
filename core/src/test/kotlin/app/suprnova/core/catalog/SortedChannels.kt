package app.suprnova.core.catalog

import app.suprnova.core.common.CountryState
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Sport
import app.suprnova.core.common.Topic
import app.suprnova.core.parts.FakeNameIndexMaker
import app.suprnova.core.parts.FakeSportRules

/** The real rules without tables. Joining listings to titles needs none. */
val titleRules: ChannelRules =
    RealChannelRules(ChannelReference.EMPTY, FakeNameIndexMaker(), RuleTables { error("no table needed") }, FakeSportRules())

/** A sorted channel with an invented name. */
fun sortedChannel(
    listing: Long, name: String, number: Int? = listing.toInt(), rawName: String = name, kind: CleanChannel.Kind = CleanChannel.Kind.CHANNEL,
    country: String? = "DE", area: String? = null, feed: Feed = Feed(null, null), quality: Quality = Quality.HD, slot: Slot = Slot.NONE,
    eventStart: Long? = null, topic: Topic = Topic.NEWS, states: List<CountryState> = emptyList(), isLocal: Boolean = states.isNotEmpty(),
    theme: String? = null, alwaysOnTopic: Topic? = null, adult: Boolean = false, iptvOrg: String? = null, suggestion: Boolean = false,
    kids: Boolean = false, logo: String? = null, sport: Sport? = null,
): SortedChannel {
    val raw = RawChannel(ListingId(listing), rawName, "", number, null, isRadio = false, providerAdult = false)
    val key = name.lowercase().replace(" ", "")
    val parsed = if (kind == CleanChannel.Kind.SEPARATOR) null else ParsedName(country, name, key, key, feed.shift != null, feed.zone, null)
    val clean = CleanChannel(raw, kind, parsed, country, area, feed, quality, slot, eventStart)
    return SortedChannel(clean, topic, states, isLocal, theme, alwaysOnTopic, adult, iptvOrg, suggestion, kids, logo, sport)
}
