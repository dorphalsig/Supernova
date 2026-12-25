package app.suprnova.core.checks

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ScreenTablesTest {
    /** Are the copies of the tables still those of the build spec? Runs where the project's files are, so not on GitHub. */
    @Test
    fun theCopiesAreTheTablesOfTheBuildSpec() {
        val folder = File(System.getenv("SUPRNOVA_BUILD_SPEC") ?: "/mnt/project-files/suprnova/architecture/build-spec", "screen-tests")
        assumeTrue("No build spec in $folder", folder.isDirectory)
        for (name in listOf("layout.csv", "actions.csv")) {
            assertTrue("$name differs. Copy it from $folder to core/src/testFixtures/resources/screen-tests", File(folder, name).readText() == ScreenTables.text(name))
        }
    }

    @Test
    fun everyRowIsRead() {
        assertEquals(ScreenTables.text("layout.csv").trim().lines().size - 1, ScreenTables.layout.size)
        assertEquals(ScreenTables.text("actions.csv").trim().lines().size - 1, ScreenTables.actions.size)
        val title = ScreenTables.layout.first { it.frame == "15" && it.part == "title" }
        assertEquals(48.0, title.box.x, 0.1)
        assertEquals(34.0, title.box.height, 0.1)
        assertEquals("Wrong login, no answer or an empty field", ScreenTables.actions.first { it.id == "N019" }.condition)
        assertEquals(listOf("a", "say \"b\", c", "", "d"), ScreenTables.cells("a,\"say \"\"b\"\", c\",,d"))
    }

    @Test
    fun namesLoseOnlyTheirNumber() {
        assertEquals(listOf("program", "topic", "chip", "key_delete", "row_menu_button"), listOf("program_1_2", "topic_radio", "chip_all", "key_delete", "row_menu_button_3").map(::kindOf))
    }

    @Test
    fun theLongNameHasTheMeasuredLength() = assertEquals(105, LONG_NAME.length)
}
