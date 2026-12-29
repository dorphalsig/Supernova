package app.suprnova.core.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

/** Does the app find the language of a movie as the rules of the build spec do, and know the user's own languages? */
class MovieLanguagesTest {
    private val languages = RealMovieLanguages()

    @Test
    fun everyExampleOfTheBuildSpecGetsItsLanguage() {
        val rows = javaClass.getResource("/movie-languages.csv")!!.openStream().bufferedReader().use { parseCsv(it).rows.toList() }
        assertEquals(46, rows.size)
        val wrong = rows.filter { languages.of(it["mark"]?.ifEmpty { null }, it["category"].orEmpty()) != it["language"].orEmpty() }
        assertEquals(emptyList<Any>(), wrong.map { "${it["mark"]} / ${it["category"]}" })
    }

    @Test
    fun theOwnLanguagesComeInTheOrderOfTheDeviceAndTheGroupsAfterThem() {
        assertEquals(listOf("sv", "de", "nordic"), languages.own(listOf("sv", "de")))
        assertEquals(listOf("hr", "no", "nordic", "exyu"), languages.own(listOf("hr", "nb")))
        // Old codes of Android and Java, two codes of one language, and a language that the table does not have.
        assertEquals(listOf("he", "id", "fil", "ku"), languages.own(listOf("iw", "in", "tl", "ckb", "kmr", "eo")))
        assertEquals(listOf("no", "nordic"), languages.own(listOf("nn", "nb")))
        assertEquals(emptyList<String>(), languages.own(listOf("eo", "")))
    }
}
