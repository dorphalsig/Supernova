package app.suprnova.core.playback

import app.suprnova.core.common.AccountId
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.connections.PermitGoneException
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeConnections
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * [Connections] by the rules of the build spec, as far as playback needs them: one open socket for each permit, and
 * playbackEnded only after close(). [calls] holds the calls, `playbackEnded` among them.
 */
internal class TestConnections(val calls: Calls = Calls()) : Connections by FakeConnections(calls) {
    /** Sync permits that are open. pauseCatalog closes them. */
    var syncPermits = 0
    val openSockets = AtomicInteger()
    val mostOpenSockets = AtomicInteger()
    var permit: TestPermit? = null
        private set

    /** Runs when the catalog requests are paused. */
    var whenPaused: () -> Unit = {}

    override fun openForPlayback(account: AccountId): Permit {
        calls.done("openForPlayback", account)
        permit?.end()
        return TestPermit(account).also { permit = it }
    }

    override fun pauseCatalog(account: AccountId): Boolean {
        calls.done("pauseCatalog", account)
        whenPaused()
        return (syncPermits > 0).also { syncPermits = 0 }
    }

    internal inner class TestPermit(private val account: AccountId) : Permit {
        private var sender: Any? = null
        private var socket: Socket? = null

        @Volatile override var isOpen = true
            private set

        @Synchronized
        override fun requests(client: OkHttpClient): Call.Factory {
            val mine = Any()
            sender = mine
            socket?.close()
            return client.newBuilder().socketFactory(OneSocket(mine))
                .addInterceptor { if (isMine(mine)) it.proceed(it.request()) else throw PermitGoneException() }.build()
        }

        @Synchronized
        private fun isMine(asking: Any) = isOpen && sender === asking

        @Synchronized
        private fun next(asking: Any): Socket {
            if (!isMine(asking)) throw PermitGoneException()
            socket?.close()
            return CountedSocket().also { socket = it }
        }

        @Synchronized
        fun end() {
            isOpen = false
            socket?.close()
        }

        override fun close() {
            if (!isOpen) return
            end()
            calls.done("playbackEnded", account)
        }

        private inner class OneSocket(private val mine: Any) : SocketFactory() {
            override fun createSocket() = next(mine)
            override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
        }
    }

    private inner class CountedSocket : Socket() {
        private var counted = true

        init {
            val open = openSockets.incrementAndGet()
            mostOpenSockets.accumulateAndGet(open, ::maxOf)
        }

        @Synchronized
        override fun close() {
            super.close()
            if (counted) openSockets.decrementAndGet()
            counted = false
        }
    }
}
