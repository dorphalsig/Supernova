package app.suprnova.tv.frame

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
import app.suprnova.core.screens.LocalVideoArea
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ways to Home and back from it that `actions.csv` has for the pages beside Home, in the whole app. */
class HomeNavigationTest : ScreenChecks() {
    @Test
    fun theWaysBackToHomeAreThoseOfTheTable() {
        val played = checkNavigation(Device.TV, "S54", setOf("live_menu", "player", "movie_page", "pin")) { App() }.played
        assertEquals(listOf("N522", "N523", "N527", "N529", "N531", "N533"), played)
    }

    private class App : AppUnderTest {
        private val models = FakeViewModels().also {
            ExampleStates.frames.getValue("02d").setUp(it)
            ExampleStates.frames.getValue("10").setUp(it)
            ExampleStates.frames.getValue("04").setUp(it)
            ExampleStates.frames.getValue("07").setUp(it)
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
            fun press(key: String) {
                hand.key(key)
                hand.compose.waitForIdle()
            }
            fun choose(part: String) {
                hand.choose(part)
                hand.compose.waitForIdle()
            }
            when (row.screen) {
                "player" -> fromHome = { it.onPlayer() }
                "movie_page" -> fromHome = { it.onMovie(models.moviesModel.state.value.rows.first().movies.first().movie) }
            }
            hand.compose.waitForIdle()
            when {
                row.screen == "pin" -> {
                    press("key_left")
                    if (row.condition == "Opened from Movies") {
                        choose("menu_movies")
                        press("key_left")
                    }
                    choose("menu_settings")
                }
                row.screen == "live_menu" && row.condition == "Opened from Home" -> press("key_left")
                row.screen == "live_menu" -> {
                    hand.compose.toLiveTv()
                    press("key_left")
                    press("key_left")
                }
            }
        }

        override fun calls(): List<String> = when (screen) {
            "live_menu" -> models.liveTvModel.calls.toList()
            "pin" -> models.pinModel.calls.toList()
            else -> emptyList()
        }

        override fun answer(row: ActionRow) = Unit
    }
}
