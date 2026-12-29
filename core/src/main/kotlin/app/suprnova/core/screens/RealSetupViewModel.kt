package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.R
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.Login
import app.suprnova.core.common.Message
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.TypedAddress
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.Pass
import app.suprnova.core.secrets.Vault
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.UserStore
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.LoginSource
import app.suprnova.core.xc.Servers
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/** The account of the login check, before there is one. */
private val TEMPORARY = AccountId(0)

private val SERVER_FAULTS = setOf(500, 502, 503, 504)

/** The logic of the setup: the steps of the setup table of the build spec, in one setup pass. Everything runs on main. */
class RealSetupViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val accounts: AccountStore,
    private val users: UserStore,
    private val vault: Vault,
    private val connections: Connections,
    private val servers: Servers,
    private val addresses: TypedAddress,
    private val sync: SyncQueue,
    private val device: DeviceFacts,
    private val zone: () -> ZoneId,
) : ViewModel(), SetupViewModel {
    private val lowMemory = device.totalMemory < Tunables.LOW_MEMORY

    private val shown = MutableStateFlow(if (lowMemory) SetupState.MemoryNotice else emptyForm())
    override val state: StateFlow<SetupState> get() = shown

    private val pass = viewModelScope.async {
        gate.startSetup().also { if (it == null) shown.value = SetupState.Finished }
    }

    /** The running login check. Back can stop it; the saving that follows it cannot be stopped. */
    private var check: Job? = null
    private var permit: Permit? = null

    private var account: AccountId? = null
    private var firstPin: String? = null
    private var savingPin = false

    init {
        if (lowMemory) {
            viewModelScope.launch {
                if (settings.get(SettingName.LOW_MEMORY_NOTICE_SEEN) == "1") showForm()
            }
        }
    }

    private fun showForm() = shown.update { if (it == SetupState.MemoryNotice) emptyForm() else it }

    override fun continueAfterMemoryNotice() {
        showForm()
        // With a full storage the notice shows again at the next setup, which does no harm.
        viewModelScope.launch { settings.set(SettingName.LOW_MEMORY_NOTICE_SEEN, "1") }
    }

    // The form

    override fun setAddress(index: Int, text: String) = edit { form ->
        val old = form.addresses.getOrNull(index) ?: return@edit form
        if (old.text == text) return@edit form
        val cleared = form.changed(old)
        cleared.copy(addresses = cleared.addresses.mapIndexed { i, field -> if (i == index) old.typed(text).copy(note = noteFor(text)) else field })
    }

    override fun addAddress() = edit { it.copy(addresses = it.addresses + emptyField()) }

    override fun removeAddress(index: Int) = edit { form ->
        if (form.addresses.size < 2 || index !in form.addresses.indices) form
        else form.copy(addresses = form.addresses.filterIndexed { i, _ -> i != index })
    }

    override fun setUsername(text: String) = edit { form ->
        if (form.username.text == text) form else form.changed(form.username).copy(username = form.username.typed(text))
    }

    override fun setPassword(text: String) = edit { form ->
        if (form.password.text == text) form else form.changed(form.password).copy(password = form.password.typed(text))
    }

    override fun setAccountName(text: String) = edit { it.copy(accountName = it.accountName.typed(text)) }

    private fun edit(change: (SetupState.Form) -> SetupState.Form) =
        shown.update { if (it is SetupState.Form && !it.checking) change(it) else it }

    /** The first change in a marked field removes the message. The field loses its mark by [typed]. */
    private fun SetupState.Form.changed(field: Field): SetupState.Form = if (!field.marked) this else copy(
        addresses = addresses.map { it.copy(error = null) },
        username = username.copy(error = null),
        password = password.copy(error = null),
        message = null,
    )

    private fun Field.typed(text: String) = Field(text, error = null, marked = false, note = note)

    private fun noteFor(text: String): Message? {
        val typed = text.trim()
        val plain = when {
            typed.startsWith("https://", ignoreCase = true) -> false
            typed.startsWith("http://", ignoreCase = true) -> typed.length > "http://".length
            else -> typed.isNotEmpty()
        }
        return if (plain) Message(R.string.common_address_not_encrypted) else null
    }

    // The login check

    override fun submit() {
        val form = shown.value as? SetupState.Form ?: return
        if (form.checking) return
        val cleaned = form.addresses.map { if (it.text.isEmpty()) null else addresses.clean(it.text) }
        // The new form has no old marks and no old message.
        val checked = form.copy(
            addresses = form.addresses.mapIndexed { i, field -> field.copy(error = null, marked = cleaned[i] == null) },
            username = form.username.copy(error = null, marked = form.username.text.isEmpty()),
            password = form.password.copy(error = null, marked = form.password.text.isEmpty()),
            message = null,
        )
        val usable = (checked.addresses + checked.username + checked.password).none { it.marked }
        shown.value = checked.copy(checking = usable)
        val started = viewModelScope.launch {
            // Continue also means that the privacy notice was seen. A full storage shows at the account.
            settings.set(SettingName.PRIVACY_NOTICE_SEEN, "1")
            if (usable) logIn(checked, cleaned.filterNotNull())
        }
        if (usable) check = started
    }

    private suspend fun logIn(form: SetupState.Form, urls: List<String>) {
        val pass = pass.await() ?: return
        val login = Login(form.username.text, form.password.text)
        val (result, place) = ask(urls, login)
        check = null
        log.debug("The login check of the setup ended")
        when (result) {
            is LoginCheck.Right -> save(pass, form, urls, ServerNumber(place + 1), login, result.facts)
            LoginCheck.WrongLogin -> fail { it.refused() }
            LoginCheck.NoAnswer -> if (device.hasNetwork) fail { it.unanswered() } else fail(R.string.common_login_no_network)
            is LoginCheck.OtherCode -> fail { it.copy(message = otherCode(result.code)) }
            is LoginCheck.Expired -> fail { it.copy(message = expired(result.expiresAt)) }
            LoginCheck.TooManyRequests, LoginCheck.NotNow -> fail(R.string.common_login_too_many_requests)
            LoginCheck.LoginUnreadable -> fail(R.string.common_login_not_stored)
        }
    }

    /**
     * Tries the addresses in their order until one gives a usable answer. Returns the answer and the place of its address.
     * Without one, a server that answered with another code says more than one that was not reached.
     */
    private suspend fun ask(urls: List<String>, login: Login): Pair<LoginCheck, Int> {
        connections.setLimit(TEMPORARY, 1, true)
        val open = connections.openForSync(TEMPORARY, onScreen = true) ?: return LoginCheck.NotNow to 0
        permit = open
        return open.use {
            var unusable: Pair<LoginCheck, Int> = LoginCheck.NoAnswer to 0
            for ((place, url) in urls.withIndex()) {
                when (val result = servers.checkNew(it, url, LoginSource.Typed(login))) {
                    LoginCheck.NoAnswer -> Unit
                    is LoginCheck.OtherCode -> if (unusable.first == LoginCheck.NoAnswer) unusable = result to place
                    else -> return@use result to place
                }
            }
            unusable
        }
    }

    private suspend fun save(
        pass: Pass, form: SetupState.Form, urls: List<String>, worked: ServerNumber, login: Login, facts: AccountFacts,
    ) {
        val name = form.accountName.text.ifBlank { urls.first().toHttpUrl().host }
        val id = when (val created = accounts.create(name, urls, worked, facts)) {
            is Written.Ok -> created.value
            Written.StorageFull -> return fail(R.string.common_storage_full)
        }
        if (vault.saveLogin(pass, id, login) !is VaultResult.Ok) {
            // If this delete fails too, the next start removes the account of the unfinished setup.
            accounts.delete(id)
            return fail(R.string.common_login_not_stored)
        }
        servers.changed(id)
        connections.setLimit(id, facts.maxConnections, catalogCounts = false)
        account = id
        log.info("The account of the setup is saved")
        shown.value = choosePin()
    }

    private fun fail(change: (SetupState.Form) -> SetupState.Form) =
        shown.update { if (it is SetupState.Form) change(it).copy(checking = false) else it }

    private fun fail(message: Int) = fail { it.copy(message = Message(message)) }

    private fun SetupState.Form.refused() = copy(
        username = username.copy(marked = true),
        password = password.copy(marked = true, error = Message(R.string.common_login_wrong)),
    )

    /** All addresses are marked, and the message stands below the last one. */
    private fun SetupState.Form.unanswered() = copy(
        addresses = addresses.mapIndexed { i, field ->
            field.copy(marked = true, error = if (i == addresses.lastIndex) Message(R.string.common_login_no_answer) else null)
        },
    )

    /** Codes of a fault in the server. Other codes above 500 are no such sign: a provider answers a wrong password with 513. */
    private fun otherCode(code: Int): Message {
        val text = if (code in SERVER_FAULTS) R.string.common_login_server_problem else R.string.common_login_other_code
        return Message(text, listOf(code))
    }

    private fun expired(at: Long?): Message = if (at == null) {
        Message(R.string.common_login_expired)
    } else {
        Message(R.string.common_login_expired_on, listOf(Instant.ofEpochSecond(at).atZone(zone()).toLocalDate()))
    }

    // The PIN

    override fun enterPin(digits: String) {
        val now = shown.value as? SetupState.ChoosePin ?: return
        if (savingPin) return
        when {
            !now.repeat -> {
                firstPin = digits
                shown.value = choosePin(repeat = true)
            }
            digits != firstPin -> shown.value = choosePin(didNotMatch = true)
            else -> {
                savingPin = true
                viewModelScope.launch {
                    finish(digits)
                    savingPin = false
                }
            }
        }
    }

    private suspend fun finish(pin: String) {
        val pass = pass.await() ?: return
        val account = account ?: return
        if (gate.setFirstPin(pass, pin) && saveOwner(account) && gate.finishSetup(pass)) {
            log.info("The setup is finished")
            sync.start(account, SyncQueue.Reason.FIRST_LOAD)
            shown.value = SetupState.Finished
        } else {
            log.warn("The PIN or the end of the setup could not be saved")
            shown.value = choosePin(message = Message(R.string.setup_pin_not_saved))
        }
    }

    private suspend fun saveOwner(account: AccountId): Boolean {
        val owner: ProfileId = when (val created = users.createOwner()) {
            is Written.Ok -> created.value
            Written.StorageFull -> return false
        }
        return settings.set(SettingName.ACCOUNT_IN_USE, account.value.toString()) is Written.Ok &&
            settings.set(SettingName.PROFILE_IN_USE, owner.value.toString()) is Written.Ok
    }

    override fun back() {
        when (val now = shown.value) {
            is SetupState.Form -> stopCheck()
            is SetupState.ChoosePin -> if (now.repeat && !savingPin) shown.value = choosePin()
            SetupState.MemoryNotice, SetupState.Finished -> Unit
        }
    }

    private fun stopCheck() {
        val running = check ?: return
        running.cancel()
        check = null
        // At once, so that the next Continue gets a permit.
        permit?.close()
        fail { it }
    }
}

private fun emptyField() = Field("", error = null, marked = false)

private fun emptyForm() = SetupState.Form(
    listOf(emptyField()), emptyField(), emptyField(), emptyField(), checking = false, message = null,
)

private fun choosePin(repeat: Boolean = false, didNotMatch: Boolean = false, message: Message? = null) =
    SetupState.ChoosePin(repeat, didNotMatch, message)
