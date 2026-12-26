package app.suprnova.core.graph

import android.net.Uri
import androidx.lifecycle.ViewModel
import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.common.Scope
import app.suprnova.core.screens.SettingsState
import app.suprnova.core.screens.SettingsViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Empty settings that say "Not built yet" until the task of the logic writes them. */
internal fun settingsViewModelPart(graph: CoreGraph): SettingsViewModel = NoSettingsViewModel(graph.deviceFacts.appVersion)

private class NoSettingsViewModel(appVersion: String) : ViewModel(), SettingsViewModel {
    override val state = MutableStateFlow(
        SettingsState(
            needsPin = false, account = null, form = null, status = null, scopes = emptyList(), saved = emptyList(),
            publicGuides = false, guideHosts = emptyList(), providerPictures = false, pictureHosts = emptyList(),
            channelReference = false, providerHosts = emptyList(), debugLog = false, logPath = null,
            appVersion = appVersion, message = Message(R.string.common_not_built),
        ),
    ).asStateFlow()
    override val saveDialogOpens = MutableSharedFlow<Unit>().asSharedFlow()
    override fun open() = Unit
    override fun leave() = Unit
    override fun refreshCatalog() = Unit
    override fun setAddress(index: Int, text: String) = Unit
    override fun addAddress() = Unit
    override fun removeAddress(index: Int) = Unit
    override fun setUsername(text: String) = Unit
    override fun setPassword(text: String) = Unit
    override fun editAccount(open: Boolean) = Unit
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
