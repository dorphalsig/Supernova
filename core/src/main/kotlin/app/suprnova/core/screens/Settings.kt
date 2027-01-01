package app.suprnova.core.screens

import android.net.Uri
import app.suprnova.core.common.Message
import app.suprnova.core.common.Scope
import app.suprnova.core.hosts.ProviderHost
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.sync.CatalogStatus
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface SettingsViewModel {
    val state: StateFlow<SettingsState>
    val saveDialogOpens: SharedFlow<Unit>                                     // the log is ready, the screen opens Android's dialog
    fun open()                                                                // takes the pass from PassHolder
    fun leave()                                                               // Gate.close(pass)
    fun refreshCatalog()
    fun setAddress(index: Int, text: String)
    fun addAddress()
    fun removeAddress(index: Int)
    fun setUsername(text: String)
    fun setPassword(text: String)
    fun editAccount(open: Boolean)                                            // true: form with the saved values. false: form is null, the input is dropped
    fun saveAccount()                                                         // form is null after success
    fun saveScopes(scopes: List<Scope>)
    fun setPublicGuides(on: Boolean)
    fun setProviderPictures(on: Boolean)
    fun setChannelReference(on: Boolean)
    fun setDebugLog(on: Boolean)
    fun saveLog()                                                             // prepares the file
    fun saveLogTo(target: Uri?)                                               // the answer of the dialog, null if it made no file. Needs no pass
    fun saveLogToStorage()                                                    // no app handles the dialog. Needs no pass
}

data class SettingsState(val needsPin: Boolean, val account: Account?, val username: String?, val form: AccountForm?, val status: CatalogStatus?,
                         val scopes: List<ScopeCount>, val saved: List<Scope>,
                         val publicGuides: Boolean, val guideHosts: List<String>, val providerPictures: Boolean, val pictureHosts: List<String>,
                         val channelReference: Boolean, val providerHosts: List<ProviderHost>, val debugLog: Boolean, val logPath: String?,
                         val appVersion: String, val message: Message?)

data class AccountForm(val addresses: List<Field>, val username: Field, val password: Field, val checking: Boolean, val message: Message?)
