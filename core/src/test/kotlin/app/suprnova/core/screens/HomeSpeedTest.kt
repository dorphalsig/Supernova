package app.suprnova.core.screens

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.lifecycle.viewModelScope
import androidx.room3.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Tunables
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeTuner
import app.suprnova.core.profiles.Filter
import app.suprnova.core.screens.HomeState.Content
import app.suprnova.core.storage.AppDatabase
import app.suprnova.core.storage.LargeCatalog
import app.suprnova.core.storage.MovieCatalog
import app.suprnova.core.storage.RealCatalogStore
import app.suprnova.core.storage.RealHistoryStore
import app.suprnova.core.storage.RealLiveStore
import app.suprnova.core.storage.RealMovieStore
import app.suprnova.core.storage.RealUserStore
import app.suprnova.core.storage.RecordingDriver
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import java.util.concurrent.Executors

private val LANGUAGES = listOf("de", "en", "es", "fr", "it")

/**
 * Does Home stay fast with 57,500 channels and 190,000 movies? It prints the time until the rows are there and checks that
 * after some use no query of Home walks through a large table.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class HomeSpeedTest {
    @Test
    fun timesWithTheLargeCatalogAndNoWalkThroughALargeTable(): Unit = runBlocking {
        val driver = RecordingDriver()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = AppDatabase.open(context, driver)
        suspend fun execute(sql: String) = database.useWriterConnection { connection -> connection.usePrepared(sql) { it.step() } }
        (LargeCatalog.statements + MovieCatalog.additions()).forEach { execute(it) }
        val cases = LANGUAGES.indices.joinToString(" ") { "WHEN $it THEN '${LANGUAGES[it]}'" }
        execute("UPDATE listing SET language = CASE id % 5 $cases END WHERE type = 1")

        val calls = Calls()
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(main)
        val settings = SettingsInMemory(calls)
        settings.values[SettingName.ACCOUNT_IN_USE] = "1"
        settings.values[SettingName.PROFILE_IN_USE] = "1"
        calls.set("filter", Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null))
        calls.set("country", "DE")
        calls.set("languages", listOf("en"))
        calls.set(
            "status",
            MutableStateFlow(
                CatalogStatus(CatalogPart.entries.associateWith { PartState.Done }, running = false, null, null, guideMissed = false),
            ),
        )
        fun newModel() = RealHomeViewModel(
            FakeGate(calls), settings, RealLiveStore(database, Dispatchers.Default) { ZoneId.of("UTC") },
            RealMovieStore(database, RealMovieTitles(), Dispatchers.Default),
            RealHistoryStore(database, FakeCleanup(calls), RealMovieTitles(), Dispatchers.Default),
            RealCatalogStore(database, FakeCleanup(calls), RealMovieTitles(), RealMovieLanguages(), RealMovieGenres(), Dispatchers.Default) { 1 },
            FakeSyncQueue(calls), RealUserStore(database, FakeCleanup(calls), Dispatchers.Default), RealMovieLanguages(),
            FakeDeviceFacts(calls), FakeTuner(calls), { LargeCatalog.NOW },
        )

        /** Opens Home a few times and prints the time of the last one, when the code is warm. */
        suspend fun timed(what: String): HomeState {
            var state: HomeState? = null
            var millis = 0L
            repeat(3) {
                val model = newModel()
                val start = System.nanoTime()
                withContext(Dispatchers.Main) { model.open() }
                state = withTimeout(60_000) { model.state.first { it.content != Content.READING } }
                millis = (System.nanoTime() - start) / 1_000_000
                model.viewModelScope.coroutineContext.job.cancelAndJoin()
            }
            println("Home, $what: $millis ms")
            return checkNotNull(state)
        }

        val path = context.getDatabasePath(AppDatabase.NAME).path
        fun walks() = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { reader ->
            driver.statements.filter { it.trimStart().let { sql -> sql.startsWith("SELECT") || sql.startsWith("WITH") } && "room_table_modification" !in it }
                .flatMap { sql ->
                    reader.rawQuery("EXPLAIN QUERY PLAN $sql", null).use { rows ->
                        buildList {
                            while (rows.moveToNext()) {
                                val step = rows.getString(rows.columnCount - 1)
                                // `t` of the recursive query of the languages is its own short list of them.
                                val isShortList = "CONSTANT" in step || "SUBQUERY" in step.uppercase() || (step == "SCAN t" && "RECURSIVE" in sql)
                                if (step.startsWith("SCAN") && !isShortList) add("$step: $sql")
                            }
                        }
                    }
                }
        }

        // 100 favorites come with the catalog.
        execute("INSERT INTO history (profile_id, saved_entry_id, watched_at) SELECT 1, id, id FROM saved_entry")
        driver.statements.clear()
        val used = timed("with history and favorites")
        assertEquals(Tunables.HOME_ROW_MAX, used.recent.size)
        assertEquals(Tunables.HOME_ROW_MAX, used.favorites.size)
        assertEquals(Tunables.HOME_ROW_MAX, used.movies.size)
        assertEquals(emptyList<String>(), walks())

        execute("DELETE FROM history")
        execute("DELETE FROM favorite")
        val first = timed("at the first start, with the topics of a region")
        assertEquals(Tunables.HOME_ROW_MAX, first.movies.size)
        check(first.topics.isNotEmpty())

        Dispatchers.resetMain()
        main.close()
        database.close()
    }
}
