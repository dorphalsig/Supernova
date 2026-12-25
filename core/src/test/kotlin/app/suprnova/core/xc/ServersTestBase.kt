package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.VaultResult
import app.suprnova.core.parts.FakePermit
import app.suprnova.core.parts.FakeSecretReader
import app.suprnova.core.parts.FakeServerMemory
import app.suprnova.fakeprovider.FakeProvider
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.After

/** [RealServers] against the fake provider, with fakes for everything else. */
abstract class ServersTestBase {
    protected val account = AccountId(1)
    protected val login = Login(FakeProvider.USER, FakeProvider.PASSWORD)
    protected val provider = FakeProvider()
    protected val secondProvider by lazy { FakeProvider().also { second = it } }
    private var second: FakeProvider? = null

    protected val secrets = FakeSecretReader()
    protected val memory = FakeServerMemory()
    protected val typed = mutableListOf<String>()
    protected val permit = FakePermit()

    /** A redirect to this host is refused, as `HostList` would do. */
    protected var refusedHost: String? = null

    protected var client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(TIME_LIMIT, TimeUnit.MILLISECONDS)
        .readTimeout(TIME_LIMIT, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .addNetworkInterceptor { chain ->
            if (chain.request().url.host == refusedHost) throw HostRefusedException(HostRefusedException.Reason.NOT_ALLOWED)
            chain.proceed(chain.request())
        }
        .build()

    init {
        secrets.calls.set("login", VaultResult.Ok(login))
        permit.calls.set("isOpen", true)
        permit.calls.set("requests", client)
        saved(provider.address)
    }

    protected val servers = RealServers(
        savedLogin = secrets::login,
        client = { client },
        memory = memory,
        allowTyped = { address ->
            typed += "open $address"
            AutoCloseable { typed += "close $address" }
        },
        now = { System.currentTimeMillis() / 1000 },
        network = Dispatchers.IO,
    )

    protected fun address(number: Int, url: String) = ServerAddress(ServerNumber(number), url)

    /** The saved addresses in their order and the one that worked last. */
    protected fun saved(vararg urls: String, worked: Int? = null) {
        memory.calls.set("servers", urls.mapIndexed { i, url -> address(i + 1, url) })
        memory.calls.set("lastWorked", worked?.let(::ServerNumber))
    }

    /** The numbers of the servers that were remembered as working. */
    protected fun remembered(): List<Int> =
        memory.calls.made.filter { it.first == "worked" }.map { (it.second[1] as ServerNumber).value }

    @After
    fun closeProviders() {
        provider.close()
        second?.close()
    }

    protected companion object {
        const val TIME_LIMIT = 500L
    }
}
