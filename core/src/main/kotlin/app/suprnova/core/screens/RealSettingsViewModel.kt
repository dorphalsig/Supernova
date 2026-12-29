package app.suprnova.core.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.Login
import app.suprnova.core.common.Message
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.TypedAddress
import app.suprnova.core.common.VaultResult
import app.suprnova.core.connections.Connections
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.secrets.Vault
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.LoginSource
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.XcApi
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The logic of Settings, so far of the section Account. The functions of the other sections have no effect.
 *
 * A command works only while the pass of the PIN is valid, and asks for the PIN again otherwise. The saved password is
 * never read. Everything runs on main.
 *
 * @param passes holds the pass that the PIN prompt got
 */
class RealSettingsViewModel(
    private val gate: Gate,
    private val passes: PassHolder,
    private val settings: Settings,
    private val accounts: AccountStore,
    private val vault: Vault,
    private val sync: SyncQueue,
    servers: Servers,
    connections: Connections,
    xcApi: XcApi,
    catalog: CatalogStore,
    private val addresses: TypedAddress,
    private val device: DeviceFacts,
    private val zone: () -> ZoneId,
) : ViewModel(), SettingsViewModel {
    private val saver = LoginSaver(servers, connections, xcApi, catalog, accounts, vault, sync)

    private val shown = MutableStateFlow(
        SettingsState(
            needsPin = true, account = null, username = null, form = null, status = null, scopes = emptyList(), saved = emptyList(),
            publicGuides = false, guideHosts = emptyList(), providerPictures = false, pictureHosts = emptyList(),
            channelReference = false, providerHosts = emptyList(), debugLog = false, logPath = null,
            appVersion = device.appVersion, message = null,
        ),
    )
    override val state: StateFlow<SettingsState> get() = shown
    override val saveDialogOpens: SharedFlow<Unit> = MutableSharedFlow<Unit>().asSharedFlow()

    private var pass: Pass? = null

    /** The account in use, once it is read. */
    private var account: AccountId? = null

    /** The reading of the saved values for the form. */
    private var opening: Job? = null

    /** The running check of a changed login. Cancel can stop it; the saving that follows it cannot be stopped. */
    private var check: Job? = null

    /** The pass that the running saving writes with. It is closed only after it. */
    private var storing: Pass? = null

    init {
        viewModelScope.launch {
            val id = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
            if (id == null) {
                log.error("Settings has no account")
                return@launch
            }
            account = id
            accounts.account(id).collect { facts -> shown.update { it.copy(account = facts) } }
        }
        viewModelScope.launch { sync.status.collect { status -> shown.update { it.copy(status = status) } } }
        viewModelScope.launch { gate.passesEnded.collect { openPass() } }
    }

    override fun open() {
        val offered = passes.pass
        passes.pass = null
        if (offered != null && gate.isValid(offered, Purpose.SETTINGS)) pass = offered
        val valid = openPass()
        shown.update { it.copy(needsPin = valid == null) }
        if (valid != null) viewModelScope.launch { readUsername(valid, shown.first { it.account != null }.account!!.id) }
    }

    override fun leave() {
        opening?.cancel()
        stopCheck()
        pass?.takeIf { it !== storing }?.let(gate::close)
        pass = null
        passes.pass = null
        shown.update { it.copy(needsPin = true, username = null, form = null, message = null) }
    }

    /** The valid pass, or null. Without one, the state asks for the PIN. */
    private fun openPass(): Pass? {
        val valid = pass?.takeIf { gate.isValid(it, Purpose.SETTINGS) }
        if (valid == null) shown.update { it.copy(needsPin = true) }
        return valid
    }

    override fun refreshCatalog() {
        openPass() ?: return
        account?.let { sync.start(it, SyncQueue.Reason.MANUAL) }
    }

    override fun editAccount(open: Boolean) {
        val pass = openPass() ?: return
        if (!open) {
            opening?.cancel()
            stopCheck()
            shown.update { it.copy(form = null) }
            return
        }
        // A second tap must not replace what was typed meanwhile.
        if (shown.value.form != null || opening?.isActive == true) return
        val facts = shown.value.account ?: return
        opening = viewModelScope.launch {
            val username = when (val saved = readUsername(pass, facts.id)) {
                is VaultResult.Ok -> saved.value.orEmpty()
                VaultResult.Unreadable -> ""
                VaultResult.PassRefused -> return@launch
            }
            shown.update { it.copy(form = formOf(facts, username)) }
        }
    }

    private suspend fun readUsername(pass: Pass, account: AccountId): VaultResult<String?> {
        val saved = vault.username(pass, account)
        if (saved is VaultResult.Ok) shown.update { it.copy(username = saved.value) }
        return saved
    }

    private fun formOf(account: Account, username: String) = AccountForm(
        addresses = account.urls.map(::addressField),
        username = emptyField().typed(username),
        password = emptyField(),
        checking = false,
        message = null,
    )

    override fun setAddress(index: Int, text: String) = edit { it.setAddress(index, text) }

    override fun addAddress() = edit { it.addAddress() }

    override fun removeAddress(index: Int) = edit { it.removeAddress(index) }

    override fun setUsername(text: String) = edit { it.setUsername(text) }

    override fun setPassword(text: String) = edit { it.setPassword(text) }

    private fun edit(change: (LoginFields) -> LoginFields) {
        openPass() ?: return
        shown.update { state ->
            val form = state.form
            if (form == null || form.checking) state else state.copy(form = form.withLogin(change))
        }
    }

    private fun AccountForm.withLogin(change: (LoginFields) -> LoginFields): AccountForm {
        val fields = change(LoginFields(addresses, username, password, message))
        return copy(addresses = fields.addresses, username = fields.username, password = fields.password, message = fields.message)
    }

    // Saving

    override fun saveAccount() {
        val pass = openPass() ?: return
        val form = shown.value.form ?: return
        val account = shown.value.account ?: return
        if (form.checking || storing != null) return
        val cleaned = form.addresses.map { if (it.text.isEmpty()) null else addresses.clean(it.text) }
        // Without a new username or password the saved login stays. A new username needs the password with it.
        val newLogin = form.username.text != shown.value.username.orEmpty() || form.password.text.isNotEmpty()
        val checked = form.copy(
            addresses = form.addresses.mapIndexed { i, field -> field.copy(error = null, marked = cleaned[i] == null) },
            username = form.username.copy(error = null, marked = form.username.text.isEmpty()),
            password = form.password.copy(error = null, marked = newLogin && form.password.text.isEmpty()),
            message = null,
        )
        val usable = (checked.addresses + checked.username + checked.password).none { it.marked }
        shown.update { it.copy(form = checked.copy(checking = usable)) }
        if (!usable) return
        val login = if (newLogin) Login(form.username.text, form.password.text) else null
        check = viewModelScope.launch { save(pass, account, cleaned.filterNotNull(), login) }
    }

    private suspend fun save(pass: Pass, account: Account, urls: List<String>, login: Login?) {
        val source = login?.let(LoginSource::Typed) ?: LoginSource.Saved(account.id)
        val checked = saver.check(account, urls, source)
        check = null
        log.debug("The check of the changed login ended")
        when {
            !gate.isValid(pass, Purpose.SETTINGS) -> {
                openPass()
                endCheck { it }
            }
            checked is Checked.Failed -> endCheck { form -> form.withLogin { it.failed(checked.result, device.hasNetwork, zone()) } }
            checked == Checked.OtherProvider -> endCheck { it.copy(message = Message(R.string.settings_other_provider)) }
            checked is Checked.Right -> store(pass, account, urls, login, checked)
        }
    }

    private suspend fun store(pass: Pass, account: Account, urls: List<String>, login: Login?, checked: Checked.Right) {
        storing = pass
        // Also a model that is cleared must not leave the addresses saved and the login not.
        withContext(NonCancellable) {
            when (saver.store(pass, account, urls, login, checked.facts)) {
                Stored.SAVED -> shown.update {
                    // After leaving, the username is read again with the next pass.
                    val name = if (login == null || it.needsPin) it.username else login.username
                    it.copy(username = name, form = null)
                }
                Stored.STORAGE_FULL -> endCheck { it.copy(message = Message(R.string.common_storage_full)) }
                Stored.NOT_STORABLE -> endCheck { it.copy(message = Message(R.string.common_login_not_stored)) }
                Stored.PASS_ENDED -> {
                    openPass()
                    endCheck { it }
                }
            }
            storing = null
            // Settings was left while it saved.
            if (this@RealSettingsViewModel.pass !== pass) gate.close(pass)
        }
    }

    /** The form can be edited again, after [change]. A form that was dropped stays dropped. */
    private fun endCheck(change: (AccountForm) -> AccountForm) =
        shown.update { state -> state.copy(form = state.form?.let { change(it).copy(checking = false) }) }

    private fun stopCheck() {
        val running = check ?: return
        running.cancel()
        check = null
        // At once, so that the connection is free for what comes next.
        saver.stop()
    }

    override fun saveScopes(scopes: List<Scope>) = Unit
    override fun setPublicGuides(on: Boolean) = Unit
    override fun setProviderPictures(on: Boolean) = Unit
    override fun setChannelReference(on: Boolean) = Unit
    override fun setDebugLog(on: Boolean) = Unit
    override fun saveLog() = Unit
    override fun saveLogTo(target: Uri) = Unit
    override fun saveLogToStorage() = Unit
}
