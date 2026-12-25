package app.suprnova.core.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.NameRules.callSign
import java.io.File
import java.io.Reader
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * The iptv-org tables read in Kotlin must give the same channel as the Python rules for every name of the golden file.
 * The report names the memory that the tables and the index use.
 */
@RunWith(AndroidJUnit4::class)
class ReferenceTablesTest {
    @get:Rule val temp = TemporaryFolder()

    private companion object {
        const val LIMIT_BYTES = 45_000_000L
        /** UTC seconds of 2026-12-25, the day the golden file was made. */
        val DOWNLOAD_DAY: Long = java.time.LocalDate.of(2026, 12, 25).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
    }

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResource("/iptv-org/$name")) { "missing test resource $name" }.readText(Charsets.UTF_8)

    /** Unpacks the test copy of the tables into a folder, as a download would be stored. */
    private fun tables(): File {
        val folder = temp.newFolder("tables")
        ZipInputStream(checkNotNull(javaClass.getResourceAsStream("/iptv-org/iptv-org-tables.zip"))).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                File(folder, entry.name.substringAfterLast('/')).outputStream().use { zip.copyTo(it) }
            }
        }
        return folder
    }

    private fun usedMemory(): Long {
        repeat(3) { System.gc() }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    @Test fun goldenChannelsFindTheSameChannelAsPython() {
        val reference = RealReferenceReader().read(tables(), DOWNLOAD_DAY)
        assertTrue("the tables must be read", reference != null)
        val index = RealNameIndexMaker().make(reference!!)
        // The golden file comes from Python, which keeps UK. The app says GB.
        val golden = parseCsv(resource("golden-channels.csv").reader().buffered()).rows.toList().filter { it.getValue("kind") == "channel" }
            .map { if (it.getValue("country") == "UK") it + ("country" to "GB") else it }
        assertTrue("the golden file must hold the channel rows, found ${golden.size}", golden.size > 2000)
        val differing = golden.mapNotNull { row ->
            val name = ParsedName(
                country = row.getValue("country").ifEmpty { null },
                name = row.getValue("name"),
                key = row.getValue("key"),
                looseKey = row.getValue("loose_key"),
                hasShift = row.getValue("shift") == "True",
                zone = row.getValue("zone").ifEmpty { null },
                callSign = callSign(row.getValue("name")),
            )
            val found = index.find(name, Areas.countries[row.getValue("area")].orEmpty()).channel.orEmpty()
            val expected = row.getValue("iptv_org_id")
            if (found == expected) null else "expected '$expected', got '$found' for ${row.getValue("name")} (${row.getValue("country")})"
        }
        assertEquals("golden rows that differ from Python: ${differing.size} of ${golden.size}", emptyList<String>(), differing.take(20))
    }

    /** Heap kept after garbage collection by reading one download: all seven tables and the index. */
    @Test fun memoryOfTheTablesStaysUnderTheLimit() {
        val folder = tables()
        val before = usedMemory()
        val reference = checkNotNull(RealReferenceReader().read(folder, DOWNLOAD_DAY))
        val tablesOnly = usedMemory() - before
        val index = RealNameIndexMaker().make(reference)
        val all = usedMemory() - before
        assertTrue("the index must be built", index.isActive(reference.channels.first().id))
        val report = File("build/reports").apply { mkdirs() }.resolve("reference-tables.txt")
        report.writeText(
            "iptv-org tables read in Kotlin (unit test on the JVM, not the device; heap in use after garbage collection)\n" +
                "rows kept: channels ${reference.channels.size}, feeds ${reference.feeds.size}, logos in use ${reference.logos.size}, " +
                "cities ${reference.cities.size}, states ${reference.states.size}, countries ${reference.countries.size}, " +
                "regions ${reference.regions.size}\n" +
                "all seven tables: ${tablesOnly / 1_000_000.0} MB\n" +
                "all tables and the index: ${all / 1_000_000.0} MB, limit ${LIMIT_BYTES / 1_000_000} MB\n",
        )
        assertTrue("the tables and the index keep ${all / 1_000_000.0} MB, the limit is ${LIMIT_BYTES / 1_000_000} MB", all < LIMIT_BYTES)
    }

    private val headers = mapOf(
        "channels" to "id,name,alt_names,network,owners,country,categories,is_nsfw,launched,closed,replaced_by,website",
        "feeds" to "channel,id,name,alt_names,is_main,broadcast_area,timezones,languages,format",
        "logos" to "channel,feed,in_use,tags,width,height,format,url",
        "regions" to "code,name,countries",
        "countries" to "name,code,languages,flag",
        "cities" to "country,subdivision,code,name,wikidata_id",
        "subdivisions" to "country,code,name,parent",
    )

    /** Made-up tables in a new folder. [rows] holds the lines of a table, in the order of its columns. */
    private fun madeUp(vararg rows: Pair<String, List<String>>): File {
        val folder = temp.newFolder()
        val lines = rows.toMap()
        for ((name, header) in headers) {
            File(folder, "db_$name.csv").writeText((listOf(header) + lines[name].orEmpty()).joinToString("\n", postfix = "\n"))
        }
        return folder
    }

    private fun read(folder: File): ChannelReference = checkNotNull(RealReferenceReader().read(folder, DOWNLOAD_DAY))

    private fun index(vararg rows: Pair<String, List<String>>): NameIndex = RealNameIndexMaker().make(read(madeUp(*rows)))

    private fun channel(id: String, name: String, country: String, categories: String = "general", closed: String = "") =
        "$id,$name,,,,$country,$categories,FALSE,,$closed,,"

    private fun named(country: String, name: String) = checkNotNull(NameRules.plain(name)).copy(country = country)

    @Test fun aChannelClosedAfterTheDownloadDayIsStillOnAir() {
        val reference = read(madeUp("channels" to listOf(
            channel("Later.us", "Later", "US", closed = "2026-12-31"), channel("Done.us", "Done", "US", closed = "2026-12-01"))))
        assertEquals(false, reference.channels.single { it.id == "Later.us" }.isClosed)
        assertEquals(true, reference.channels.single { it.id == "Done.us" }.isClosed)
    }

    @Test fun aMissingTableOrColumnGivesNoReference() {
        val noTable = madeUp().also { File(it, "db_cities.csv").delete() }
        assertNull(RealReferenceReader().read(noTable, DOWNLOAD_DAY))
        val noColumn = madeUp().also { File(it, "db_feeds.csv").writeText("channel,id,name,alt_names,is_main\n") }
        assertNull(RealReferenceReader().read(noColumn, DOWNLOAD_DAY))
    }

    /** The name of a feed leads to its channel, also when its exact and its loose key are the same. */
    @Test fun theNameOfAFeedFindsItsChannel() {
        val index = index(
            "channels" to listOf(channel("Ten.au", "Ten", "AU")),
            "feeds" to listOf("Ten.au,Adelaide,Adelaide,10 Adelaide,FALSE,c/AU,,,"),
        )
        assertEquals(IndexMatch("Ten.au", "feed, home"), index.match(named("AU", "10 Adelaide")))
    }

    @Test fun greatBritainIsGbEverywhereButInIds() {
        val folder = madeUp(
            "channels" to listOf(channel("Harbor.uk", "Harbor", "UK"), channel("Lantern.fr", "Lantern", "FR")),
            "feeds" to listOf("Harbor.uk,SD,SD,,TRUE,c/UK,,,", "Lantern.fr,SD,SD,,TRUE,r/EUR,,,"),
            "regions" to listOf("EUR,Europe,FR;UK"),
            "countries" to listOf("United Kingdom,UK,eng,", "Jersey,JE,eng,"),
            "cities" to listOf("UK,GB-ABD,GBABD,Aberdeen,"),
            "subdivisions" to listOf("UK,GB-ABD,Aberdeen City,"),
        )
        val reference = read(folder)
        assertEquals("GB", reference.channels.first().country)
        assertEquals("GB", reference.cities.single().country)
        assertEquals("GB", reference.states.single().country)
        assertEquals(setOf("FR", "GB"), reference.regions.getValue("EUR"))
        val countries = reference.countries.associate { NameRules.fold(it.name) to it.code }
        assertEquals("GB", countries["united kingdom"])
        assertEquals("AE", countries["emirates"])
        assertNull("jersey is a US state in a category", countries["jersey"])

        val index = RealNameIndexMaker().make(reference)
        assertEquals("Harbor.uk", index.match(named("GB", "Harbor")).channel)
        assertEquals("Harbor.uk", index.match(named("GB", "Harbor UK")).channel)
        assertTrue(index.seenIn("Harbor.uk", "GB"))
        assertTrue("seen through its region", index.seenIn("Lantern.fr", "GB"))
        assertFalse(index.seenIn("Harbor.uk", "FR"))
    }

    @Test fun channelsOfOneNameOrFamilyShareOnlyTheTypesAllOfThemShow() {
        val index = index("channels" to listOf(
            channel("Kite.de", "Kite", "DE", "news;sports"), channel("Kite.fr", "Kite", "FR", "news"),
            channel("KiteOne.de", "Kite One Nord", "DE", "kids"), channel("Old.de", "Old", "DE", closed = "2020-01-01"),
        ))
        val groups = mapOf("news" to "News", "sports" to "Sport", "kids" to "Kids")
        assertEquals(setOf("News"), index.sharedTypes(named("AT", "Kite"), groups))
        assertEquals(emptySet<String>(), index.sharedTypes(named("AT", "Old"), groups))
        assertEquals(setOf("Kids"), index.familyTypes("Kite", "DE", groups))
        assertEquals(emptySet<String>(), index.familyTypes("Kite", "FR", groups))
    }

    @Test fun aUsFeedIsFoundByTheCallSignOfItsStation() {
        val index = index(
            "channels" to listOf(channel("Coast.us", "Coast", "US")),
            "feeds" to listOf("Coast.us,KSBW,KSBW-TV,,TRUE,c/US,,,"),
        )
        assertEquals(setOf("Coast.us"), index.stations("KSBW"))
        assertEquals(emptySet<String>(), index.stations("WXYZ"))
    }

    /** All tables at once as text or maps do not fit into the memory of a small TV (#143). */
    @Test fun aRowIsHandedOverBeforeTheRestOfTheFileIsRead() {
        var linesRead = 0
        val endless = object : Reader() {
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                val line = if (linesRead++ == 0) "id,name\n" else "$linesRead,Kite\n"
                line.toCharArray(buffer, offset)
                return line.length
            }
            override fun close() = Unit
        }
        val rows = parseCsv(endless.buffered()).rows.take(3).toList()
        assertEquals(List(3) { mapOf("id" to "${it + 2}", "name" to "Kite") }, rows)
        assertTrue("3 rows took $linesRead lines", linesRead < 10)
    }

    @Test fun quotesLineEndsAndShortRowsAreReadAsPythonDoes() {
        fun rows(text: String) = parseCsv(text.reader().buffered()).rows.map { it.values.toList() }.toList()
        assertEquals(listOf(listOf("a,b", "say \"hi\""), listOf("two\nlines", ""), listOf("\"", "end")),
            rows("x,y\r\n\"a,b\",\"say \"\"hi\"\"\"\r\n\n\"two\nlines\"\n\"\"\"\"," + "\"end\""))
        assertEquals(emptyList<List<String>>(), rows(""))
    }

    @Test fun shippedRuleTablesAreReadable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tables = RuleTables { file -> context.assets.open("rules/$file") }
        val listing = tables.rows("listing-names.csv")
        assertTrue("listing names are read", listing.isNotEmpty())
        assertTrue("every row has the same columns", listing.all { it.keys == listing.first().keys })
        assertTrue("sport words are read", tables.rows("sport-words.csv").isNotEmpty())
    }
}
