package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.Message
import app.suprnova.core.common.SettingName
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.OwnerResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.PinResult
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.SyncQueue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The logic of the PIN prompt: it asks [gate] and puts the pass of a right PIN into [passes] before the state says so.
 * "Forgot PIN" proves the owner with the login of the provider, takes the new PIN twice and then goes on as after a right PIN.
 * The typed password and the PINs are only kept in memory. Everything runs on main.
 *
 * Calls of [gate] that count or save are not cancelled: a try that is cut off in the middle could count a right PIN or login
 * as a wrong one. A result that nobody waits for any more is dropped.
 */
class RealPinViewModel(
    private val gate: Gate,
    private val passes: PassHolder,
    private val settings: Settings,
    private val accounts: AccountStore,
    private val sync: SyncQueue,
) : ViewModel(), PinViewModel {
    private val shown = MutableStateFlow<PinState>(PinState.Enter(wrong = false))
    override val state: StateFlow<PinState> get() = shown

    private var purpose = Purpose.SETTINGS

    /** The running try of a PIN, check of a login or saving of a new PIN. */
    private var attempt: Job? = null

    /** The running wait at the prompt or in the login form, and before it the reading of what they show. */
    private var waiting: Job? = null

    /** The account whose login the form asks for. */
    private var account: AccountId? = null

    /** The pass for the new PIN, from the right login until the PIN is saved. */
    private var newPinPass: Pass? = null

    /** The first entry of the new PIN, while the second one is typed. */
    private var firstPin: String? = null

    /** Whether the stored PIN turned out to be unreadable. It stays so until a PIN can be read again. */
    private var pinUnreadable = false

    init {
        viewModelScope.launch {
            gate.passesEnded.collect {
                passes.pass = null
                appWasHidden()
            }
        }
    }

    /** The login form keeps its text, but its check ends without a result. Everything else begins again. */
    private fun appWasHidden() {
        if (shown.value !is PinState.ProveOwner) return open(purpose)
        stopAttempt()
        editForm { it.copy(checking = false) }
    }

    override fun open(purpose: Purpose) {
        this.purpose = purpose
        cancel()
        waiting = viewModelScope.launch { sitOutWait() }
    }

    override fun cancel() {
        stopAttempt()
        waiting?.cancel()
        newPinPass?.let(gate::close)
        newPinPass = null
        firstPin = null
        shown.value = PinState.Enter(wrong = false)
    }

    private fun stopAttempt() {
        attempt?.cancel()
        attempt = null
    }

    override fun enter(digits: String) {
        if (attempt?.isActive == true) return
        when (val now = shown.value) {
            is PinState.Enter, PinState.Unreadable -> {
                waiting?.cancel()
                shown.value = PinState.Enter(wrong = false)
                attempt = viewModelScope.launch { tryPin(digits) }
            }
            is PinState.ChooseNewPin -> enterNew(now.repeat, digits)
            else -> Unit
        }
    }

    private suspend fun tryPin(digits: String) {
        val result = withContext(NonCancellable) { gate.tryPin(digits, purpose) }
        if (!currentCoroutineContext().isActive) {
            // Cancelled meanwhile: nobody takes the pass.
            if (result is PinResult.Correct) gate.close(result.pass)
            return
        }
        pinUnreadable = result == PinResult.Unreadable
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

    // Forgot PIN

    override fun forgotPin() {
        val now = shown.value
        if (now !is PinState.Enter && now !is PinState.Wait && now != PinState.Unreadable) return
        stopAttempt()
        waiting?.cancel()
        waiting = viewModelScope.launch {
            val id = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
            val found = id?.let { accounts.account(it).first() }
            if (found == null) {
                log.error("Forgot PIN has no account")
                return@launch
            }
            account = found.id
            val left = (now as? PinState.Wait)?.seconds
            shown.value = PinState.ProveOwner(found.name, emptyField(), emptyField(), checking = false, left, message = null)
            countDown()
        }
    }

    /** Shows the time that is left of a wait in the form, which can be filled in meanwhile. */
    private suspend fun countDown() {
        while (true) {
            val left = gate.waiting()
            editForm { it.copy(waitSeconds = left) }
            if (left == null) return
            delay(1.seconds)
        }
    }

    private fun editForm(change: (PinState.ProveOwner) -> PinState.ProveOwner) {
        val form = shown.value as? PinState.ProveOwner ?: return
        shown.value = change(form)
    }

    override fun setUsername(text: String) = type { it.setUsername(text) }

    override fun setPassword(text: String) = type { it.setPassword(text) }

    private fun type(change: (LoginFields) -> LoginFields) = editForm { form ->
        if (form.checking) return@editForm form
        val fields = change(LoginFields(emptyList(), form.username, form.password, form.message))
        form.copy(username = fields.username, password = fields.password, message = fields.message)
    }

    override fun submitLogin() {
        val form = shown.value as? PinState.ProveOwner ?: return
        val id = account ?: return
        if (form.checking || form.waitSeconds != null) return
        val username = form.username.copy(error = null, marked = form.username.text.isEmpty())
        val password = form.password.copy(error = null, marked = form.password.text.isEmpty())
        // An empty field is no try, so it does not count.
        val complete = !username.marked && !password.marked
        shown.value = form.copy(username = username, password = password, checking = complete, message = null)
        if (!complete) return
        val login = Login(username.text, password.text)
        attempt = viewModelScope.launch { prove(id, login) }
    }

    private suspend fun prove(id: AccountId, login: Login) {
        val result = withContext(NonCancellable) { gate.proveOwner(id, login) }
        if (!currentCoroutineContext().isActive) {
            if (result is OwnerResult.Right) gate.close(result.pass)
            return
        }
        when (result) {
            // The pass is not valid if the app was hidden during the check.
            is OwnerResult.Right -> if (gate.isValid(result.pass, Purpose.NEW_PIN)) {
                waiting?.cancel()
                newPinPass = result.pass
                shown.value = PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null)
            } else {
                editForm { it.copy(checking = false) }
            }
            OwnerResult.Wrong -> {
                editForm {
                    it.copy(
                        username = it.username.copy(marked = true), password = it.password.copy(marked = true),
                        checking = false, message = Message(R.string.pin_prove_wrong),
                    )
                }
                restartCountDown()
            }
            is OwnerResult.WaitUntil -> {
                editForm { it.copy(checking = false, waitSeconds = result.remainingSeconds) }
                restartCountDown()
            }
            OwnerResult.NoAnswer -> editForm { it.copy(checking = false, message = Message(R.string.pin_prove_no_answer)) }
        }
    }

    private fun restartCountDown() {
        waiting?.cancel()
        waiting = viewModelScope.launch { countDown() }
    }

    private fun enterNew(repeat: Boolean, digits: String) {
        val first = firstPin
        if (!repeat || first == null) {
            firstPin = digits
            shown.value = PinState.ChooseNewPin(repeat = true, didNotMatch = false, message = null)
            return
        }
        firstPin = null
        if (digits != first) {
            shown.value = PinState.ChooseNewPin(repeat = false, didNotMatch = true, message = null)
            return
        }
        val pass = newPinPass ?: return
        attempt = viewModelScope.launch { saveNewPin(pass, digits) }
    }

    private suspend fun saveNewPin(pass: Pass, pin: String) {
        val saved = withContext(NonCancellable) {
            gate.setNewPin(pass, pin).also { saved ->
                // An unreadable PIN means an unreadable login too. It is saved now, so the failed parts can load again.
                if (saved && pinUnreadable) account?.let { sync.start(it, SyncQueue.Reason.MANUAL) }
            }
        }
        if (!currentCoroutineContext().isActive) return
        if (!saved) {
            shown.value = PinState.ChooseNewPin(repeat = false, didNotMatch = false, Message(R.string.pin_new_not_saved))
            return
        }
        newPinPass = null
        log.info("A new PIN is saved")
        tryPin(pin)
    }

    override fun back() {
        when (val now = shown.value) {
            is PinState.ProveOwner -> open(purpose)
            // While the new PIN is saved, there is nothing to go back to.
            is PinState.ChooseNewPin -> if (attempt?.isActive != true) {
                if (!now.repeat) return open(purpose)
                firstPin = null
                shown.value = PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null)
            }
            else -> Unit
        }
    }
}
