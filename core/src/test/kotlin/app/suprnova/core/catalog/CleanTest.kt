package app.suprnova.core.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.CleanChannel.Kind
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Slot
import app.suprnova.core.parts.FakeSportRules
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Does `ChannelRules.clean` give the kind, country, area, name, keys, shift and zone that the Python rules give? The golden
 * file holds 3,010 invented provider names with those answers. Robolectric, because folding names needs Android's ICU.
 */
@RunWith(AndroidJUnit4::class)
class CleanTest {
    private companion object {
        /** The day the golden file was made, as the Python script sets it. */
        val TODAY: LocalDate = LocalDate.of(2026, 12, 25)
        val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")

        /** The reference of the test tables, read once: the golden file uses its country names. */
        val reference: ChannelReference by lazy {
            val folder = Files.createTempDirectory("clean-test-tables").toFile()
            ZipInputStream(checkNotNull(CleanTest::class.java.getResourceAsStream("/iptv-org/iptv-org-tables.zip"))).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    File(folder, entry.name.substringAfterLast('/')).outputStream().use { zip.copyTo(it) }
                }
            }
            val downloadDay = TODAY.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
            checkNotNull(RealReferenceReader().read(folder, downloadDay))
        }
    }

    private val unitRules = RealChannelRules(ChannelReference.EMPTY, RealNameIndexMaker(), RuleTables { error("clean reads no table") }, FakeSportRules())

    private fun clean(name: String, category: String, rules: ChannelRules = unitRules, today: LocalDate = TODAY): CleanChannel =
        rules.clean(listOf(RawChannel(ListingId(1), name, category, null, null, false, false)), today, BERLIN).single()

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResource("/iptv-org/$name")) { "missing test resource $name" }.readText(Charsets.UTF_8)

    // --- golden file ------------------------------------------------------------------------------------------------------

    @Test fun goldenRowsCleanAsPython() {
        val rules = RealChannelRules(reference, RealNameIndexMaker(), RuleTables { error("clean reads no table") }, FakeSportRules())
        val rows = parseCsv(resource("golden-channels.csv").reader().buffered()).rows.toList()
        assertTrue("the golden file must hold 3,010 rows, found ${rows.size}", rows.size == 3010)
        val cleaned = rules.clean(
            rows.mapIndexed { i, row -> RawChannel(ListingId(i + 1L), row.getValue("raw_name"), row.getValue("category"), null, null, false, false) },
            TODAY, ZoneId.of("UTC"),
        )
        val differing = rows.zip(cleaned).flatMap { (row, clean) -> differences(row, clean) }
        assertEquals("golden differences in ${differing.size} values", emptyList<String>(), differing.take(20))
    }

    /** The values of one golden row that differ from the clean channel. Python's "UK" is "GB" in the app. */
    private fun differences(row: Map<String, String>, clean: CleanChannel): List<String> {
        val expected = listOf(
            "kind" to expectedKind(row.getValue("kind")).name,
            "slot" to expectedSlot(row.getValue("kind")).name,
            "country" to row.getValue("country").let { if (it == "UK") "GB" else it },
            "area" to row.getValue("area"),
            "name" to row.getValue("name"),
            "key" to row.getValue("key"),
            "loose_key" to row.getValue("loose_key"),
            "shift" to (row.getValue("shift") == "True").toString(),
            "zone" to row.getValue("zone"),
        )
        val parsed = clean.parsed
        val actual = listOf(
            "kind" to clean.kind.name,
            "slot" to clean.slot.name,
            "country" to clean.country.orEmpty(),
            "area" to clean.area.orEmpty(),
            "name" to parsed?.name.orEmpty(),
            "key" to parsed?.key.orEmpty(),
            "loose_key" to parsed?.looseKey.orEmpty(),
            "shift" to (parsed?.hasShift == true).toString(),
            "zone" to parsed?.zone.orEmpty(),
        )
        return expected.zip(actual).filter { (e, a) -> e.second != a.second }
            .map { (e, a) -> "${row.getValue("raw_name")} | ${e.first}: expected ${e.second}, got ${a.second}" }
    }

    private fun expectedKind(kind: String): Kind = when {
        kind.startsWith("slot") -> Kind.EVENT_SLOT
        kind == "Radio" -> Kind.RADIO
        kind == "24/7" -> Kind.ALWAYS_ON
        kind == "separator" -> Kind.SEPARATOR
        else -> Kind.CHANNEL
    }

    private fun expectedSlot(kind: String): Slot = when (kind) {
        "slot unnamed" -> Slot.UNNAMED
        "slot empty" -> Slot.EMPTY
        "slot event" -> Slot.EVENT
        "slot over" -> Slot.OVER
        else -> Slot.NONE
    }

    // --- single rows ------------------------------------------------------------------------------------------------------

    @Test fun separatorRowKeepsItsCountryAndHasNoName() {
        val row = clean("##### GERMANY #####", "DE| GENERAL")
        assertEquals(Kind.SEPARATOR, row.kind)
        assertNull(row.parsed)
        assertEquals("DE", row.country)
    }

    @Test fun ukPrefixIsReadAsGb() {
        val row = clean("UK - Top Gear HEVC", "UK| VIP")
        assertEquals("GB", row.country)
        assertEquals("Top Gear", row.parsed?.name)
        assertEquals("topgear", row.parsed?.key)
    }

    @Test fun qualityIsTheHighestWordOfTheName() {
        assertEquals(Quality.UHD_4K, clean("Hill TV HD 4K", "DE| GENERAL").quality)
        assertEquals(Quality.HD, clean("Hill TV HD", "DE| GENERAL").quality)
        assertEquals(Quality.NONE, clean("Hill TV", "DE| GENERAL").quality)
    }

    @Test fun unknownTimeShiftKeepsAQuestionMark() {
        val row = clean("Hill Movies TimeShift", "DE| MOVIES")
        assertEquals("?", row.feed.shift)
        assertEquals(true, row.parsed?.hasShift)
    }

    @Test fun numberedTimeShiftIsSigned() {
        val row = clean("Hill Channel +2", "DE| GENERAL")
        assertEquals("+2", row.feed.shift)
        assertEquals(true, row.parsed?.hasShift)
    }

    @Test fun nameWithoutShiftHasNoShift() {
        val row = clean("Hill Channel", "DE| GENERAL")
        assertNull(row.feed.shift)
        assertEquals(false, row.parsed?.hasShift)
    }

    @Test fun eventStartIsTheTimeOfTheNameInTheZone() {
        val row = clean("SPORT PPV 7: Blue Town vs Red City 20:45", "DE| SPORT PPV")
        assertEquals(Kind.EVENT_SLOT, row.kind)
        assertEquals(Slot.EVENT, row.slot)
        assertEquals(ZonedDateTime.of(2026, 12, 25, 20, 45, 0, 0, BERLIN).toEpochSecond(), row.eventStart)
    }

    @Test fun eventStartReadsTheDateBeforeTheTime() {
        val today = LocalDate.of(2026, 12, 2)
        val expected = mapOf(
            "05.12. 20:45 A vs B" to LocalDateTime.of(2026, 12, 5, 20, 45),
            "PPV 3: A vs B 10.12.2026 20:45" to LocalDateTime.of(2026, 12, 10, 20, 45),
            "27/12 20:45 A vs B" to LocalDateTime.of(2026, 12, 27, 20, 45),
            "Dec 27 20:45 A vs B" to LocalDateTime.of(2026, 12, 27, 20, 45),
            "A vs B 2026-12-05 20.45" to LocalDateTime.of(2026, 12, 5, 20, 45),
            "10.12.26 9 pm A vs B" to LocalDateTime.of(2026, 12, 10, 21, 0),
            // The year that is nearest to today.
            "02.01. 20:45 A vs B" to LocalDateTime.of(2027, 1, 2, 20, 45),
            // A dotted pair is the time if no other time stands in the name, or if it is no date.
            "A vs B 05.12" to LocalDateTime.of(2026, 12, 2, 5, 12),
            "A vs B 20.45" to LocalDateTime.of(2026, 12, 2, 20, 45),
            // A word that only starts like a month is none.
            "20:45 A vs Marseille 2" to LocalDateTime.of(2026, 12, 2, 20, 45),
            // "am" and "pm" count after the minutes too.
            "A vs B 12/27 8:45 PM" to LocalDateTime.of(2026, 12, 2, 20, 45),
            "A vs B @ Dec 27 8:45 PM" to LocalDateTime.of(2026, 12, 27, 20, 45),
            "A vs B 8:45PM" to LocalDateTime.of(2026, 12, 2, 20, 45),
            // A time range is no date.
            "A vs B 11:30-12:30" to LocalDateTime.of(2026, 12, 2, 11, 30),
            "A vs B 10:05-12:30" to LocalDateTime.of(2026, 12, 2, 10, 5),
            "A vs B 9-10 pm" to LocalDateTime.of(2026, 12, 2, 22, 0),
            "A vs B 7:30-10:00 pm" to LocalDateTime.of(2026, 12, 2, 7, 30),
        )
        for ((name, start) in expected) {
            assertEquals(name, start.atZone(BERLIN).toEpochSecond(), clean(name, "DE| SPORT PPV", today = today).eventStart)
        }
        assertNull(clean("A vs B 10.12.2026", "DE| SPORT PPV", today = today).eventStart)
    }

    @Test fun eventWithoutTimeHasNoStart() {
        val row = clean("SPORT PPV 8", "DE| SPORT PPV")
        assertEquals(Kind.EVENT_SLOT, row.kind)
        assertEquals(Slot.UNNAMED, row.slot)
        assertNull(row.eventStart)
    }

    @Test fun endedSlotIsOver() {
        val row = clean("ENDED | Old Match 2026-12-20", "DE| SPORT PPV")
        assertEquals(Kind.EVENT_SLOT, row.kind)
        assertEquals(Slot.OVER, row.slot)
    }

    @Test fun slotWithFarFutureDateIsEmpty() {
        val row = clean("Slot 9 | 2098-01-01", "EN| SPORT PPV")
        assertEquals(Slot.EMPTY, row.slot)
    }

    @Test fun radioNameIsRadio() {
        assertEquals(Kind.RADIO, clean("Hill Radio", "DE| GENERAL").kind)
    }

    @Test fun callSignInBracketsIsKept() {
        val row = clean("US: NBC 8 (KSBW) SALINAS", "US| LOCALS")
        assertEquals("US", row.country)
        assertEquals("KSBW", row.parsed?.callSign)
    }

    @Test fun rowsKeepTheirOrder() {
        val rows = listOf("Hill One", "##### GERMANY #####", "Hill Two").mapIndexed { i, name ->
            RawChannel(ListingId(i + 1L), name, "DE| GENERAL", null, null, false, false)
        }
        assertEquals(listOf(Kind.CHANNEL, Kind.SEPARATOR, Kind.CHANNEL), unitRules.clean(rows, TODAY, BERLIN).map { it.kind })
    }
}
