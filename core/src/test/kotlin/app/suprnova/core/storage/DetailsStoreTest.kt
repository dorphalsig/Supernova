package app.suprnova.core.storage

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.parts.FakePermit
import app.suprnova.core.parts.FakeSecretReader
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.common.Login
import app.suprnova.core.xc.ListFiles
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.RealAddresses
import app.suprnova.core.xc.RealXcApi
import app.suprnova.fakeprovider.FakeProvider
import androidx.sqlite.driver.AndroidSQLiteDriver
import java.io.File
import java.net.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Are the details of a movie kept, and dropped when the movie's entry changed? */
@RunWith(AndroidJUnit4::class)
class DetailsStoreTest {
    private val data = ChannelData()
    private val cleanup = FakeCleanup(Calls().apply { set("freeSpace", false) })
    private val catalog = RealCatalogStore(data.database, cleanup, RealMovieTitles(), RealMovieLanguages(), RealMovieGenres(), Dispatchers.Default) { 0 }
    private var store = storeOn(data.database)
    private val account = AccountId(1)
    private val details = MovieDetails("plot", "cast", "genre", 1999, 7.5, 5400, "https://a.example/p", "https://a.example/b", "mkv")

    private fun storeOn(database: AppDatabase) = RealDetailsStore(database, cleanup, Dispatchers.Default, Dispatchers.Default)

    @Before
    fun create(): Unit = runBlocking {
        data.createAccount()
        catalog.saveCategories(account, ListType.MOVIE, listOf(CategoryEntry("a", "Films EN")))
        save(entry(7), entry(8))
    }

    @After
    fun close() = data.database.close()

    private fun entry(id: Long, fingerprint: Long = 1) = ProviderEntry(
        id = id, name = "Movie $id", number = null, picture = null, added = 1, categories = listOf("a"), adult = AdultField.NO,
        guideId = null, isRadio = false, catchUpDays = 0, year = null, tmdbId = null, rating = null, genre = null, extension = null,
        fingerprint = fingerprint,
    )

    private suspend fun save(vararg entries: ProviderEntry) = catalog.saveEntries(account, ListType.MOVIE, entries.toList())

    private suspend fun movie(providerId: Long) =
        MovieId(data.rows("SELECT id FROM listing WHERE provider_id = $providerId").single()[0]!!.toLong())

    @Test
    fun whatIsSavedCanBeReadAndReplaced() = runBlocking {
        val movie = movie(7)
        assertNull(store.details(movie))
        assertEquals(Written.Ok(Unit), store.saveDetails(movie, details, 100))
        assertEquals(StoredDetails(details, 100), store.details(movie))
        val none = MovieDetails(null, null, null, null, null, null, null, null, null)
        store.saveDetails(movie, none, 200)
        assertEquals(StoredDetails(none, 200), store.details(movie))
    }

    @Test
    fun detailsSurviveANewStartOfTheDatabase() = runBlocking {
        val movie = movie(7)
        store.saveDetails(movie, details, 100)
        data.database.close()
        val again = AppDatabase.open(ApplicationProvider.getApplicationContext(), AndroidSQLiteDriver())
        try {
            assertEquals(StoredDetails(details, 100), storeOn(again).details(movie))
        } finally {
            again.close()
        }
    }

    @Test
    fun aChangedEntryTakesItsDetailsAway() = runBlocking {
        store.saveDetails(movie(7), details, 100)
        store.saveDetails(movie(8), details, 100)
        save(entry(7), entry(8))
        assertEquals(StoredDetails(details, 100), store.details(movie(7)))
        save(entry(7, fingerprint = 2), entry(8))
        assertNull(store.details(movie(7)))
        assertEquals(StoredDetails(details, 100), store.details(movie(8)))
    }

    @Test
    fun aMovieThatIsGoneStoresNothing() = runBlocking {
        assertEquals(Written.Ok(Unit), store.saveDetails(MovieId(999), details, 100))
        assertNull(store.details(MovieId(999)))
    }

    /** From the answer of the provider into the database: the login and the address of the server stay out. */
    @Test
    fun noStoredAddressHoldsTheLogin() = runBlocking {
        FakeProvider().use { provider ->
            val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()
            val server = ServerAddress(ServerNumber(1), provider.address)
            val secrets = FakeSecretReader().apply { calls.set("login", VaultResult.Ok(Login(FakeProvider.USER, FakeProvider.PASSWORD))) }
            val servers = FakeServers().apply { calls.set("inUse", server) }
            val addresses = RealAddresses(secrets::login, servers) { listOf(server) }
            val api = RealXcApi(
                secrets::login, { client }, servers, { id, _ -> addresses.marks(id) }, { AutoCloseable {} }, Dispatchers.IO,
                ListFiles(File("unused")), { false },
            )
            val permit = FakePermit().apply {
                calls.set("isOpen", true)
                calls.set("requests", client)
            }
            val answer = (api.movieDetails(permit, account, 1015) as ListResult.Complete).value
            store.saveDetails(movie(7), answer, 100)
            val row = data.rows("SELECT * FROM movie_details").single().joinToString()
            assertTrue(row, "{server}/logo/b15.png" in row)
            assertTrue(row, listOf(FakeProvider.USER, FakeProvider.PASSWORD, "127.0.0.1").none { it in row })
        }
    }
}
