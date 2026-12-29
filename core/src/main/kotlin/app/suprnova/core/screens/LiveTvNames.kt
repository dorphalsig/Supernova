package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Topic
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.ScopeCount
import java.text.Collator
import java.util.Locale

// The names and the order of the topics and regions of Live TV, the same on the TV and the tablet.

/** These areas are named after a language, not after a part of the world. */
private val LANGUAGE_AREAS = setOf("Arabic", "Kurdish")

/**
 * The regions of the menu: by name, Everything last.
 *
 * The state does not say which regions are saved. So "All my regions" cannot be offered yet, and all regions stand by name.
 */
@Composable
fun regionsInOrder(offered: List<ScopeCount>): List<Scope> {
    val locale = LocalConfiguration.current.locales[0]
    val named = offered.map { it.scope }.filter { it != Scope.Everything }.map { it to scopeName(ScopeChoice.One(it)) }
    return remember(named, locale) { named.sortedWith(compareBy(Collator.getInstance(locale)) { it.second }).map { it.first } + Scope.Everything }
}

/** The group of a list in the menu of the topics. A line stands between two groups. */
val ChannelList.group: Int get() = when {
    this !is ChannelList.InTopic -> 0
    topic.number < Topic.LOCAL.number -> 1
    else -> 2
}

/** The name for the test tag. It is the same for each region and chip of a topic. */
val ChannelList.shortName: String get() = when (this) {
    is ChannelList.Favorites -> "favorites"
    is ChannelList.Recent -> "recent"
    is ChannelList.All -> "all"
    is ChannelList.InTopic -> topic.name.lowercase(Locale.ROOT)
}

/** The quality of a channel as it is written beside it. Empty if the name of the channel stated none. */
@Composable
fun qualityName(quality: Quality): String = when (quality) {
    Quality.NONE -> ""
    Quality.SD -> stringResource(R.string.common_quality_sd)
    Quality.HD -> stringResource(R.string.common_quality_hd)
    Quality.FHD -> stringResource(R.string.common_quality_fhd)
    Quality.UHD_4K -> stringResource(R.string.common_quality_4k)
    Quality.UHD_8K -> stringResource(R.string.common_quality_8k)
}

/** The line below the name of a channel: its number and its quality, without a part that is not known. Null without both. */
@Composable
fun channelFacts(number: Int?, quality: Quality): String? {
    val known = qualityName(quality).ifEmpty { null }
    return if (number != null && known != null) stringResource(R.string.common_two_parts, number.toString(), known)
    else number?.toString() ?: known
}

/** The name of a list, as in the menu. */
@Composable
fun listName(list: ChannelList): String = stringResource(
    when (list) {
        is ChannelList.Favorites -> R.string.common_favorites
        is ChannelList.Recent -> R.string.common_recently_watched
        is ChannelList.All -> R.string.common_all_topics
        is ChannelList.InTopic -> when (list.topic) {
            Topic.ENTERTAINMENT -> R.string.common_topic_entertainment
            Topic.MOVIES -> R.string.common_topic_movies
            Topic.SPORTS -> R.string.common_topic_sports
            Topic.NEWS -> R.string.common_topic_news
            Topic.KIDS -> R.string.common_topic_kids
            Topic.DOCUMENTARY -> R.string.common_topic_documentary
            Topic.LIFESTYLE -> R.string.common_topic_lifestyle
            Topic.MUSIC -> R.string.common_topic_music
            Topic.RELIGION -> R.string.common_topic_religion
            Topic.SHOPPING -> R.string.common_topic_shopping
            Topic.LOCAL -> R.string.common_topic_local
            Topic.ALWAYS_ON -> R.string.common_topic_always_on
            Topic.RADIO -> R.string.common_topic_radio
            // Slots are no list of their own.
            Topic.OTHER, Topic.EVENT_SLOT, Topic.UNNAMED_SLOT -> R.string.common_topic_other
        }
    },
)

/** The name of a region, as on the button for the region. */
@Composable
fun scopeName(choice: ScopeChoice): String = when (choice) {
    ScopeChoice.MyRegions -> stringResource(R.string.common_all_my_regions)
    is ScopeChoice.One -> when (val scope = choice.scope) {
        Scope.Everything -> stringResource(R.string.common_everything)
        is Scope.Country -> countryName(scope.code)
        is Scope.Area -> when (scope.name) {
            "Arabic" -> stringResource(R.string.common_area_arabic)
            "South Asia" -> stringResource(R.string.common_area_south_asia)
            "Ex-Yugoslavia" -> stringResource(R.string.common_area_ex_yugoslavia)
            "Latin America" -> stringResource(R.string.common_area_latin_america)
            "Africa" -> stringResource(R.string.common_area_africa)
            "Kurdish" -> stringResource(R.string.common_area_kurdish)
            "Caribbean" -> stringResource(R.string.common_area_caribbean)
            else -> scope.name
        }
    }
}

@Composable
fun countryName(code: String): String = Locale("", code).getDisplayCountry(LocalConfiguration.current.locales[0])

/** Whether a region is called "Region" or "Language". Everything has no kind. */
@Composable
fun scopeKind(scope: Scope): String? = when (scope) {
    Scope.Everything -> null
    is Scope.Country -> stringResource(R.string.live_region)
    is Scope.Area -> stringResource(if (scope.name in LANGUAGE_AREAS) R.string.live_language else R.string.live_region)
}

