package app.suprnova.core.screens

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Are the rows of the language list in the order of the build spec, with names in the device's language? */
@RunWith(AndroidJUnit4::class)
class LanguageRowsTest {
    @get:Rule val compose = createComposeRule()

    private fun rows(languages: List<String>, own: List<String>): List<LanguageRow> {
        val state = MoviesState(
            MoviesState.Content.MOVIES, emptyList(), emptyList(), hasMore = false, language = null, languages = languages, own = own,
            problem = null,
        )
        var rows = emptyList<LanguageRow>()
        compose.setContent { rows = languageRows(state) }
        compose.waitForIdle()
        return rows
    }

    @Test
    @Config(qualifiers = "de")
    fun ownThenAllThenTheOthersByGermanNameAndNotStatedLast() {
        val rows = rows(listOf("", "tr", "exyu", "fr", "nordic", "de", "da", "en", "sv"), own = listOf("sv", "de", "nordic"))
        assertEquals(listOf("sv", "de", "nordic", null, "da", "en", "exyu", "fr", "tr", ""), rows.map { it.language })
        // Only the names that come from Android are German here: the app has no German texts yet.
        assertEquals(
            listOf("Schwedisch", "Deutsch", "Nordic", "All languages", "Dänisch", "Englisch", "Ex-Yugoslavia", "Französisch", "Türkisch", "Not stated"),
            rows.map { it.name },
        )
        assertEquals(listOf("sv", "de", "nordic"), rows.filter { it.isOwn }.map { it.language })
    }

    @Test
    fun withoutAMovieOfItsKindThereIsNoRowForNotStated() {
        assertEquals(listOf(null, "en", "de"), rows(listOf("de", "en"), own = emptyList()).map { it.language })
    }
}
