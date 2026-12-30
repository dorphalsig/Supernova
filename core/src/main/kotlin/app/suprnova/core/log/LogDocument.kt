package app.suprnova.core.log

import android.content.Context
import android.content.Intent
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The type of the saved log. */
internal const val LOG_TYPE = "text/plain"

/** The name that Android's dialog offers for the log. */
internal fun logFileName(now: LocalDateTime): String =
    "suprnova-log-" + DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT).format(now) + ".txt"

/** Some TVs answer the request for a new file with a part of Android that only says no app can do it, and makes none. */
internal fun dialogOnlyStandsIn(context: Context): Boolean {
    val request = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(LOG_TYPE)
    return request.resolveActivity(context.packageManager)?.packageName?.endsWith(".frameworkpackagestubs") == true
}
