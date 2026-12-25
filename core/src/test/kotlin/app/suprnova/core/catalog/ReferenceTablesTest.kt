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
        const val LIMIT_BYTES = 30_000_000L
        val TABLES = listOf("channels", "feeds", "regions", "logos", "countries", "cities", "subdivisions")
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
        val reference = RealReferenceReader().read(tables(), 1L)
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

    /**
     * Heap kept after garbage collection by reading the folder, with the table [keep] complete and all others reduced
     * to their header. A place table counts only after it is first used, as the app does.
     */
    private fun retainedBytes(folder: File, keep: String): Long {
        val dir = temp.newFolder()
        for (name in TABLES) {
            val source = File(folder, "db_$name.csv")
            val header = source.useLines { it.first() }
            File(dir, "db_$name.csv").writeText(if (name == keep) source.readText() else header + "\n")
        }
        val before = usedMemory()
        val reference = checkNotNull(RealReferenceReader().read(dir, 1L))
        touch(reference, keep)
        return usedMemory() - before
    }

    /** Uses a place table, which the reader reads only on first use. */
    private fun touch(reference: ChannelReference, table: String) {
        val size = when (table) {
            "logos" -> reference.logos.size
            "countries" -> reference.countries.size
            "cities" -> reference.cities.size
            "subdivisions" -> reference.states.size
            else -> 0
        }
        check(size >= 0)
    }

    @Test fun memoryOfTheTablesStaysUnderTheLimit() {
        val folder = tables()
        val tablesBytes = TABLES.associateWith { retainedBytes(folder, it) }
        val before = usedMemory()
        val reference = checkNotNull(RealReferenceReader().read(folder, 1L))
        val index = RealNameIndexMaker().make(reference)
        val startup = usedMemory() - before
        assertTrue("the index must be built", index.isActive(reference.channels.first().id))
        val sorting = usedMemory() - before
        TABLES.forEach { touch(reference, it) }
        val all = usedMemory() - before
        val report = File("build/reports").apply { mkdirs() }.resolve("reference-tables.txt")
        report.writeText(
            "iptv-org tables read in Kotlin (unit test on the JVM, not the device; heap in use after garbage collection)\n" +
                "rows kept: channels ${reference.channels.size}, feeds ${reference.feeds.size}, logos in use ${reference.logos.size}, " +
                "cities ${reference.cities.size}, states ${reference.states.size}, countries ${reference.countries.size}\n" +
                tablesBytes.entries.joinToString("") { (name, bytes) -> "retained by $name: ${bytes / 1_000_000.0} MB\n" } +
                "at start (channels, feeds, regions and the index): ${startup / 1_000_000.0} MB\n" +
                "after the places are first used (all tables and the index): ${all / 1_000_000.0} MB, sorting alone ${sorting / 1_000_000.0} MB\n",
        )
        assertTrue("the place tables load on first use", startup < all)
        assertTrue("the tables and the index keep ${startup / 1_000_000} MB at start, the limit is 30 MB", startup < LIMIT_BYTES)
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
