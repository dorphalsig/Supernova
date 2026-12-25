package app.suprnova.core.log

import org.slf4j.event.Level

private const val WAITING_LINES = 500

/**
 * Where the finished lines go. Loggers exist before the log file does, so the first lines wait here until
 * [RealLogFile] takes them.
 */
internal object LogOutput {
    /** True until the log file is there, so that a test build loses no debug line of the start. */
    @Volatile var debug = true

    private var file: RealLogFile? = null
    private val waiting = ArrayDeque<Pair<Level, String>>()

    /** Gives a finished line to the log file, or keeps it until there is one. */
    @Synchronized fun write(level: Level, line: String) {
        file?.let { return it.write(level, line) }
        if (waiting.size == WAITING_LINES) waiting.removeFirst()
        waiting.addLast(level to line)
    }

    /** Makes [next] the log file and hands it the waiting lines. */
    @Synchronized fun attach(next: RealLogFile, debugOn: Boolean) {
        file?.close()
        file = next
        debug = debugOn
        waiting.filter { debugOn || it.first != Level.DEBUG }.forEach { next.write(it.first, it.second) }
        waiting.clear()
    }

    /** For tests: as before the first log file. */
    @Synchronized fun detach() {
        file?.close()
        file = null
        debug = true
        waiting.clear()
    }
}
