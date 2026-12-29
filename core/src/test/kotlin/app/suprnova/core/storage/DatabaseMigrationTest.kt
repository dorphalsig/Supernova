package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does the database of the installed app, version 2, keep the user's data under the new version? */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Version 2 as Room created it: the statements of its exported schema.
    private fun createVersion2(vararg rows: String) {
        val exported = Json.parseToJsonElement(File("schemas/app.suprnova.core.storage.AppDatabase/2.json").readText())
            .jsonObject.getValue("database").jsonObject
        val file = context.getDatabasePath(AppDatabase.NAME)
        file.parentFile!!.mkdirs()
        AndroidSQLiteDriver().open(file.absolutePath).use { connection ->
            for (entity in exported.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                (listOf(entity) + indices).forEach {
                    connection.execSQL(it.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            exported.getValue("setupQueries").jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
            connection.execSQL("PRAGMA user_version = 2")
            rows.forEach { connection.execSQL(it) }
        }
    }

    @Test
    fun loginFavoritesAndHistoryStayAndTheStoredMoviesAreCompleted() = runBlocking {
        // Login and PIN are in the vault file. What leads to them is the account and the settings here.
        createVersion2(
            "INSERT INTO account (id, name, created_at) VALUES (7, 'mine', 1)",
            "INSERT INTO server (account_id, position, address) VALUES (7, 0, 'http://server.example')",
            "INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, 'Owner', 5)",
            "INSERT INTO setting (name, value) VALUES ('account_in_use', '7'), ('setup_finished', '1')",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (1, 7, 1, '1', 'XXX', 0)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (2, 7, 1, '2', 'Adult Swim', 1)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (3, 7, 0, '3', 'XXX', 0)",
            "INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key) VALUES (1, 7, 1, 1, 9, 'a', 'a', 'a')",
            "INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key) VALUES (2, 7, 0, 2, 9, 'c', 'c', 'c')",
            "INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name) VALUES (3, 7, 0, 2, 'c', 'c')",
            "INSERT INTO favorite (profile_id, saved_entry_id, position) VALUES (1, 3, 0)",
            "INSERT INTO history (profile_id, saved_entry_id, season, episode, position_ms, duration_ms, watched_at) VALUES (1, 3, 0, 0, 0, 0, 100)",
        )
        val database = AppDatabase.open(context, AndroidSQLiteDriver())
        suspend fun rows(sql: String): List<List<String?>> = database.useReaderConnection { connection ->
            connection.usePrepared(sql) { statement ->
                buildList {
                    while (statement.step()) add(List(statement.getColumnCount()) { if (statement.isNull(it)) null else statement.getText(it) })
                }
            }
        }

        assertEquals(listOf(listOf("7", "mine")), rows("SELECT id, name FROM account"))
        assertEquals(listOf(listOf("http://server.example")), rows("SELECT address FROM server"))
        assertEquals(listOf(listOf("account_in_use", "7"), listOf("setup_finished", "1")), rows("SELECT name, value FROM setting ORDER BY name"))
        assertEquals(listOf(listOf("Owner", null)), rows("SELECT name, movie_language FROM profile"))
        assertEquals(listOf(listOf("1", "3")), rows("SELECT profile_id, saved_entry_id FROM favorite"))
        assertEquals(listOf(listOf("100")), rows("SELECT watched_at FROM history"))
        // The movie without a time gets 0, the channel stays without one.
        assertEquals(listOf(listOf("1", "0", ""), listOf("2", null, "")), rows("SELECT id, added, language FROM listing ORDER BY id"))
        assertEquals(listOf(listOf("1"), listOf("0"), listOf("0")), rows("SELECT adult FROM category ORDER BY id"))
        database.close()
    }
}
