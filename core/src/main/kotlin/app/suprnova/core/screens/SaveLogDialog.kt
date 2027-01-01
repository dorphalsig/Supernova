package app.suprnova.core.screens

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import app.suprnova.core.log.LOG_TYPE
import app.suprnova.core.log.dialogOnlyStandsIn
import app.suprnova.core.log.logFileName
import java.time.LocalDateTime

/**
 * Opens Android's dialog for saving the log when [model] says that the log is ready, and gives it the answer. Without an
 * app for the dialog the log goes to the app's folder. It has to stay on the screen while the dialog is open.
 */
@Composable
fun SaveLogDialog(model: SettingsViewModel) {
    val context = LocalContext.current
    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LOG_TYPE), model::saveLogTo)
    LaunchedEffect(model) {
        model.saveDialogOpens.collect {
            try {
                if (dialogOnlyStandsIn(context)) model.saveLogToStorage() else dialog.launch(logFileName(LocalDateTime.now()))
            } catch (_: ActivityNotFoundException) {
                model.saveLogToStorage()
            }
        }
    }
}
