package app.suprnova

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration

internal fun Context.isTelevision(): Boolean =
    getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

/** Starts [other] in place of this activity. Call it in onCreate and then return. */
internal fun Activity.switchTo(other: Class<out Activity>) {
    startActivity(Intent(this, other))
    finish()
}
