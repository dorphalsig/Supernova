package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.images.RealBackdrop
import app.suprnova.core.images.RealPoster
import app.suprnova.core.screens.RealMoviePageViewModel
import app.suprnova.core.screens.RealMoviePlayerViewModel
import app.suprnova.core.screens.RealMovieListViewModel
import app.suprnova.core.screens.RealMoviesViewModel
import app.suprnova.core.storage.RealDetailsStore
import app.suprnova.core.storage.RealHistoryStore
import app.suprnova.core.storage.RealMovieStore
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app build its movies from the real objects? */
@RunWith(AndroidJUnit4::class)
class MoviePartsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Before
    fun database() = graph.useComputerDatabase()

    @After
    fun stop() = graph.stopWork()

    @Test
    fun theGraphGivesTheRealParts() {
        assertTrue(graph.movieTitles is RealMovieTitles)
        assertTrue(graph.movieLanguages is RealMovieLanguages)
        assertTrue(graph.movieGenres is RealMovieGenres)
        assertTrue(graph.movieStore is RealMovieStore)
        assertTrue(graph.moviesViewModel() is RealMoviesViewModel)
        assertTrue(graph.movieListViewModel() is RealMovieListViewModel)
        assertTrue(graph.moviePageViewModel() is RealMoviePageViewModel)
        assertTrue(graph.moviePlayerViewModel() is RealMoviePlayerViewModel)
        assertTrue(graph.poster is RealPoster)
        assertTrue(graph.backdrop is RealBackdrop)
        assertTrue(graph.detailsStore is RealDetailsStore)
        assertTrue(graph.historyStore is RealHistoryStore)
        assertSame(graph.pictureLoader, graph.pictureLoader)
        emptyPictureCache(graph)
    }
}
