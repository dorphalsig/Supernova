package app.suprnova.core.screens

import app.suprnova.core.catalog.Areas
import app.suprnova.core.common.Scope
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.TopicRow

private const val MINE = "mine"

/** The region that Live TV shows. [scopes] are the regions that [choice] stands for. */
internal data class Region(val choice: ScopeChoice, val scopes: List<Scope>)

/** The region of [choice] for this profile. */
internal fun regionOf(choice: ScopeChoice, saved: List<Scope>): Region = when (choice) {
    is ScopeChoice.One -> Region(choice, listOf(choice.scope))
    ScopeChoice.MyRegions -> Region(choice, saved)
}

/** What `last_scope` stores for a choice. */
internal val ScopeChoice.stored: String get() = when (this) {
    is ScopeChoice.One -> scope.key
    ScopeChoice.MyRegions -> MINE
}

/**
 * The region that Live TV opens with: the last one, otherwise the country of the device, otherwise its area, otherwise
 * Everything. Null while [offered] is empty and there is no last one, because the first load then still decides.
 */
internal fun startRegion(profile: Profile, offered: List<ScopeCount>, country: String): Region? {
    val last = profile.lastScope?.let(::choiceOf)?.let { regionOf(it, profile.scopes) }
    // Without saved regions, "All my regions" would show nothing.
    if (last != null && last.scopes.isNotEmpty()) return last
    if (offered.isEmpty()) return null
    val areas = Areas.countries.filterValues { country in it }.keys.map { Scope.Area(it) }
    val scope = (listOf(Scope.Country(country)) + areas).firstOrNull { wanted -> offered.any { it.scope == wanted && it.channels > 0 } }
    return regionOf(ScopeChoice.One(scope ?: Scope.Everything), profile.scopes)
}

/**
 * After a finished load of the channels, a region without channels gives way to the one for no saved region. The saved one
 * stays stored.
 */
internal fun Region.afterLoad(profile: Profile, offered: List<ScopeCount>, country: String): Region {
    val hasChannels = scopes.any { scope -> scope == Scope.Everything || offered.any { it.scope == scope && it.channels > 0 } }
    return if (hasChannels) this else startRegion(profile.copy(lastScope = null), offered, country) ?: this
}

/** The list for a newly chosen region: the same topic if the region has it, otherwise All topics. */
internal fun ChannelList.inRegion(region: Region, topics: List<TopicRow>): ChannelList = when (this) {
    is ChannelList.Favorites, is ChannelList.Recent -> this
    is ChannelList.All -> ChannelList.All(region.scopes)
    is ChannelList.InTopic ->
        if (topics.any { (it.list as? ChannelList.InTopic)?.topic == topic }) ChannelList.InTopic(region.scopes, topic)
        else ChannelList.All(region.scopes)
}

private fun choiceOf(stored: String): ScopeChoice? = when {
    stored == MINE -> ScopeChoice.MyRegions
    stored == Scope.Everything.key -> ScopeChoice.One(Scope.Everything)
    stored.startsWith("c:") -> ScopeChoice.One(Scope.Country(stored.drop(2)))
    stored.startsWith("a:") -> ScopeChoice.One(Scope.Area(stored.drop(2)))
    else -> null
}
