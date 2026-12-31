package app.suprnova.core.storage

import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.cleanName
import app.suprnova.core.catalog.sortKey
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Topic

private const val PLACES_PER_STATE = 10_000_000L
private const val LAST_NUMBER = 9_999_999
private const val WITHOUT_STATE = 999
private val BY_NAME = compareBy<CountryState>({ sortKey(it.name) }, { it.code })
private val SLOT_TOPICS = setOf(Topic.EVENT_SLOT, Topic.UNNAMED_SLOT)

/**
 * Calculates the rows of `live`, as "Rows of live" in the build spec describes them. The place of a state depends on all
 * channels, so this object gets them all: [channels] has the channel that each title takes its topic from.
 *
 * @param areas the countries of each area
 */
internal class LiveRows(channels: List<SortedChannel>, private val areas: Map<String, Set<String>>) {
    private val alphabeticalPlaces = channels
        .sortedWith(compareBy({ sortKey(it.clean.cleanName) }, { it.clean.cleanName }, { it.clean.raw.listing.value }))
        .mapIndexed { place, channel -> channel.clean.raw.listing.value to place }
        .toMap()

    /** For each scope the place of each state in it, by the state's code. */
    private val statePlaces: Map<String, Map<String, Int>> = buildMap<String, MutableSet<CountryState>> {
        for (channel in channels) {
            if (channel.states.isNotEmpty()) scopes(channel).forEach { getOrPut(it) { mutableSetOf() } += channel.states }
        }
    }.mapValues { (_, states) ->
        states.sortedWith(BY_NAME).withIndex().associate { (place, state) -> state.code to place.coerceAtMost(WITHOUT_STATE - 1) }
    }

    /**
     * The rows of one title, all with the ID 0.
     *
     * @param category the provider's ID of the category that counts
     */
    fun of(title: TitleRow, from: SortedChannel, category: String?, guide: GuideOfTitle?): List<LiveRow> {
        val topics = topics(from)
        return scopes(from).flatMap { scope ->
            topics.map { topic ->
                LiveRow(
                    accountId = title.accountId, titleId = title.id, scope = scope, topic = topic.number,
                    place = state(scope, topic, from) * PLACES_PER_STATE +
                        alphabeticalPlaces.getValue(from.clean.raw.listing.value).coerceAtMost(LAST_NUMBER),
                    isMain = topic == from.topic && topic !in SLOT_TOPICS,
                    adult = title.adult, chip = chip(topic, from, category), eventStart = from.clean.eventStart,
                    guideChannelId = guide?.guideChannelId, guideUntil = guide?.guideUntil ?: 0,
                    fillGuideChannelId = guide?.fillGuideChannelId, fillFrom = guide?.fillFrom,
                )
            }
        }
    }

    /** How many rows [of] gives for this channel. */
    fun count(from: SortedChannel): Int = topics(from).size * scopes(from).size

    private fun topics(from: SortedChannel): Set<Topic> = when {
        from.clean.slot == Slot.EMPTY || from.clean.slot == Slot.OVER -> emptySet()
        from.isLocal -> setOf(from.topic, Topic.LOCAL)
        else -> setOf(from.topic)
    }

    private fun scopes(from: SortedChannel): Set<String> = buildSet {
        val country = from.clean.country
        add(Scope.Everything.key)
        if (country != null) add(Scope.Country(country).key)
        from.clean.area?.let { add(Scope.Area(it).key) }
        areas.forEach { (area, countries) -> if (country in countries) add(Scope.Area(area).key) }
    }

    private fun state(scope: String, topic: Topic, from: SortedChannel): Int {
        if (topic != Topic.LOCAL) return 0
        return from.firstState?.let { statePlaces.getValue(scope).getValue(it.code) } ?: WITHOUT_STATE
    }

    private fun chip(topic: Topic, from: SortedChannel, category: String?): String? = when (topic) {
        Topic.LOCAL -> from.firstState?.code
        Topic.ALWAYS_ON -> from.theme
        Topic.OTHER -> category
        Topic.SPORTS, Topic.EVENT_SLOT, Topic.UNNAMED_SLOT -> from.sport?.number?.toString()
        Topic.NEWS -> "local".takeIf { from.isLocal }
        else -> null
    }

    private val SortedChannel.firstState: CountryState? get() = states.minWithOrNull(BY_NAME)
}
