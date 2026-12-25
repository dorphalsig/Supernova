package app.suprnova.core.screens

import app.suprnova.core.common.Message
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import kotlinx.coroutines.flow.StateFlow

interface PinViewModel {
    val state: StateFlow<PinState>
    fun open(purpose: Purpose)                                                // begins with an empty prompt. The first version uses SETTINGS
    fun enter(digits: String)
    fun cancel()
    fun forgotPin()
    fun setUsername(text: String)
    fun setPassword(text: String)
    fun submitLogin()
    fun back()
}

sealed interface PinState {
    data class Enter(val wrong: Boolean) : PinState
    data class Wait(val seconds: Long) : PinState
    data object Unreadable : PinState
    data class ProveOwner(val accountName: String, val username: Field, val password: Field, val checking: Boolean,
                          val waitSeconds: Long?, val message: Message?) : PinState
    data class ChooseNewPin(val repeat: Boolean, val didNotMatch: Boolean, val message: Message?) : PinState
    data object Correct : PinState
}

class PassHolder { @Volatile var pass: Pass? = null }                         // one in CoreGraph
