package app.suprnova.tablet.frame

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick

/** From Home, where the app starts, over its menu to Live TV. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.toLiveTv() {
    waitForIdle()
    onNodeWithTag("menu_live_tv").performClick()
    waitForIdle()
}
