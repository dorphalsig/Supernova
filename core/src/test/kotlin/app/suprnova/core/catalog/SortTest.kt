package app.suprnova.core.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.CleanChannel.Kind
import app.suprnova.core.catalog.NameRules.callSign
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Sport
import app.suprnova.core.common.Topic
import app.suprnova.core.parts.FakeSportRules
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Does each listing get the topic, place and theme that the Python rules give? Robolectric, because folding names needs
 * Android's ICU.
 */
@RunWith(AndroidJUnit4::class)
class SortTest {
    private companion object {
        /** UTC seconds of 2026-12-25, the day the golden file was made. */
        val DOWNLOAD_DAY: Long = java.time.LocalDate.of(2026, 12, 25).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()

        val reference: ChannelReference by lazy {
            val folder = kotlin.io.path.createTempDirectory("tables").toFile()
            ZipInputStream(checkNotNull(SortTest::class.java.getResourceAsStream("/iptv-org/iptv-org-tables.zip"))).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    File(folder, entry.name.substringAfterLast('/')).outputStream().use { zip.copyTo(it) }
                }
            }
            checkNotNull(RealReferenceReader().read(folder, DOWNLOAD_DAY)).also { folder.deleteRecursively() }
        }

        val SERIES = listOf(SeriesTitle("Harbor Stories (2020)", "Drama"), SeriesTitle("Paper Lanterns (2019) (US)", "Comedy"))
    }

    private val sports = FakeSportRules().also { it.calls.set("find", null) }

    private fun rules(tables: ChannelReference = reference) = RealChannelRules(tables, RealNameIndexMaker(), RuleTables { File("src/main/assets/rules/$it").inputStream() }, sports)

    private fun rows(file: String) = parseCsv(checkNotNull(javaClass.getResource("/iptv-org/$file")).openStream().bufferedReader()).rows.toList()

    private fun clean(
        listing: Long, raw: String, category: String, name: String = raw, kind: Kind = Kind.CHANNEL, country: String? = "DE",
        slot: Slot = Slot.NONE, isRadio: Boolean = false, providerAdult: Boolean = false,
    ): CleanChannel {
        val rawChannel = RawChannel(ListingId(listing), raw, category, listing.toInt(), null, isRadio, providerAdult)
        val parsed = if (kind == Kind.SEPARATOR) null else NameRules.plain(name)?.copy(country = country)
        return CleanChannel(rawChannel, kind, parsed, country, null, Feed(null, null), Quality.HD, slot, null)
    }

    private fun sort(vararg channels: CleanChannel, series: List<SeriesTitle> = SERIES) = rules().sort(channels.toList(), series)

    // --- golden files ---------------------------------------------------------------------------------------------------

    /** The clean channels of the golden file, as `ChannelRules.clean` gives them. */
    private fun golden(rows: List<Map<String, String>>): List<CleanChannel> = rows.mapIndexed { i, row ->
        val state = row.getValue("kind")
        val kind = when {
            state == "separator" -> Kind.SEPARATOR
            state.startsWith("slot") -> Kind.EVENT_SLOT
            state == "24/7" -> Kind.ALWAYS_ON
            state == "Radio" -> Kind.RADIO
            else -> Kind.CHANNEL
        }
        val slot = if (kind == Kind.EVENT_SLOT) Slot.valueOf(state.substringAfter(' ').uppercase()) else Slot.NONE
        val country = row.getValue("country").let { if (it == "UK") "GB" else it }.ifEmpty { null }
        val parsed = if (kind == Kind.SEPARATOR) null else ParsedName(
            country, row.getValue("name"), row.getValue("key"), row.getValue("loose_key"), row.getValue("shift") == "True",
            row.getValue("zone").ifEmpty { null }, callSign(row.getValue("name")),
        )
        val raw = RawChannel(ListingId(i + 1L), row.getValue("raw_name"), row.getValue("category"), i + 1, null, false, false)
        CleanChannel(raw, kind, parsed, country, row.getValue("area").ifEmpty { null }, Feed(null, null), Quality.HD, slot, null)
    }

    private val groups = mapOf(
        "Entertainment" to Topic.ENTERTAINMENT, "Movies" to Topic.MOVIES, "Sports" to Topic.SPORTS, "News" to Topic.NEWS,
        "Kids" to Topic.KIDS, "Documentary" to Topic.DOCUMENTARY, "Lifestyle" to Topic.LIFESTYLE, "Music" to Topic.MUSIC,
        "Religion" to Topic.RELIGION, "Shopping" to Topic.SHOPPING, "24/7" to Topic.ALWAYS_ON, "Local" to Topic.LOCAL,
        "Unsorted" to Topic.OTHER, "Adult" to Topic.OTHER,
    )

    @Test fun allRowsOfTheGoldenFileAreSortedAsByPython() {
        val rows = rows("golden-channels.csv")
        assertEquals(3010, rows.size)
        val sorted = rules().sort(golden(rows), SERIES)
        val differing = rows.zip(sorted).mapNotNull { (row, got) ->
            val topic = groups[row.getValue("topic")] ?: when (row.getValue("kind")) {
                "24/7" -> Topic.ALWAYS_ON
                "Radio" -> Topic.RADIO
                "separator" -> Topic.OTHER
                "slot unnamed" -> Topic.UNNAMED_SLOT
                else -> Topic.EVENT_SLOT
            }
            val expected = listOf(
                topic.name, row.getValue("iptv_org_id"), row.getValue("id_is_suggestion") == "1", row.getValue("kids") == "1",
                row.getValue("states"),
            )
            val actual = listOf(
                got.topic.name, got.iptvOrgChannel.orEmpty(), got.matchIsSuggestion, got.kids, got.states.joinToString(";") { it.code },
            )
            if (expected == actual) null else "${row.getValue("raw_name")} [${row.getValue("category")}]: expected $expected, got $actual"
        }
        assertEquals("${differing.size} rows differ", emptyList<String>(), differing.take(30))
    }

    @Test fun alwaysOnChannelsGetTheChipAndThemeOfPython() {
        val series = rows("golden-always-on-series.csv").map { SeriesTitle(it.getValue("name"), it.getValue("genre")) }
        val rows = rows("golden-always-on.csv")
        assertTrue(rows.size > 10)
        val sorted = rules().sort(
            rows.mapIndexed { i, row -> clean(i + 1L, row.getValue("name"), row.getValue("category"), kind = Kind.ALWAYS_ON, country = null) }, series)
        val expected = rows.map { Triple(it.getValue("name"), groups[it.getValue("topic")], it.getValue("theme").ifEmpty { null }) }
        assertEquals(expected, sorted.map { Triple(it.clean.raw.name, it.alwaysOnTopic, it.theme) })
        assertTrue("a 24/7 channel is never for a Kids profile", sorted.none { it.kids })
    }

    // --- the steps around the script ------------------------------------------------------------------------------------

    @Test fun radioSeparatorAndSlotRowsGetTheirTopicByKind() {
        val sorted = sort(
            clean(1, "##### NORTH #####", "DE| GENERAL", kind = Kind.SEPARATOR),
            clean(2, "Hill Radio", "DE| GENERAL", kind = Kind.RADIO),
            clean(3, "Hill Sound", "DE| GENERAL", isRadio = true),
            clean(4, "EVENT 1", "DE| PPV", kind = Kind.EVENT_SLOT, slot = Slot.UNNAMED),
            clean(5, "EVENT 2 ENDED", "DE| PPV", kind = Kind.EVENT_SLOT, slot = Slot.OVER),
        )
        assertEquals(listOf(Topic.OTHER, Topic.RADIO, Topic.RADIO, Topic.UNNAMED_SLOT, Topic.EVENT_SLOT), sorted.map { it.topic })
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), sorted.map { it.clean.raw.listing.value })
    }

    @Test fun eachSignOfAdultContentAloneMarksTheChannel() {
        val sorted = sort(
            clean(1, "Hill TV", "DE| GENERAL", providerAdult = true),
            clean(2, "Hill TV", "DE| ADULT"),
            clean(3, "Hill XXX", "DE| GENERAL"),
            clean(4, "Hill TV", "DE| GENERAL"),
        )
        assertEquals(listOf(true, true, true, false), sorted.map { it.adult })
        assertEquals(Topic.OTHER, sorted[2].topic)
    }

    @Test fun sportIsAskedForSportChannelsAndEventSlotsOnly() {
        sports.calls.set("find", Sport.TENNIS)
        val sorted = sort(
            clean(1, "DE: Hill Sport", "DE| SPORT", name = "Hill Sport"),
            clean(2, "SPORT PPV 7: Blue Town vs Red City", "DE| PPV", kind = Kind.EVENT_SLOT, slot = Slot.EVENT),
            clean(3, "DE: Hill News", "DE| NEWS", name = "Hill News"),
        )
        assertEquals(listOf(Sport.TENNIS, Sport.TENNIS, null), sorted.map { it.sport })
        val asked = sports.calls.made.filter { it.first == "find" }.map { it.second }
        assertEquals(
            listOf(
                listOf("", emptyList<String>(), "Hill Sport", "DE", ""),
                listOf("SPORT PPV: Blue Town vs Red City", listOf("DE| PPV"), "SPORT PPV 7: Blue Town vs Red City", "DE", ""),
            ),
            asked,
        )
    }

    @Test fun aKnownChannelBringsItsLogo() {
        val logo = reference.logos.first { it.feed == null }
        val channel = reference.channels.first { it.id == logo.channel }
        val known = sort(clean(1, channel.name, "", country = channel.country)).single()
        assertEquals(channel.id, known.iptvOrgChannel)
        assertEquals(reference.logos.first { it.channel == channel.id && it.feed == null }.url, known.logo)
        assertNull(sort(clean(1, "Qqzx Vvkj", "")).single().logo)
    }

    @Test fun theLogoOfTheFeedComesBeforeTheLogoWithoutAFeed() {
        val channel = logoChannel()
        val other = reference.feeds.first { it.channel == channel.id && !it.isMain }
        val main = reference.feeds.first { it.channel == channel.id && it.isMain }
        val logos = listOf(null, other.id, main.id).map { OrgLogo(channel.id, it, true, "PNG", "http://logo/$it") }
        val known = rules(withLogos(logos)).sort(listOf(clean(1, channel.name, "", country = channel.country)), SERIES).single()
        assertEquals("http://logo/${main.id}", known.logo)
    }

    @Test fun aLogoOfAnotherFeedIsNotTaken() {
        val channel = logoChannel()
        val other = reference.feeds.first { it.channel == channel.id && !it.isMain }
        val logos = listOf(OrgLogo(channel.id, other.id, true, "PNG", "http://logo/other"))
        val known = rules(withLogos(logos)).sort(listOf(clean(1, channel.name, "", country = channel.country)), SERIES).single()
        assertEquals(channel.id, known.iptvOrgChannel)
        assertNull(known.logo)
    }

    private fun withLogos(logos: List<OrgLogo>) = with(reference) {
        ChannelReference(version, channels, feeds, logos, regions, countries, cities, states)
    }

    /** A channel with a main feed and another one, which the sorting finds by its name. */
    private fun logoChannel(): OrgChannel {
        val byChannel = reference.feeds.groupBy { it.channel }
        return reference.channels.first { channel ->
            val feeds = byChannel[channel.id].orEmpty()
            feeds.any { it.isMain } && feeds.any { !it.isMain } &&
                sort(clean(1, channel.name, "", country = channel.country)).single().iptvOrgChannel == channel.id
        }
    }

    /** 34,000 listings, the size of a large provider list: the report names the time and the memory. */
    @Test fun timeAndMemoryForALargeList() {
        val base = golden(rows("golden-channels.csv"))
        val channels = (0 until 34_000).map { i ->
            val channel = base[i % base.size]
            channel.copy(raw = channel.raw.copy(listing = ListingId(i + 1L), number = i + 1))
        }
        val rules = rules()
        rules.index                                             // built before, so that its time and memory are not counted
        val before = usedMemory()
        val places = PlaceFinder(reference, rules.tables)
        val placeMemory = usedMemory() - before
        val watcher = PeakMemory()
        val started = System.nanoTime()
        val sorted = rules.sort(channels, SERIES)
        val seconds = (System.nanoTime() - started) / 1e9
        val peak = watcher.stop() - before - placeMemory
        assertEquals(34_000, sorted.size)
        File("build/reports").apply { mkdirs() }.resolve("sort-channels.txt").writeText(
            "Sorting of 34,000 channels (unit test on the JVM, not the device; the golden rows repeated)\n" +
                "time: $seconds s\n" +
                "heap above the tables and the name index, highest seen: ${peak / 1e6} MB (includes garbage not yet collected)\n" +
                "maps for places alone, kept: ${placeMemory / 1e6} MB\n",
        )
        places.toString()                                       // keeps the maps alive up to here
    }

    private fun usedMemory(): Long {
        repeat(3) { System.gc() }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    private class PeakMemory {
        @Volatile private var running = true
        @Volatile private var highest = 0L
        private val thread = Thread {
            while (running) {
                highest = maxOf(highest, Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() })
                Thread.sleep(10)
            }
        }.apply { start() }

        fun stop(): Long {
            running = false
            thread.join()
            return highest
        }
    }
}
