package app.suprnova

import androidx.room3.useWriterConnection
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.storage.MovieCatalog
import app.suprnova.core.storage.Place
import kotlinx.coroutines.runBlocking

/** Whether the movies of the provider are all stored, so that no read of them changes the list any more. */
internal fun CoreGraph.hasReadTheMovies(): Boolean =
    runBlocking { catalogStore.listState(AccountId(1), ListType.MOVIE).lastComplete != null }

/** The place that is stored for [movie], or null. */
internal fun CoreGraph.savedPlace(movie: MovieId): Place? = runBlocking { historyStore.place(ProfileId(1), movie) }

/** Stores [count] further movies, all newer than those of the provider. */
internal fun CoreGraph.addMovies(count: Int) = runBlocking {
    database.useWriterConnection { connection ->
        MovieCatalog.additions(count).forEach { sql -> connection.usePrepared(sql) { it.step() } }
    }
}

/** Whether channels, movies and series were each read to their end, so that Home has no progress place any more. */
internal fun CoreGraph.hasReadTheLists(): Boolean = runBlocking {
    listOf(ListType.LIVE, ListType.MOVIE, ListType.SERIES).all { catalogStore.listState(AccountId(1), it).lastComplete != null }
}
