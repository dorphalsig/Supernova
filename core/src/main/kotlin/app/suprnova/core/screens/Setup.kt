package app.suprnova.core.screens

import app.suprnova.core.common.Message
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import kotlinx.coroutines.flow.StateFlow

interface SetupViewModel {
    val state: StateFlow<SetupState>
    fun continueAfterMemoryNotice()
    fun setAddress(index: Int, text: String)
    fun addAddress()
    fun removeAddress(index: Int)
    fun setUsername(text: String)
    fun setPassword(text: String)
    fun setAccountName(text: String)
    fun submit()
    fun enterPin(digits: String)               // called when 4 digits are there
    fun back()
}

sealed interface SetupState {
    data object MemoryNotice : SetupState
    data class Form(val addresses: List<Field>, val username: Field, val password: Field, val accountName: Field,
                    val checking: Boolean, val message: Message?) : SetupState
    data class ChoosePin(val repeat: Boolean, val didNotMatch: Boolean, val message: Message?) : SetupState
    data object Finished : SetupState
}

data class Field(val text: String, val error: Message?, val marked: Boolean, val note: Message? = null) {
    // The text can be the password, and the states of the screens contain this class.
    override fun toString() = "Field"
}

interface LoadingViewModel {
    val state: StateFlow<LoadingState>
    fun retry(part: CatalogPart)
    fun startLiveTv()                          // also counts as having seen the notice about pictures
}

/** [opens]: the first part that got something to show while this screen stands. Its page opens by itself. */
data class LoadingState(val parts: Map<CatalogPart, PartState>, val canStart: Boolean, val pictureHosts: List<String>, val waitsForPlayback: Boolean,
                        val opens: CatalogPart? = null)
