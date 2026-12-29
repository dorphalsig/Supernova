package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.PinResult
import app.suprnova.core.profiles.Purpose
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The logic of the PIN prompt: it asks [gate] and puts the pass of a right PIN into [passes] before the state says so.
 * The functions of "Forgot PIN" have no effect yet. Everything runs on main.
 */
class RealPinViewModel(private val gate: Gate, private val passes: PassHolder) : ViewModel(), PinViewModel {
    private val shown = MutableStateFlow<PinState>(PinState.Enter(wrong = false))
    override val state: StateFlow<PinState> get() = shown

    private var purpose = Purpose.SETTINGS

    /** The running try or the running wait. Stopping it keeps the prompt from changing later. */
    private var job: Job? = null
    private var attempt: Job? = null

    init {
        viewModelScope.launch {
            gate.passesEnded.collect {
                passes.pass = null
                open(purpose)
            }
        }
    }

    override fun open(purpose: Purpose) {
        this.purpose = purpose
        cancel()
        job = viewModelScope.launch { sitOutWait() }
    }

    override fun cancel() {
        job?.cancel()
        attempt = null
        shown.value = PinState.Enter(wrong = false)
    }

    override fun enter(digits: String) {
        val now = shown.value
        if (now !is PinState.Enter && now != PinState.Unreadable || attempt?.isActive == true) return
        job?.cancel()
        shown.value = PinState.Enter(wrong = false)
        attempt = viewModelScope.launch { tryPin(digits) }
        job = attempt
    }

    private suspend fun tryPin(digits: String) {
        // A try that is cut off in the middle could count a right PIN as a wrong one.
        val result = withContext(NonCancellable) { gate.tryPin(digits, purpose) }
        if (!currentCoroutineContext().isActive) {
            // Cancelled meanwhile: nobody takes the pass.
            if (result is PinResult.Correct) gate.close(result.pass)
            return
        }
        when (result) {
            // The pass is not valid if the app was hidden during the try.
            is PinResult.Correct -> if (gate.isValid(result.pass, purpose)) {
                passes.pass = result.pass
                log.debug("The PIN was right")
                shown.value = PinState.Correct
            }
            PinResult.Wrong -> if (!sitOutWait()) shown.value = PinState.Enter(wrong = true)
            is PinResult.WaitUntil -> {
                shown.value = PinState.Wait(result.remainingSeconds)
                sitOutWait()
            }
            PinResult.Unreadable -> shown.value = PinState.Unreadable
        }
    }

    /** Shows the running wait until it is over. False: no wait runs. */
    private suspend fun sitOutWait(): Boolean {
        var waited = false
        while (true) {
            // The gate has the clock. A delay alone would stand still while the device sleeps.
            val left = gate.waiting() ?: break
            waited = true
            shown.value = PinState.Wait(left)
            delay(1.seconds)
        }
        if (shown.value is PinState.Wait) shown.value = PinState.Enter(wrong = false)
        return waited
    }

    override fun forgotPin() = Unit
    override fun setUsername(text: String) = Unit
    override fun setPassword(text: String) = Unit
    override fun submitLogin() = Unit
    override fun back() = Unit
}
