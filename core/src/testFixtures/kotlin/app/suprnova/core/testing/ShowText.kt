package app.suprnova.core.testing

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider

/** Shows a text of `strings.xml` with Compose and checks that it is on the screen. */
fun ComposeContentTestRule.showAndFindText(@StringRes id: Int) {
    setContent { BasicText(stringResource(id)) }
    onNodeWithText(ApplicationProvider.getApplicationContext<Context>().getString(id)).assertIsDisplayed()
}
