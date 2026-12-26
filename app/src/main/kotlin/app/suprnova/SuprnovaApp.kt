package app.suprnova

import android.app.Application
import android.content.res.AssetManager
import androidx.work.Configuration
import app.suprnova.core.graph.AppParts
import app.suprnova.core.graph.CoreGraph
import java.net.URI
import org.json.JSONObject
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("app")

/**
 * Creates the parts of the app once for each process, and starts what needs no screen: the log, the handler for
 * uncaught errors and the daily work. It also configures WorkManager, whose own initializer the manifest removes.
 */
open class SuprnovaApp : Application(), Configuration.Provider {
    /** The one object graph of the process. */
    val parts: AppParts by lazy { createParts() }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(parts.dailyWork.factory).build()

    override fun onCreate() {
        super.onCreate()
        val parts = parts
        logUncaughtErrors()
        log.info("The app starts")
        parts.dailyWork.schedule()
    }

    /** The real parts. A test returns fakes. */
    protected open fun createParts(): AppParts =
        // The log file first, so that it has every line of the start.
        CoreGraph(this, publicHosts(assets)).also { it.logFile }

    private fun logUncaughtErrors() {
        val earlier = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // The logger writes the classes and stack lines of an error and its causes, never a message.
            log.error("The app ends with an uncaught error", error)
            earlier?.uncaughtException(thread, error)
        }
    }
}

/** The hosts of all lines of guide-sources.json, also of those that are switched off. */
internal fun publicHosts(assets: AssetManager): Set<String> {
    val text = assets.open("guide-sources.json").bufferedReader().use { it.readText() }
    val sources = JSONObject(text).getJSONArray("sources")
    return (0 until sources.length()).map { URI(sources.getJSONObject(it).getString("address")).host }.toSet()
}
