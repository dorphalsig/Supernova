package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.Genre
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Do the databases of the installed apps, versions 2 and 3, keep the user's data under the new version? */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // An old version as Room created it: the statements of its exported schema.
    private fun create(version: Int, vararg rows: String) {
        val exported = Json.parseToJsonElement(File("schemas/app.suprnova.core.storage.AppDatabase/$version.json").readText())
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
            connection.execSQL("PRAGMA user_version = $version")
            rows.forEach { connection.execSQL(it) }
        }
    }

    @Test
    fun loginFavoritesAndHistoryStayAndTheStoredMoviesAreCompleted() = runBlocking {
        // Login and PIN are in the vault file. What leads to them is the account and the settings here.
        create(
            2,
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
        suspend fun rows(sql: String) = database.rows(sql)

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

    @Test
    fun aDatabaseOfVersion3KeepsEverythingAndHasTheGenresOfItsMovies() = runBlocking {
        val movie = "INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key, added, language) VALUES"
        create(
            3,
            "INSERT INTO account (id, name, created_at) VALUES (7, 'mine', 1)",
            "INSERT INTO profile (id, type, name, avatar_seed, movie_language) VALUES (1, 0, 'Owner', 5, 'de')",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (1, 7, 1, '1', 'HORROR/THRILLER', 0)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (2, 7, 1, '2', 'DE - SPORT', 1)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (3, 7, 1, '3', 'Films', 2)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (4, 7, 0, '4', 'DRAMA', 0)",
            "$movie (1, 7, 1, 11, 9, 'a', 'a', 'a', 100, '')",
            "$movie (2, 7, 1, 12, 9, 'b', 'b', 'b', 200, 'de')",
            "$movie (3, 7, 1, 13, 9, 'c', 'c', 'c', 0, '')",
            "$movie (4, 7, 0, 14, 9, 'd', 'd', 'd', NULL, '')",
            "INSERT INTO listing_category (listing_id, category_id) VALUES (1, 1)",
            "INSERT INTO listing_category (listing_id, category_id) VALUES (2, 2)",
            // The third movie names "Films" first, which gives it no genre.
            "INSERT INTO listing_category (listing_id, category_id) VALUES (3, 3)",
            "INSERT INTO listing_category (listing_id, category_id) VALUES (3, 1)",
            "INSERT INTO listing_category (listing_id, category_id) VALUES (4, 4)",
            "INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name) VALUES (3, 7, 1, 11, 'a', 'a')",
            "INSERT INTO favorite (profile_id, saved_entry_id, position) VALUES (1, 3, 0)",
            "INSERT INTO history (profile_id, saved_entry_id, position_ms, duration_ms, watched_at) VALUES (1, 3, 5, 9, 100)",
        )
        val database = AppDatabase.open(context, AndroidSQLiteDriver())

        assertEquals(listOf(listOf("Owner", "de")), database.rows("SELECT name, movie_language FROM profile"))
        assertEquals(listOf(listOf("1", "3")), database.rows("SELECT profile_id, saved_entry_id FROM favorite"))
        assertEquals(listOf(listOf("5", "9", "100")), database.rows("SELECT position_ms, duration_ms, watched_at FROM history"))
        assertEquals(listOf(listOf("1"), listOf("2"), listOf("3"), listOf("4")), database.rows("SELECT id FROM listing ORDER BY id"))
        assertEquals(listOf(listOf("5")), database.rows("SELECT count(*) FROM listing_category"))
        val horrorAndThriller = (1 shl Genre.HORROR.number) or (1 shl Genre.THRILLER.number)
        assertEquals(
            listOf("$horrorAndThriller", "${1 shl Genre.SPORTS.number}", "0", "0"),
            database.rows("SELECT genres FROM listing ORDER BY id").map { it[0] },
        )
        assertEquals(
            listOf(
                listOf("1", "${Genre.THRILLER.number}", "7", "", "100"),
                listOf("1", "${Genre.HORROR.number}", "7", "", "100"),
                listOf("2", "${Genre.SPORTS.number}", "7", "de", "200"),
            ),
            database.rows("SELECT listing_id, genre, account_id, language, added FROM movie_genre ORDER BY listing_id, genre"),
        )

        // The next read of the unchanged list finds nothing to write.
        val catalog = RealCatalogStore(
            database, FakeCleanup(Calls()), RealMovieTitles(), RealMovieLanguages(), RealMovieGenres(), Dispatchers.Default,
        ) { 1 }
        val entry = ProviderEntry(
            id = 11, name = "a", number = null, picture = null, added = 100, categories = listOf("1"), adult = AdultField.NO,
            guideId = null, isRadio = false, catchUpDays = 0, year = null, tmdbId = null, rating = null, genre = null,
            extension = null, fingerprint = 9,
        )
        assertEquals(Written.Ok(SaveCount(0, 0, 1)), catalog.saveEntries(AccountId(7), ListType.MOVIE, listOf(entry)))
        database.close()
    }

    private suspend fun AppDatabase.rows(sql: String): List<List<String?>> = useReaderConnection { connection ->
        connection.usePrepared(sql) { statement ->
            buildList {
                while (statement.step()) add(List(statement.getColumnCount()) { if (statement.isNull(it)) null else statement.getText(it) })
            }
        }
    }
}
