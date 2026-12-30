package app.suprnova.tablet.frame

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.suprnova.core.catalog.Genre
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.tablet.movies.MovieListScreen
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The ways to and from the movie list in the whole app. The list has only its title so far, and Movies no "Show all", so the
 * test stands in for the card and the arrow of the list and "Show all".
 */
class MovieListNavigationTest : ScreenChecks() {
    @Test
    fun theWaysOfTheMovieListAreThoseOfTheTable() {
        val played = checkNavigation(Device.TABLET, "S10", setOf("movie_list", "movie_page")) { App() }.played
        assertEquals(listOf("N542", "N544", "N545", "N547"), played)
    }

    private class App : AppUnderTest {
        private val models = FakeViewModels().also {
            ExampleStates.frames.getValue("10b").setUp(it)
            ExampleStates.frames.getValue("13b").setUp(it)
            ExampleStates.frames.getValue("T3").setUp(it)
        }

        /** "Show all", which Movies does not have yet. */
        private var showAll by mutableStateOf(false)

        private fun first() = models.moviesModel.state.value.rows.first().movies.first().movie

        override val content: @Composable () -> Unit = {
            val screens = remember {
                val movies = Screens().movies
                Screens(
                    movies = { model, features, onMovie, onList, onCheckLogin, onMenu, onBack ->
                        movies(model, features, onMovie, onList, onCheckLogin, onMenu, onBack)
                        LaunchedEffect(showAll) {
                            if (showAll) {
                                showAll = false
                                onList(Genre.THRILLER)
                            }
                        }
                    },
                    movieList = { model, onMovie, onBack ->
                        Box(Modifier.fillMaxSize()) {
                            MovieListScreen(model, onMovie, onBack)
                            Column(Modifier.align(Alignment.BottomStart)) {
                                Text("card", Modifier.testTag("movie_1").clickable { onMovie(first()) }.padding(24.dp))
                                Text("arrow", Modifier.testTag("back").clickable { onBack() }.padding(24.dp))
                            }
                        }
                    },
                )
            }
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models, screens) }
        }

        override fun arrange(row: ActionRow, hand: Hand) {
            fun step(action: () -> Unit) {
                action()
                hand.compose.waitForIdle()
            }
            step { hand.choose("menu_movies") }
            step { showAll = true }
            assertEquals(listOf("open(THRILLER, en)"), models.movieListModel.calls)
            hand.compose.onNodeWithTag("title").assertTextEquals("Movies: Thriller & mystery  ·  English")
            if (row.screen == "movie_page") step { hand.choose("movie_1") }
        }

        override fun calls(): List<String> =
            models.movieListModel.calls.map { "MovieListViewModel.$it" } + models.moviePageModel.calls.map { "MoviePageViewModel.$it" }

        override fun answer(row: ActionRow) = Unit
    }
}
