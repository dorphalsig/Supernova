package app.suprnova.core.hosts

import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.HostRefusedException.Reason
import app.suprnova.core.common.StartLimit
import app.suprnova.core.common.Tunables
import java.net.InetAddress
import java.net.ProtocolException
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.time.toJavaDuration
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("hosts")

private const val MAX_REDIRECTS = 5
private val REDIRECTS = setOf(300, 301, 302, 303, 307, 308)
/** The hosts that OkHttp connects to without asking its [Dns]: IP addresses. */
private val IP_ADDRESS = Regex("([0-9a-fA-F]*:[0-9a-fA-F:.]*)|([\\d.]+)")
private const val PLAYLIST_START = "#EXTM3U"
private const val PLAYLIST_LIMIT = 4L * 1024 * 1024
/** An address in an HLS playlist: a line that is no tag, or the URI attribute of a tag. */
private val PLAYLIST_ADDRESS = Regex("""^[^#\s]\S*|URI="([^"]*)"""", RegexOption.MULTILINE)

/**
 * One client for each [ClientPurpose]. Each checks the host of every request and follows redirects itself, so that every
 * step is checked too. A refused one ends the request with [HostRefusedException].
 *
 * @param base what all clients start from
 */
class RealClients(private val hosts: RealHostList, private val base: OkHttpClient = OkHttpClient()) : Clients {
    /**
     * The hosts that a stream led to, by a redirect or by the addresses in an HLS playlist. The player asks for the parts of a
     * stream with requests of their own, so the STREAM client must know these hosts. No other client uses them.
     */
    private val streamHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val clients = ClientPurpose.entries.associateWith { purpose -> lazy { create(purpose) } }

    override fun client(purpose: ClientPurpose): OkHttpClient = clients.getValue(purpose).value

    private fun create(purpose: ClientPurpose): OkHttpClient {
        val builder = base.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            // Behind a proxy the app would not see which address a name stands for, so the home network could not be refused.
            .proxy(Proxy.NO_PROXY)
            .dns(CheckedDns(purpose))
            .addInterceptor(CheckedRedirects(purpose))
        if (purpose == ClientPurpose.PROVIDER) {
            builder.protocols(listOf(Protocol.HTTP_1_1))
                .fastFallback(false)
                .retryOnConnectionFailure(false)
                .connectionPool(ConnectionPool(0, 1, TimeUnit.MINUTES))
                .connectTimeout(Tunables.CONNECT_LIMIT.toJavaDuration())
                .readTimeout(Tunables.READ_LIMIT.toJavaDuration())
        }
        return builder.build()
    }

    /** Leaves out the addresses in the home network that are not allowed. */
    private inner class CheckedDns(private val purpose: ClientPurpose) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val found = base.dns.lookup(hostname)
            val allowed = found.filter { hosts.allowedAddress(hostname, it, purpose) }
            if (allowed.isEmpty() && found.isNotEmpty()) throw refused(Reason.HOME_NETWORK)
            return allowed
        }
    }

    private inner class CheckedRedirects(private val purpose: ClientPurpose) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val limit = chain.request().tag(StartLimit::class.java) ?: return follow(chain)
            return follow(chain.withReadTimeout(limit.time.inWholeMilliseconds.toInt(), TimeUnit.MILLISECONDS))
        }

        private fun follow(chain: Interceptor.Chain): Response {
            var request = chain.request().newBuilder().header("User-Agent", "Suprnova").build()
            checkFirst(request.url)
            var redirects = 0
            while (true) {
                checkAddress(request.url.host)
                val response = chain.proceed(request)
                val next = response.header("Location")?.takeIf { response.code in REDIRECTS }?.let(request.url::resolve)
                    ?: return response.also { if (purpose == ClientPurpose.STREAM) keepPlaylistHosts(it) }
                response.close()
                if (++redirects > MAX_REDIRECTS) throw ProtocolException("Too many redirects")
                checkRedirect(request.url, next)
                log.debug("Redirect {} of a request for {}", redirects, purpose)
                request = request.newBuilder().url(next).build()
            }
        }

        private fun checkFirst(url: HttpUrl) {
            val named = purpose == ClientPurpose.STREAM && url.host in streamHosts
            if (!named && !hosts.allowed(url.host, purpose)) throw refused(Reason.NOT_ALLOWED)
            val plainRefused = !url.isHttps && when (purpose) {
                ClientPurpose.PROVIDER -> !hosts.plainAllowed(url.host)
                ClientPurpose.PUBLIC_FILE -> true
                ClientPurpose.STREAM, ClientPurpose.PICTURE -> false
            }
            if (plainRefused) throw refused(Reason.NOT_ALLOWED)
        }

        private fun checkRedirect(from: HttpUrl, to: HttpUrl) {
            val keepsHttps = purpose == ClientPurpose.PROVIDER || purpose == ClientPurpose.PUBLIC_FILE
            if (keepsHttps && from.isHttps && !to.isHttps) throw refused(Reason.HTTPS_TO_HTTP)
            when (purpose) {
                // The provider may send its requests and streams anywhere.
                ClientPurpose.PROVIDER -> hosts.met(to.host, HostPurpose.PROVIDER)
                ClientPurpose.STREAM -> {
                    streamHosts.add(to.host)
                    hosts.met(to.host, HostPurpose.STREAM)
                }
                ClientPurpose.PICTURE -> {
                    if (!hosts.allowed(to.host, purpose)) throw refused(Reason.NOT_ALLOWED)
                    hosts.met(to.host, HostPurpose.PICTURE)
                }
                // Its allowed hosts are fixed, so none is new.
                ClientPurpose.PUBLIC_FILE -> if (!hosts.allowed(to.host, purpose)) throw refused(Reason.NOT_ALLOWED)
            }
        }

        private fun keepPlaylistHosts(response: Response) {
            // Only the first bytes of a video stream are read here, because it has no end.
            if (!response.isSuccessful || response.peekBody(PLAYLIST_START.length.toLong()).string() != PLAYLIST_START) return
            for (match in PLAYLIST_ADDRESS.findAll(response.peekBody(PLAYLIST_LIMIT).string())) {
                val address = match.groups[1]?.value ?: match.value
                response.request.url.resolve(address)?.let { streamHosts.add(it.host) }
            }
        }

        private fun checkAddress(host: String) {
            if (!IP_ADDRESS.matches(host)) return
            if (!hosts.allowedAddress(host, InetAddress.getByName(host), purpose)) throw refused(Reason.HOME_NETWORK)
        }
    }

    private fun refused(reason: Reason): HostRefusedException {
        log.info("Request refused: {}", reason)
        return HostRefusedException(reason)
    }
}
