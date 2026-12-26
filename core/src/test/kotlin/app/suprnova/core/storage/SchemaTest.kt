package app.suprnova.core.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app have the tables, columns, keys and indexes of the build spec? */
@RunWith(AndroidJUnit4::class)
class SchemaTest {
    @Test
    fun theExportedSchemaIsTheOneOfSchemaSql() {
        val expected = describe(statementsOfSchemaSql())
        val actual = describe(statementsOfTheExport())
        assertEquals(expected.keys, actual.keys)
        for (table in expected.keys) assertEquals(table, expected.getValue(table), actual.getValue(table))
    }

    // A copy of build-spec/schema.sql.
    private fun statementsOfSchemaSql(): List<String> =
        javaClass.getResource("/schema.sql")!!.readText()
            .lines().joinToString("\n") { it.substringBefore("--") }
            .split(";").filter { it.isNotBlank() }

    // KSP writes this file on every build. Unit tests run in the folder of the module.
    private fun statementsOfTheExport(): List<String> {
        val versions = File("schemas/app.suprnova.core.storage.AppDatabase").listFiles()!!
        val newest = versions.maxBy { it.nameWithoutExtension.toInt() }
        val export = Json.parseToJsonElement(newest.readText())
        return export.field("database").field("entities").jsonArray.flatMap { entity ->
            val table = entity.text("tableName")
            val indices = entity.jsonObject["indices"]?.jsonArray.orEmpty()
            (listOf(entity) + indices).map { it.text("createSql").replace("\${TABLE_NAME}", table) }
        }
    }

    private fun JsonElement.field(name: String) = jsonObject.getValue(name)
    private fun JsonElement.text(name: String) = field(name).jsonPrimitive.content

    /** For each table everything that SQLite knows about it. */
    private fun describe(statements: List<String>): Map<String, List<String>> {
        val database = AndroidSQLiteDriver().open(":memory:")
        try {
            statements.forEach { database.execSQL(it) }
            val tables = database.rows(
                "SELECT name, sql FROM sqlite_master WHERE type = 'table' AND name NOT IN ('sqlite_sequence', 'android_metadata')",
            )
            return tables.associate { (table, sql) ->
                // Name, type, NOT NULL, default and place in the primary key. The order of the columns does not matter.
                val columns = database.rows("""SELECT name, type, "notnull", dflt_value, pk FROM pragma_table_info('$table')""")
                    .map { "column $it" }
                val keys = database.rows("""SELECT "from", "table", "to", on_update, on_delete FROM pragma_foreign_key_list('$table')""")
                    .map { "foreign key $it" }
                val indexes = database.rows("""SELECT name, "unique", origin FROM pragma_index_list('$table')""").map { index ->
                    val name = index[0]
                    val parts = database.rows("SELECT name FROM pragma_index_info('$name') ORDER BY seqno").map { it[0] }
                    "index $index $parts"
                }
                val counts = "AUTOINCREMENT ${"AUTOINCREMENT" in sql.orEmpty()}"
                table!! to (columns + keys + indexes + counts).sorted()
            }
        } finally {
            database.close()
        }
    }

    private fun SQLiteConnection.rows(sql: String): List<List<String?>> {
        val statement = prepare(sql)
        try {
            return buildList {
                while (statement.step()) {
                    add(List(statement.getColumnCount()) { if (statement.isNull(it)) null else statement.getText(it) })
                }
            }
        } finally {
            statement.close()
        }
    }
}
