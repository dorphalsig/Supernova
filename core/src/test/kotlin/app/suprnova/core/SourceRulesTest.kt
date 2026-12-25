package app.suprnova.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Can only the PIN guard make a Pass or a Filter? Without one of them, no protected function and no read works. */
class SourceRulesTest {
    // `::Pass` would pass the constructor on without a bracket.
    private val creates = Regex("""(?<![\w])(Pass|Filter)\(|::\s*(Pass|Filter)\b(?!\.)""")

    /** RealGate, tests and the fakes in testFixtures may create them. */
    private fun mayCreate(file: File) =
        file.name == "RealGate.kt" || file.invariantSeparatorsPath.contains(Regex("/src/(test|androidTest|testFixtures)/"))

    private fun violations(path: File, source: String): List<String> =
        if (mayCreate(path)) emptyList()
        else source.lines().withIndex()
            .filter { (_, line) -> creates.containsMatchIn(line.substringBefore("//")) }
            .map { (index, line) -> "$path:${index + 1}: ${line.trim()}" }

    @Test
    fun noSourceCreatesAPassOrAFilter() {
        // Unit tests of a module run in its folder.
        val root = File("..").canonicalFile
        val sources = listOf("core", "tv", "tablet", "app").flatMap { module ->
            File(root, "$module/src").walk().filter { it.extension == "kt" || it.extension == "java" }.toList()
        }
        assertTrue("No sources found under $root", sources.any { it.name == "Gate.kt" })
        assertEquals(emptyList<String>(), sources.flatMap { violations(it, it.readText()) })
    }

    @Test
    fun theRuleSeesACreationAndAllowsTheRest() {
        val other = File("/x/core/src/main/kotlin/Other.kt")
        assertEquals(2, violations(other, "val p = Pass(Purpose.SETUP)\nval f = ids.map(::Filter)").size)
        assertEquals(0, violations(other, "class Pass internal constructor()\nfun setFilter(value: PassHolder)").size)
        assertEquals(0, violations(File("/x/core/src/main/kotlin/RealGate.kt"), "Pass(Purpose.SETUP)").size)
        assertEquals(0, violations(File("/x/core/src/testFixtures/kotlin/FakeGate.kt"), "Filter(id)").size)
    }
}
