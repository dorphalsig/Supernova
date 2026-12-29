package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.VaultResult
import app.suprnova.core.parts.FakeServers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The login is made of rare words, so that any of them in a result is a leak. */
class RealAddressesTest {
    private val account = AccountId(1)
    private var login: VaultResult<Login?> = VaultResult.Ok(Login("zebra@mole", "quartz pl/um"))
    private val servers = listOf(
        ServerAddress(ServerNumber(1), "http://one.example:8080"),
        ServerAddress(ServerNumber(2), "https://two.example"),
    )
    private var inUse = servers[0]
    private var known = servers
    private var reads = 0
    private val addresses = RealAddresses(
        savedLogin = {
            reads++
            login
        },
        servers = object : Servers by FakeServers() {
            override suspend fun inUse(account: AccountId) = inUse
        },
        accountServers = {
            reads++
            known
        },
    )

    private fun stored(address: String) = runBlocking { addresses.marks(account).of(address) }
    private fun request(stored: String) = runBlocking { addresses.toRequest(account, stored)?.toString() }

    /** The address is stored as [marked] and comes back as [back] for the first server. */
    private fun check(address: String, marked: String, back: String = address) {
        assertEquals(marked, stored(address))
        assertEquals(back, request(marked))
    }

    /** Reading them for each picture made a first load several times as long. */
    @Test
    fun theLoginAndTheServersAreReadOnceForAllPicturesOfAList() = runBlocking {
        val marks = addresses.marks(account)
        repeat(100) { assertEquals("http://{server}/$it.png", marks.of("http://one.example:8080/$it.png")) }
        assertEquals("the login and the servers", 2, reads)
    }

    @Test
    fun theOwnServerBecomesAMark() = check("http://one.example:8080/logo/1.png", "http://{server}/logo/1.png")

    @Test
    fun aPlainLoginInThePath() {
        login = VaultResult.Ok(Login("zebra", "quartz"))
        check("http://one.example:8080/zebra/quartz/1.png", "http://{server}/{u}/{p}/1.png")
    }

    @Test
    fun aPlainLoginInTheQuery() = check(
        "http://one.example:8080/i.php?n=zebra@mole&w=quartz%20pl/um",
        "http://{server}/i.php?n={u}&w={pe}",
        // The mark is filled with every reserved character encoded, which a server reads the same way.
        "http://one.example:8080/i.php?n=zebra@mole&w=quartz%20pl%2Fum",
    )

    @Test
    fun anEncodedLoginInThePathAndTheQuery() = check(
        "http://one.example:8080/zebra%40mole/x?w=quartz%20pl%2Fum",
        "http://{server}/{ue}/x?w={pe}",
    )

    @Test
    fun anyWayOfEncodingIsFound() {
        assertEquals("http://{server}/{ue}?w={pe}", stored("http://one.example:8080/zebr%61%40mole?w=quartz+pl%2fum"))
        assertEquals("http://one.example:8080/zebra%40mole?w=quartz%20pl%2Fum", request("http://{server}/{ue}?w={pe}"))
    }

    @Test
    fun aLoginBeforeTheHost() {
        login = VaultResult.Ok(Login("zebra", "quartz"))
        check("http://zebra:quartz@one.example:8080/1.png", "http://{u}:{p}@{server}/1.png")
    }

    @Test
    fun aLoginInTheNameOfTheOwnHostGoesWithTheHost() {
        login = VaultResult.Ok(Login("one", "quartz"))
        check("http://one.example:8080/a.png", "http://{server}/a.png")
    }

    @Test
    fun theMarksAreFilledForTheServerInUse() {
        val marked = stored("http://one.example:8080/zebra%40mole/1.png")!!
        inUse = servers[1]
        assertEquals("https://two.example/zebra%40mole/1.png", request(marked))
    }

    @Test
    fun anHttpServerInUseIsAskedWithoutHttps() {
        val marked = stored("https://two.example/1.png")!!
        assertEquals("http://one.example:8080/1.png", request(marked))
    }

    @Test
    fun anHttpsServerInUseKeepsItsPort() {
        val marked = stored("http://one.example:8080/1.png")!!
        inUse = ServerAddress(ServerNumber(3), "https://three.example:8443")
        assertEquals("https://three.example:8443/1.png", request(marked))
    }

    @Test
    fun everyServerOfTheAccountIsTheOwnOne() = assertEquals("https://{server}/1.png", stored("https://TWO.example/1.png"))

    @Test
    fun anotherHostWithoutTheLoginStays() {
        check("http://cdn.example/1.png", "http://cdn.example/1.png")
        // Another port is another server.
        check("http://one.example/1.png", "http://one.example/1.png")
    }

    @Test
    fun anotherHostWithTheLoginGivesNull() {
        listOf(
            "http://cdn.example/zebra@mole/1.png",
            "http://cdn.example/1.png?w=quartz%20pl%2Fum",
            "http://cdn.example/1.png#zebra%40mole",
            "http://zebra%40mole@cdn.example/1.png",
            "http://one.example/zebra@mole.png",
        ).forEach { assertNull(it, stored(it)) }
    }

    @Test
    fun theLoginInTheNameOfAnotherHostGivesNull() {
        login = VaultResult.Ok(Login("Zebra", "quartz"))
        assertNull(stored("http://zebra.cdn.example/1.png"))
        assertNull(stored("http://QUARTZ.example/1.png"))
    }

    @Test
    fun marksOfAnotherHostAreNotFilled() =
        assertEquals("http://cdn.example/1.png?w={p}", request("http://cdn.example/1.png?w={p}"))

    @Test
    fun anEmptyPasswordIsNotSearchedFor() {
        login = VaultResult.Ok(Login("zebra", ""))
        check("http://cdn.example/1.png", "http://cdn.example/1.png")
        check("http://one.example:8080/zebra", "http://{server}/{u}")
    }

    @Test
    fun whatIsNoWebAddressGivesNull() {
        listOf("", "logo.png", "data:image/png;base64,AAAA").forEach { assertNull(it, stored(it)) }
    }

    @Test
    fun withoutAReadableLoginNothingIsStoredOrFilled() {
        listOf(VaultResult.Unreadable, VaultResult.Ok(null)).forEach {
            login = it
            assertNull(stored("http://cdn.example/1.png"))
            assertNull(request("http://{server}/{u}"))
            // Without a mark for the login it is not needed.
            assertEquals("http://one.example:8080/1.png", request("http://{server}/1.png"))
        }
    }

    @Test
    fun anAccountWithoutServersGivesNoRequest() {
        known = emptyList()
        assertNull(request("http://{server}/1.png"))
    }
}
