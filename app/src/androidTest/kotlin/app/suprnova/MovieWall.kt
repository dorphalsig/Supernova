package app.suprnova

import androidx.room3.useWriterConnection
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.storage.MovieCatalog
import kotlinx.coroutines.runBlocking

/** Whether the movies of the provider are all stored, so that no read of them changes the list any more. */
internal fun CoreGraph.hasReadTheMovies(): Boolean =
    runBlocking { catalogStore.listState(AccountId(1), ListType.MOVIE).lastComplete != null }

/** Stores [count] further movies, all newer than those of the provider. */
internal fun CoreGraph.addMovies(count: Int) = runBlocking {
    database.useWriterConnection { connection ->
        MovieCatalog.additions(count).forEach { sql -> connection.usePrepared(sql) { it.step() } }
    }
}
