package app.suprnova.core.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TYPE = "text/plain"

/** The name that the dialog offers for the log. */
fun logFileName(now: LocalDateTime): String =
    "suprnova-log-" + DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT).format(now) + ".txt"

/**
 * Opens Android's dialog for saving the log when [model] says that the log is ready, and gives it the answer. Without an
 * app for the dialog the log goes to the app's folder. It has to stay on the screen while the dialog is open.
 */
@Composable
fun SaveLogDialog(model: SettingsViewModel) {
    val context = LocalContext.current
    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(TYPE), model::saveLogTo)
    LaunchedEffect(model) {
        model.saveDialogOpens.collect {
            try {
                if (onlyStandsIn(context)) model.saveLogToStorage() else dialog.launch(logFileName(LocalDateTime.now()))
            } catch (_: ActivityNotFoundException) {
                model.saveLogToStorage()
            }
        }
    }
}

/** Some TVs answer the request with a part of Android that only says no app can do it, and makes no file. */
private fun onlyStandsIn(context: Context): Boolean {
    val request = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(TYPE)
    return request.resolveActivity(context.packageManager)?.packageName?.endsWith(".frameworkpackagestubs") == true
}
