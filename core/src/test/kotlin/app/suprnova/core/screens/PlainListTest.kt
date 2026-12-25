package app.suprnova.core.screens

import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Topic
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.ListFacts
import org.junit.Assert.assertEquals
import org.junit.Test

/** Does a list without guide data show as a plain list, and one with enough of it as a grid? */
class PlainListTest {
    private val scopes = listOf(Scope.Everything)
    private val noGuide = ListFacts(channels = 100, withGuide = 0, guideUntil = null, unnamedSlots = 0)
    private val allGuide = noGuide.copy(withGuide = 100)

    @Test
    fun eachTopic() {
        val alwaysPlain = setOf(Topic.ALWAYS_ON, Topic.RADIO, Topic.OTHER)
        for (topic in Topic.entries) {
            val list = ChannelList.InTopic(scopes, topic)
            assertEquals("$topic with guide", topic in alwaysPlain, isPlainList(list, allGuide))
            assertEquals("$topic without guide", true, isPlainList(list, noGuide))
        }
    }

    @Test
    fun theShareDecidesAtTheLimit() {
        val list = ChannelList.InTopic(scopes, Topic.SPORTS)
        assertEquals(false, isPlainList(list, noGuide.copy(withGuide = 20)))
        assertEquals(true, isPlainList(list, noGuide.copy(withGuide = 19)))
    }

    @Test
    fun favoritesRecentAndAllTopicsAreAlwaysAGrid() {
        for (list in listOf(ChannelList.Favorites(ProfileId(1)), ChannelList.Recent(ProfileId(1)), ChannelList.All(scopes))) {
            assertEquals(false, isPlainList(list, noGuide))
        }
    }

    @Test
    fun theChipAlwaysOnIsPlain() {
        for (topic in listOf(Topic.KIDS, Topic.MOVIES, Topic.ENTERTAINMENT)) {
            assertEquals(true, isPlainList(ChannelList.InTopic(scopes, topic, Chip.AlwaysOn), allGuide))
        }
    }
}
