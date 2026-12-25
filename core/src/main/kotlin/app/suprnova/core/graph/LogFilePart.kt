package app.suprnova.core.graph

import app.suprnova.core.log.LogFile
import app.suprnova.core.log.RealLogFile
import java.io.File

internal fun logFilePart(graph: CoreGraph): LogFile {
    val context = graph.context
    // A test build has a version name that ends in "-test". Its files lie where a computer can fetch them.
    val testBuild = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().endsWith("-test")
    val shared = context.getExternalFilesDir(null)
    val folder = shared.takeIf { testBuild } ?: File(context.filesDir, "log")
    return RealLogFile(folder, context.cacheDir, shared, testBuild)
}
