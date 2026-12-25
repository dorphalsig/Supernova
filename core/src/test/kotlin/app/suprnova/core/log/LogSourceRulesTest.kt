package app.suprnova.core.log

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does every part log through SLF4J, with a text that is fixed in the code? Only then does the filter protect. */
class LogSourceRulesTest {
    private val otherWays = Regex(
        """android\.util\.Log\b|\bLog\.(v|d|i|w|e|wtf|println)\(|\bprint(ln)?\(|printStackTrace|System\.(out|err)\b""" +
            """|\bTimber\b|java\.util\.logging|\.(atTrace|atDebug|atInfo|atWarn|atError|atLevel)\s*\(""",
    )

    /** A logger is a `log`, or is used at once. Then the next rule finds its messages. */
    private val logger = Regex("""LoggerFactory\s*\.\s*getLogger\s*\(""")
    private val namedLogger = Regex("""(\blog\s*(:\s*Logger\s*)?=\s*(org\.slf4j\.)?)$""")
    private val partName = Regex("""^"[a-z][a-z.]*"\)""")
    private val usedAtOnce = Regex("""^"[a-z][a-z.]*"\)\s*\.\s*(trace|debug|info|warn|error)\s*\(""")

    private val message = Regex("""(\blog|getLogger\s*\([^()]*\))\s*\??\.\s*(trace|debug|info|warn|error)\s*\(""")
    private val fixedText = Regex("""^\s*"([^"\\$\n]|\\.)*"\s*[,)]""")

    private fun violations(source: String): List<String> {
        val code = source.lines().joinToString("\n") {
            if (it.trimStart().startsWith("//") || it.trimStart().startsWith("*")) "" else it
        }
        fun at(index: Int) = "${code.take(index).count { it == '\n' } + 1}: ${code.substring(index).substringBefore('\n').trim()}"
        val loggers = logger.findAll(code).filter {
            val rest = code.substring(it.range.last + 1)
            !partName.containsMatchIn(rest) || !(namedLogger.containsMatchIn(code.take(it.range.first)) || usedAtOnce.containsMatchIn(rest))
        }
        val messages = message.findAll(code).filterNot { fixedText.containsMatchIn(code.substring(it.range.last + 1)) }
        return (otherWays.findAll(code) + loggers + messages).map { at(it.range.first) }.toList()
    }

    @Test
    fun noSourceLogsInAnotherWayOrWithVariablesInTheText() {
        val root = File("..").canonicalFile
        val sources = listOf("core", "tv", "tablet", "app").flatMap { module ->
            File(root, "$module/src").walk().filter { it.extension == "kt" || it.extension == "java" }.toList()
        }.filterNot { it.invariantSeparatorsPath.contains(Regex("/src/(test|androidTest|testFixtures)/|/core/log/")) }
        assertTrue("No sources found under $root", sources.any { it.name == "CoreGraph.kt" })
        assertEquals(emptyList<String>(), sources.flatMap { file -> violations(file.readText()).map { "$file:$it" } })
    }

    @Test
    fun theRuleRefuses() {
        listOf(
            """android.util.Log.d("a", "b")""", """Log.e(TAG, "b")""", """println("x")""", "e.printStackTrace()", "System.out.print(1)",
            "Timber.d(x)", """log.atInfo().log("x")""",
            "log.info(\"Open \$url\")", "log.info(\"Open \${a.url}\")", """log.info("Open " + url)""", "log.info(text)",
            "log.debug(\n    text, 1)", "log.info(\"\"\"Open\"\"\")",
            """LoggerFactory.getLogger("sync").info(text)""",
            """private val logger = LoggerFactory.getLogger("sync")""", "val log = LoggerFactory.getLogger(name)",
        ).forEach { assertTrue(it, violations(it).isNotEmpty()) }
    }

    @Test
    fun theRuleAllows() {
        listOf(
            """private val log = LoggerFactory.getLogger("tv.frame")""", """LoggerFactory.getLogger("graph").debug("Created")""",
            """log.info("Playback of channel {} stopped after {} s", number, seconds)""",
            "log.warn(\n    \"Refused\",\n    error,\n)", """log.info("A \"quoted\" word")""", "// println(x)", "dialog.info(x)",
        ).forEach { assertEquals(it, emptyList<String>(), violations(it)) }
    }
}
