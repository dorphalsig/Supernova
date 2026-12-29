package app.suprnova.core.connections

import app.suprnova.core.common.AccountId
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.net.SocketFactory
import kotlin.concurrent.withLock
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("connections")

/**
 * The right to one open connection. The sockets of its newest [Sender] are the only ones it has.
 *
 * @param release tells [RealConnections] that the holder closed the permit. It calls [end]
 */
internal class RealPermit(val account: AccountId, val use: Use, private val release: (RealPermit) -> Unit) : Permit {
    private var sender: Sender? = null

    @Volatile
    override var isOpen = true
        private set

    @Volatile
    override var wasBesideOthers = false
        private set

    /** Whether another permit of the account is open now. [RealConnections] sets it. */
    @Volatile
    var isBesideOthers = false
        set(value) {
            field = value
            if (value) wasBesideOthers = true
        }

    @Synchronized
    override fun requests(client: OkHttpClient): Call.Factory {
        wasBesideOthers = isBesideOthers
        sender?.end()
        val next = Sender()
        sender = next
        if (!isOpen) next.end()
        return next.clientFrom(client)
    }

    override fun close() = release(this)

    /** Ends all requests and closes the socket, on the calling thread. */
    @Synchronized
    fun end() {
        isOpen = false
        sender?.end()
    }
}

/**
 * Gives sockets to the requests of one `requests` call. At most one of them is open. A second request waits until the first
 * socket is closed, so the playlist and the segments of an HLS stream take turns (DEC-11).
 */
private class Sender : SocketFactory(), Interceptor {
    private val lock = ReentrantLock()
    private val placeIsFree = lock.newCondition()

    /** The socket that has the only place, from just before it connects until it is closed. */
    private var current: OneOfSender? = null

    @Volatile
    private var ended = false

    fun clientFrom(client: OkHttpClient): OkHttpClient = client.newBuilder()
        .socketFactory(this)
        // An idle connection would keep the only place, and the next request would wait for it in vain.
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MINUTES))
        // The first one, so that no other interceptor sees a request after the end.
        .apply { interceptors().add(0, this@Sender) }
        .build()

    fun end() = lock.withLock {
        ended = true
        current?.close()
        placeIsFree.signalAll()
    }

    /** Waits until [socket] may connect. */
    fun enter(socket: OneOfSender) = lock.withLock {
        if (current != null) log.debug("A request waits until the one before it is done")
        try {
            while (current != null && !ended && !socket.isClosed) placeIsFree.await()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted while waiting for the connection")
        }
        if (ended) throw PermitGoneException()
        // OkHttp closes the socket of a cancelled call.
        if (socket.isClosed) throw SocketException("Socket closed")
        current = socket
    }

    fun leave(socket: OneOfSender) = lock.withLock {
        if (current === socket) current = null
        placeIsFree.signalAll()
    }

    /** After [end], OkHttp reports a closed socket in many ways. All of them become a [PermitGoneException]. */
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = orGone { chain.proceed(chain.request()) }
        val body = response.body
        val source = object : ForwardingSource(body.source()) {
            // The second check: an end that comes with the close of the permit must not look like a complete answer.
            override fun read(sink: Buffer, byteCount: Long) = orGone { super.read(sink, byteCount) }
                .also { if (ended) throw PermitGoneException() }
        }
        return response.newBuilder().body(source.buffer().asResponseBody(body.contentType(), body.contentLength())).build()
    }

    private inline fun <T> orGone(work: () -> T): T {
        if (ended) throw PermitGoneException()
        return try {
            work()
        } catch (e: IOException) {
            throw if (ended) PermitGoneException() else e
        }
    }

    override fun createSocket(): Socket = OneOfSender(this)

    // OkHttp calls only the function above.
    override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
    override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
}

/** A socket that waits for the only place of its [sender] before it connects, and frees the place when it closes. */
private class OneOfSender(private val sender: Sender) : Socket() {
    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        sender.enter(this)
        super.connect(endpoint, timeout)
    }

    override fun close() {
        super.close()
        sender.leave(this)
    }
}
