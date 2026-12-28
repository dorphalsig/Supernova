package app.suprnova.tablet.setup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.tablet.frame.NotBuilt

/** The two PIN entries of the setup, story S02. */
@Composable
internal fun ChoosePin(model: SetupViewModel, state: SetupState.ChoosePin) {
    Box(Modifier.testTag(if (state.repeat) "screen:setup_pin_repeat" else "screen:setup_pin").fillMaxSize()) { NotBuilt() }
}
