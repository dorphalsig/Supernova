package app.suprnova.core.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.NameRules.callSign
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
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
        val golden = parseCsv(resource("golden-channels.csv")).rows.filter { it.getValue("kind") == "channel" }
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

    @Test fun aChannelClosedAfterTheDownloadDayIsStillOnAir() {
        val folder = temp.newFolder("closing")
        val headers = mapOf(
            "channels" to "id,name,alt_names,network,owners,country,categories,is_nsfw,launched,closed,replaced_by,website",
            "feeds" to "channel,id,name,alt_names,is_main,broadcast_area,timezones,languages,format",
            "logos" to "channel,feed,in_use,tags,width,height,format,url",
            "regions" to "code,name,countries",
            "countries" to "name,code,languages,flag",
            "cities" to "country,subdivision,code,name,wikidata_id",
            "subdivisions" to "country,code,name,parent",
        )
        for ((name, header) in headers) File(folder, "db_$name.csv").writeText(header + "\n")
        File(folder, "db_channels.csv").writeText(headers.getValue("channels") + "\n" +
            "Later.us,Later,,,,US,general,FALSE,,2026-12-31,,\nDone.us,Done,,,,US,general,FALSE,,2026-12-01,,\n")
        val day = java.time.LocalDate.of(2026, 12, 25).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val reference = checkNotNull(RealReferenceReader().read(folder, day))
        assertEquals(false, reference.channels.single { it.id == "Later.us" }.isClosed)
        assertEquals(true, reference.channels.single { it.id == "Done.us" }.isClosed)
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
