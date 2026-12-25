package app.suprnova.tablet

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.testing.showAndFindText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TabletRootTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theEmptyScreenShows() {
        compose.setContent { TabletRoot() }
        compose.onRoot().assertExists()
    }

    @Test
    fun aTextOfTheAppShows() {
        compose.showAndFindText(R.string.common_today)
    }
}
