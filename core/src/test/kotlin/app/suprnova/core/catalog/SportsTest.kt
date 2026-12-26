package app.suprnova.core.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Sport
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SportsTest {
    private val rules = RealSportRules(RuleTables { File("src/main/assets/rules/$it").inputStream() })

    private fun names(sport: Sport?) = sport?.name.orEmpty()

    @Test fun goldenFile() {
        val rows = checkNotNull(javaClass.getResourceAsStream("/iptv-org/golden-sports.csv")).bufferedReader().use { parseCsv(it).rows.toList() }
        val wrong = rows.mapNotNull { row ->
            val country = row.getValue("country").ifEmpty { null }?.let { if (it == "UK") "GB" else it }
            val genres = row.getValue("genres").split(";").filter { it.isNotEmpty() }
            val found = rules.find(row.getValue("title"), genres, row.getValue("channel"), country, row.getValue("description"))
            // The file holds the names of the word table, three of which are longer than the enum's.
            val expected = row.getValue("sport").substringBefore(" and ").uppercase().replace(' ', '_')
            if (names(found) == expected) null else "$row gives $found"
        }
        assertEquals("${wrong.size} of ${rows.size} rows differ: ${wrong.take(10)}", 0, wrong.size)
    }

    @Test fun unitedKingdomIsGb() {
        assertEquals(Sport.FOOTBALL, rules.find("Live: Football Night", emptyList(), "Example 1", "GB", ""))
        assertEquals(Sport.AMERICAN_FOOTBALL, rules.find("Live: Football Night", emptyList(), "Example 1", "US", ""))
    }

    @Test fun nothingKnownGivesNull() {
        assertNull(rules.find("", emptyList(), "", null, ""))
    }
}
