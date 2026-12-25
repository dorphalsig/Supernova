package app.suprnova.core.catalog

import app.suprnova.core.common.CountryState
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Sport
import app.suprnova.core.common.Topic
import java.time.LocalDate
import java.time.ZoneId

// catalog
interface ChannelRules {
    fun clean(raw: List<RawChannel>, today: LocalDate, zone: ZoneId): List<CleanChannel>   // same order. SEPARATOR rows included
    fun sort(channels: List<CleanChannel>, seriesTitles: List<SeriesTitle>): List<SortedChannel>
    fun titles(channels: List<SortedChannel>): List<ChannelTitle>
}

const val CHANNEL_RULES_VERSION = 1

interface ChannelRulesMaker { fun make(reference: ChannelReference): ChannelRules }

data class RawChannel(val listing: ListingId, val name: String, val category: String, val number: Int?, val guideId: String?, val isRadio: Boolean, val providerAdult: Boolean)

data class ParsedName(val country: String?, val name: String, val key: String, val looseKey: String,
                      val hasShift: Boolean, val zone: String?, val callSign: String?)              // rules.Parsed

data class CleanChannel(val raw: RawChannel, val kind: Kind, val parsed: ParsedName?,               // null for SEPARATOR
                        val country: String?, val area: String?, val feed: Feed,
                        val quality: Quality, val slot: Slot, val eventStart: Long?) {
    enum class Kind { CHANNEL, RADIO, ALWAYS_ON, EVENT_SLOT, SEPARATOR }
}

data class Feed(val shift: String?, val zone: String?) {                    // guide_match.feed. shift: "+1", "-2", or "?" for an unknown one
    val key: String get() = listOfNotNull(shift, zone).joinToString(" ")    // as stored in title.feed
}

data class SortedChannel(val clean: CleanChannel, val topic: Topic, val states: List<CountryState>, val isLocal: Boolean, val theme: String?,
                         val alwaysOnTopic: Topic?,                         // KIDS, MOVIES or ENTERTAINMENT for a 24/7 channel
                         val adult: Boolean, val iptvOrgChannel: String?, val matchIsSuggestion: Boolean, val kids: Boolean, val logo: String?, val sport: Sport?)

data class ChannelTitle(val listings: List<ListingId>, val name: String, val sortKey: String, val from: SortedChannel)
