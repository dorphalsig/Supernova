package app.suprnova.core.parts

import app.suprnova.core.catalog.CleanChannel
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.IndexMatch
import app.suprnova.core.catalog.ParsedName
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Sport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Each fake of the catalog interfaces returns what the test sets and records its calls. */
class CatalogFakesTest {
    private val name = ParsedName(null, "news", "news", "news", false, null, null)
    private val today = LocalDate.of(2026, 12, 25)
    private val zone = ZoneId.of("UTC")

    @Test
    fun channelRules() {
        val calls = Calls()
        val fake = FakeChannelRules(calls)
        calls.set("clean", emptyList<CleanChannel>())
        calls.set("sort", emptyList<SortedChannel>())
        calls.set("titles", emptyList<ChannelTitle>())
        assertEquals(emptyList<CleanChannel>(), fake.clean(listOf(RawChannel(ListingId(1), "a", "c", null, null, false, false)), today, zone))
        fake.sort(emptyList(), listOf(SeriesTitle("t", null)))
        fake.titles(emptyList())
        assertEquals(listOf("clean", "sort", "titles"), calls.names())
        assertNoAnswer("clean") { FakeChannelRules().clean(emptyList(), today, zone) }
    }

    @Test
    fun channelRulesMaker() {
        val calls = Calls()
        val rules = FakeChannelRules()
        calls.set("make", rules)
        assertSame(rules, FakeChannelRulesMaker(calls).make(ChannelReference.EMPTY))
        assertEquals(listOf("make"), calls.names())
        assertNoAnswer("make") { FakeChannelRulesMaker().make(ChannelReference.EMPTY) }
    }

    @Test
    fun referenceReader() {
        val calls = Calls()
        calls.set("read", null)
        assertNull(FakeReferenceReader(calls).read(File("."), 1L))
        assertEquals(listOf("read"), calls.names())
        assertNoAnswer("read") { FakeReferenceReader().read(File("."), 1L) }
    }

    @Test
    fun nameIndex() {
        val calls = Calls()
        val fake = FakeNameIndex(calls)
        calls.set("find", IndexMatch(null, "none"))
        calls.set("match", IndexMatch("x", "rule"))
        calls.set("seenIn", true)
        calls.set("sameName", setOf("a"))
        calls.set("sharedTypes", setOf("b"))
        calls.set("familyTypes", setOf("c"))
        calls.set("stations", setOf("d"))
        calls.set("channel", null)
        calls.set("isActive", false)
        assertNull(fake.find(name).channel)
        assertEquals("x", fake.match(name).channel)
        assertTrue(fake.seenIn("c", "DE"))
        assertEquals(setOf("a"), fake.sameName(name))
        assertEquals(setOf("b"), fake.sharedTypes(name, emptyMap()))
        assertEquals(setOf("c"), fake.familyTypes("base", "DE", emptyMap()))
        assertEquals(setOf("d"), fake.stations("call"))
        assertNull(fake.channel("id"))
        assertFalse(fake.isActive("id"))
        assertEquals(
            listOf("find", "match", "seenIn", "sameName", "sharedTypes", "familyTypes", "stations", "channel", "isActive"),
            calls.names(),
        )
        assertNoAnswer("find") { FakeNameIndex().find(name, emptySet()) }
    }

    @Test
    fun nameIndexMaker() {
        val calls = Calls()
        val index = FakeNameIndex()
        calls.set("make", index)
        assertSame(index, FakeNameIndexMaker(calls).make(ChannelReference.EMPTY))
        assertEquals(listOf("make"), calls.names())
        assertNoAnswer("make") { FakeNameIndexMaker().make(ChannelReference.EMPTY) }
    }

    @Test
    fun sportRules() {
        val calls = Calls()
        calls.set("find", Sport.FOOTBALL)
        assertEquals(Sport.FOOTBALL, FakeSportRules(calls).find("t", listOf("g"), "ch", "DE", "d"))
        assertEquals(listOf("find"), calls.names())
        assertNoAnswer("find") { FakeSportRules().find("t", emptyList(), "ch", null, "d") }
    }
}
