package app.suprnova.tablet.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.LocalVideoArea
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ways to Home and back from it that `actions.csv` has for the pages beside Home, in the whole app. The PIN prompt and Settings have theirs with the tests of Settings. */
class HomeNavigationTest : ScreenChecks() {
    @Test
    fun theWaysBackToHomeAreThoseOfTheTable() {
        val played = checkNavigation(Device.TABLET, "S54", setOf("live_grid", "movies", "player", "movie_page")) { App() }.played
        assertEquals(listOf("N524", "N525", "N528", "N530"), played)
    }

    private class App : AppUnderTest {
        private val models = FakeViewModels().also {
            ExampleStates.frames.getValue("T1").setUp(it)
            ExampleStates.frames.getValue("T9").setUp(it)
            ExampleStates.frames.getValue("T3").setUp(it)
            ExampleStates.frames.getValue("T5").setUp(it)
            it.playerModel.state.value = it.playerModel.state.value.copy(infoVisible = false)
        }

        /** What Home does at once, as long as it has no rows that could be chosen. */
        private var fromHome by mutableStateOf<((HomeEvents) -> Unit)?>(null)
        private var screen = ""

        override val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                val screens = remember {
                    val home = Screens().home
                    Screens(home = { model, events ->
                        home(model, events)
                        LaunchedEffect(fromHome) {
                            fromHome?.invoke(events)
                            fromHome = null
                        }
                    })
                }
                AppFrame(models, screens)
            }
        }

        override fun arrange(row: ActionRow, hand: Hand) {
            screen = row.screen
            when (row.screen) {
                "player" -> fromHome = { it.onPlayer() }
                "movie_page" -> fromHome = { it.onMovie(models.moviesModel.state.value.rows.first().movies.first().movie) }
            }
            hand.compose.waitForIdle()
            when (row.screen) {
                "live_grid" -> hand.compose.toLiveTv()
                "movies" -> hand.choose("menu_movies")
            }
        }

        override fun calls(): List<String> = if (screen == "live_grid") models.liveTvModel.calls.toList() else emptyList()

        override fun answer(row: ActionRow) = Unit
    }
}
