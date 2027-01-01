package app.suprnova.core.graph

import android.content.Context
import android.os.Build
import app.suprnova.core.log.LogFile
import app.suprnova.core.log.RealLogFile
import java.io.File

internal fun logFilePart(graph: CoreGraph): LogFile {
    val context = graph.context
    // A test build has a version name that ends in "-test". Its files lie where a computer can fetch them.
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    val testBuild = version.endsWith("-test")
    val shared = context.getExternalFilesDir(null)
    val folder = shared.takeIf { testBuild } ?: File(context.filesDir, "log")
    return RealLogFile(folder, context.cacheDir, shared, testBuild, header = { logHeader(context, version) })
}

/** The first lines of a saved log. They name the app and the device, and nothing of the user. */
private fun logHeader(context: Context, version: String): String {
    val screen = context.resources.displayMetrics
    return "Suprnova $version\n" +
        "Device: ${Build.MANUFACTURER} ${Build.MODEL}\n" +
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
        "Screen: ${screen.widthPixels}x${screen.heightPixels} px, density ${screen.densityDpi} dpi\n\n"
}
