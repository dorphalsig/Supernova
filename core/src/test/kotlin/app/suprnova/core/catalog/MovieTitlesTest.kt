package app.suprnova.core.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app cut the names of movies as the rules of the build spec do? */
@RunWith(AndroidJUnit4::class)
class MovieTitlesTest {
    private val titles = RealMovieTitles()

    @Test
    fun everyNameOfTheExamplesIsCutAsExpected() {
        val rows = javaClass.getResource("/movie-names.csv")!!.openStream().bufferedReader().use { parseCsv(it).rows.toList() }
        assertEquals(25, rows.size)
        for (row in rows) {
            fun cell(name: String) = row.getValue(name).ifEmpty { null }
            val expected = MovieName(row.getValue("title"), cell("mark"), cell("year")?.toInt(), cell("rest"))
            assertEquals(row.getValue("raw"), expected, titles.cut(row.getValue("raw")))
        }
    }

    @Test
    fun aCategoryIsAdultByTheRuleForChannelCategories() {
        for (name in listOf("XXX", "Erotik", "FR | Adult", "18+ Movies")) assertTrue(name, titles.isAdultCategory(name))
        for (name in listOf("Adult Swim", "Young Adult", "Drama", "", "Essex Stories")) assertFalse(name, titles.isAdultCategory(name))
    }
}
