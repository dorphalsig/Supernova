package app.suprnova.core.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.secrets.Vault
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The logic of Settings, so far of the section Account without saving. The functions of the other sections have no effect.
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
    appVersion: String,
) : ViewModel(), SettingsViewModel {
    private val shown = MutableStateFlow(
        SettingsState(
            needsPin = true, account = null, form = null, status = null, scopes = emptyList(), saved = emptyList(),
            publicGuides = false, guideHosts = emptyList(), providerPictures = false, pictureHosts = emptyList(),
            channelReference = false, providerHosts = emptyList(), debugLog = false, logPath = null,
            appVersion = appVersion, message = null,
        ),
    )
    override val state: StateFlow<SettingsState> get() = shown
    override val saveDialogOpens: SharedFlow<Unit> = MutableSharedFlow<Unit>().asSharedFlow()

    private var pass: Pass? = null

    /** The account in use, once it is read. */
    private var account: AccountId? = null

    /** The reading of the saved values for the form. */
    private var opening: Job? = null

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
        shown.update { it.copy(needsPin = openPass() == null) }
    }

    override fun leave() {
        opening?.cancel()
        pass?.let(gate::close)
        pass = null
        passes.pass = null
        shown.update { it.copy(needsPin = true, form = null, message = null) }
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
            shown.update { it.copy(form = null) }
            return
        }
        // A second tap must not replace what was typed meanwhile.
        if (shown.value.form != null || opening?.isActive == true) return
        val facts = shown.value.account ?: return
        opening = viewModelScope.launch {
            val username = when (val saved = vault.username(pass, facts.id)) {
                is VaultResult.Ok -> saved.value.orEmpty()
                VaultResult.Unreadable -> ""
                VaultResult.PassRefused -> return@launch
            }
            shown.update { it.copy(form = formOf(facts, username)) }
        }
    }

    private fun formOf(account: Account, username: String) = AccountForm(
        addresses = account.servers.sortedBy { it.number.value }.map { addressField(it.url) },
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
            if (form == null || form.checking) return@update state
            val fields = change(LoginFields(form.addresses, form.username, form.password, form.message))
            state.copy(
                form = form.copy(
                    addresses = fields.addresses, username = fields.username, password = fields.password, message = fields.message,
                ),
            )
        }
    }

    override fun saveAccount() = Unit
    override fun saveScopes(scopes: List<Scope>) = Unit
    override fun setPublicGuides(on: Boolean) = Unit
    override fun setProviderPictures(on: Boolean) = Unit
    override fun setChannelReference(on: Boolean) = Unit
    override fun setDebugLog(on: Boolean) = Unit
    override fun saveLog() = Unit
    override fun saveLogTo(target: Uri) = Unit
    override fun saveLogToStorage() = Unit
}
