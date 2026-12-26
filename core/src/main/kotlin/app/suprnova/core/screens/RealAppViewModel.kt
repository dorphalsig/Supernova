package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SettingName
import app.suprnova.core.connections.Connections
import app.suprnova.core.hosts.HostList
import app.suprnova.core.log.LogFile
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * Decides which screen the app starts with, and starts the rest of the app after the first content.
 *
 * @param hosts a function, because the host list is only needed early while the notice about pictures is not seen
 * @param createPlayingParts creates what the first screen does not need
 */
class RealAppViewModel(
    private val settings: Settings,
    private val logFile: LogFile,
    private val accounts: AccountStore,
    private val hosts: () -> HostList,
    private val connections: Connections,
    private val sync: SyncQueue,
    private val createPlayingParts: () -> Unit,
) : ViewModel(), AppViewModel {
    private val shown = MutableStateFlow(StartScreen.NOTHING)
    override val start: StateFlow<StartScreen> get() = shown

    init {
        viewModelScope.launch { shown.value = decide() }
    }

    private suspend fun decide(): StartScreen {
        // A test build logs debug messages whatever this says.
        logFile.setDebug(settings.get(SettingName.DEBUG_LOG) == "1")
        if (settings.get(SettingName.SETUP_FINISHED) != "1") {
            accounts.deleteUnfinished()
            log.info("The app starts with the setup")
            return StartScreen.SETUP
        }
        val noticeNeeded = settings.get(SettingName.PICTURE_NOTICE_SEEN) != "1" &&
            hosts().pictureNoticeNeeded.filterNotNull().first()
        return if (noticeNeeded) StartScreen.LOADING else StartScreen.LIVE_TV
    }

    override fun firstContentShown() {
        viewModelScope.launch {
            val id = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
            val account = id?.let { accounts.account(it).first() }
            if (account == null) {
                log.error("The app has no account to start with")
                return@launch
            }
            connections.setLimit(account.id, account.maxConnections, account.catalogCounts)
            createPlayingParts()
            sync.start(account.id, SyncQueue.Reason.OPENED)
        }
    }
}
