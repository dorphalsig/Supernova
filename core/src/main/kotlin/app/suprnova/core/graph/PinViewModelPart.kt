package app.suprnova.core.graph

import androidx.lifecycle.ViewModel
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An empty prompt until the task of the logic writes it. It accepts no PIN, so it opens nothing and changes nothing. */
internal fun pinViewModelPart(graph: CoreGraph): PinViewModel = NoPinViewModel()

private class NoPinViewModel : ViewModel(), PinViewModel {
    override val state = MutableStateFlow<PinState>(PinState.Enter(wrong = false)).asStateFlow()
    override fun open(purpose: Purpose) = Unit
    override fun enter(digits: String) = Unit
    override fun cancel() = Unit
    override fun forgotPin() = Unit
    override fun setUsername(text: String) = Unit
    override fun setPassword(text: String) = Unit
    override fun submitLogin() = Unit
    override fun back() = Unit
}
