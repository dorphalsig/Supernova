package app.suprnova.core.archtest

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does no text for the user stand in the code of the screens (DEC-69)? Such a text belongs in `strings.xml`. */
class ScreenTextsTest {
    private val folders = listOf("tv/src/main", "tablet/src/main", "core/src/main/kotlin/app/suprnova/core/screens")

    /** A literal right after one of these is never shown: test tags, log messages, names of animations and icons, crashes. */
    private val unseen = Regex(
        """(\btestTag\(\s*|\btag\s*=\s*|\blog\.(trace|debug|info|warn|error)\(\s*|\bgetLogger\(\s*|\blabel\s*=\s*""" +
            """|\berror\(\s*|\bImageVector\.Builder\(\s*|\b(icon|pathIcon)\(\s*)$""",
    )

    /** Keys, routes and tags such as `server_address`, `screen:`, `c:` or `topic_`. A word alone or with a space is not one. */
    private val key = Regex("""[a-z0-9]*([_:][a-z0-9]*)+""")

    /** The drawing of an icon: commands and numbers of an SVG path. */
    private val path = Regex("""(?=.*\d)[MmZzLlHhVvCcSsQqTtAa0-9 .,-]+""")

    /** The routes of the pages, which are the constants of `Pages.kt`. */
    private val route = Regex("""\bconst val [A-Z_]+ = $""")

    /** Every other literal with a letter, by file. */
    private val exceptions = mapOf(
        // Stored keys of the lists and the region.
        "LiveTvNames.kt" to setOf("favorites", "recent", "all") +
            // Names of areas, as `catalog` gives them. They are compared, the shown text comes from strings.xml.
            setOf("Arabic", "Kurdish", "South Asia", "Ex-Yugoslavia", "Latin America", "Africa", "Caribbean"),
        "LiveTvRegion.kt" to setOf("mine"),
        // Codes of the two groups of languages. The shown names come from strings.xml.
        "Movies.kt" to setOf("nordic", "exyu"),
        // Not shown: the value of a hidden input in logs.
        "Setup.kt" to setOf("Field"),
        // The beginnings of a typed address, the same in every language.
        "RealSetupViewModel.kt" to setOf("https://", "http://"),
        "SetupScreen.kt" to setOf("http://", "username", "password"),
        "Form.kt" to setOf("http://"),
        // Test tags that are passed on.
        "Menu.kt" to setOf("region"),
    )

    private fun violations(file: String, source: String): List<String> {
        val code = Code(source)
        return code.literals.filter { literal ->
            val text = literal.text
            text.any { it.isLetter() } && !key.matches(text) && !path.matches(text) &&
                !unseen.containsMatchIn(code.code.take(literal.start)) &&
                !(file == "Pages.kt" && route.containsMatchIn(code.code.take(literal.start))) && text !in exceptions[file].orEmpty()
        }.map { "${code.line(it.start)}: \"${it.text}\"" }
    }

    @Test
    fun noScreenHoldsATextForTheUser() {
        val found = folders.flatMap { sources(it) }.flatMap { file -> violations(file.name, file.readText()).map { "$file:$it" } }
        assertEquals(emptyList<String>(), found)
    }

    /** An exception that no file needs any more would hide the next text. */
    @Test
    fun everyExceptionIsStillNeeded() {
        val literals = folders.flatMap { sources(it) }.groupBy(File::getName)
            .mapValues { (_, files) -> files.flatMap { file -> Code(file.readText()).literals.map { it.text } }.toSet() }
        val unused = exceptions.flatMap { (file, texts) -> (texts - literals[file].orEmpty()).map { "$file: $it" } }
        assertEquals(emptyList<String>(), unused)
    }

    @Test
    fun theRuleRefusesATextAndAllowsTheRest() {
        listOf(
            """Text("Retry")""", """Text("No channels")""", """Text(text = "${'$'}n min")""", """val a = if (x) "Owner" else y""",
            "Text(\"\"\"Try again\"\"\")", """Text("${'$'}{stringResource(a)} left")""", """contentDescription = "Close"""",
            """Text("${'$'}{if (x) "Yes" else ""}")""",
        ).forEach { assertTrue(it, violations("A.kt", it).isNotEmpty()) }
        listOf(
            """Modifier.testTag("title")""", """log.info("Start: {}", screen)""", """"screen:${'$'}name" to "server_address"""",
            """icon("add", "M11.25 12.75H5.75Z")""", """Text("${'$'}a · ${'$'}{b}")""", "// \"Retry\"\n/* \"Stop\" */", """val c = '"'""",
        ).forEach { assertEquals(it, emptyList<String>(), violations("A.kt", it)) }
    }
}
