package app.suprnova.tv

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.testing.FakeClock
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvRootTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theEmptyScreenShows() {
        compose.setContent { TvRoot() }
        compose.onRoot().assertExists()
    }

    @Test
    fun fakesOfCoreAreUsableHere() {
        assertEquals(5, FakeClock(5)())
    }
}
