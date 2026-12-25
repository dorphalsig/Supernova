package app.suprnova.core.catalog

import app.suprnova.core.common.CountryState
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Topic
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("catalog")

/** The topic of each group of the scripts. Adult is OTHER with the adult mark. */
private val TOPICS = mapOf(
    "Entertainment" to Topic.ENTERTAINMENT, "Movies" to Topic.MOVIES, "Sports" to Topic.SPORTS, "News" to Topic.NEWS,
    "Kids" to Topic.KIDS, "Documentary" to Topic.DOCUMENTARY, "Lifestyle" to Topic.LIFESTYLE, "Music" to Topic.MUSIC,
    "Religion" to Topic.RELIGION, "Shopping" to Topic.SHOPPING, "24/7" to Topic.ALWAYS_ON, "Local" to Topic.LOCAL,
    "Unsorted" to Topic.OTHER, "Adult" to Topic.OTHER,
)
private val SLOT_NUMBER = Regex("$SPACE*(?<!$WORD_CHAR)\\p{Nd}+(?=$SPACE*(?:[:|-]|$))")

/**
 * Gives each listing its topic, place and theme. The answers are in the order of [channels], separator rows included.
 * Only normal channels take part in the rules that count over the list.
 */
internal fun RealChannelRules.sortChannels(channels: List<CleanChannel>, seriesTitles: List<SeriesTitle>): List<SortedChannel> {
    log.info("Sorting {} channels", channels.size)
    val titles = showTitles(seriesTitles)
    val normal = channels.filter { it.isNormal }
    val rows = normal.map { Row(it.country, it.area, checkNotNull(it.parsed), it.raw.name, it.raw.category) }
    log.debug("Sorting {} normal channels by their names", rows.size)
    val found = Sorter(reference, index, tables, rows, titles).sort()
    val context = SortContext(this, titles)
    var next = 0
    val result = channels.map { if (it.isNormal) context.channel(it, found[next++]) else context.special(it) }
    log.info("Sorted {} channels", result.size)
    return result
}

private val CleanChannel.isNormal: Boolean get() = kind == CleanChannel.Kind.CHANNEL && !raw.isRadio

/** What is needed to turn the answer of the rules into a [SortedChannel]. */
private class SortContext(private val rules: RealChannelRules, private val titles: Map<String, String>) {
    private val stateNames = rules.reference.states.associate { it.code to it.name }
    private val logos = rules.reference.logos.groupBy { it.channel }
    private val feeds = rules.reference.feeds.associateBy { it.channel to it.id }

    fun channel(clean: CleanChannel, found: Sorted): SortedChannel {
        val topic = TOPICS.getValue(found.group)
        val channel = found.channel?.let { rules.index.channel(it) }
        val adult = isAdult(clean) || found.group == "Adult" || channel != null && (channel.isNsfw || "xxx" in channel.categories)
        val base = SortedChannel(
            clean = clean,
            topic = topic,
            states = found.place?.states.orEmpty().sorted().map { CountryState(it, stateNames[it] ?: it) },
            isLocal = found.place != null,
            theme = null,
            alwaysOnTopic = null,
            adult = adult,
            iptvOrgChannel = found.channel,
            matchIsSuggestion = found.guess,
            kids = found.kids,
            logo = found.own?.let { logo(it, clean.feed) },
            sport = if (topic == Topic.SPORTS) sport(clean, "", emptyList()) else null,
        )
        return if (topic == Topic.ALWAYS_ON) alwaysOn(base) else base
    }

    /** A separator, radio, 24/7 or event row: its kind says the topic. */
    fun special(clean: CleanChannel): SortedChannel {
        val topic = when {
            clean.kind == CleanChannel.Kind.SEPARATOR -> Topic.OTHER
            clean.kind == CleanChannel.Kind.EVENT_SLOT -> if (clean.slot == Slot.UNNAMED) Topic.UNNAMED_SLOT else Topic.EVENT_SLOT
            clean.kind == CleanChannel.Kind.RADIO || clean.raw.isRadio -> Topic.RADIO
            else -> Topic.ALWAYS_ON
        }
        val sport = if (clean.kind == CleanChannel.Kind.EVENT_SLOT) {
            sport(clean, SLOT_NUMBER.replaceFirst(clean.raw.name, ""), listOf(clean.raw.category))
        } else {
            null
        }
        val base = SortedChannel(clean, topic, emptyList(), false, null, null, isAdult(clean), null, false, false, null, sport)
        return if (topic == Topic.ALWAYS_ON) alwaysOn(base) else base
    }

    private fun isAdult(clean: CleanChannel) = clean.raw.providerAdult || groupFromWords(clean.raw.category) == "Adult"

    private fun alwaysOn(channel: SortedChannel): SortedChannel {
        val name = channel.clean.cleanName
        val chip = alwaysOnChip(name, channel.clean.raw.category, titles)
        return channel.copy(theme = alwaysOnTheme(name, titles), alwaysOnTopic = chip?.let { TOPICS.getValue(it) })
    }

    private fun sport(clean: CleanChannel, title: String, genres: List<String>) =
        rules.sports.find(title, genres, clean.cleanName, clean.country, "")

    /** The logo of the iptv-org feed that fits [wanted], otherwise one without a feed. An empty [wanted] is the main feed. */
    private fun logo(channel: String, wanted: Feed): String? {
        val own = logos[channel] ?: return null
        val org = rules.index.channel(channel)
        val fitting = own.firstOrNull { logo ->
            val feed = logo.feed?.let { feeds[channel to it] } ?: return@firstOrNull false
            if (wanted == Feed(null, null)) feed.isMain else feedOf("${org?.name.orEmpty()} ${feed.name}", org?.country) == wanted
        }
        return (fitting ?: own.firstOrNull { it.feed == null })?.url
    }
}
