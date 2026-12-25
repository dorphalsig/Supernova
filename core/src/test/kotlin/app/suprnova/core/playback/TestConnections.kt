package app.suprnova.core.playback

import app.suprnova.core.common.AccountId
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.connections.RealConnections
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeConnections
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * The real permits and sockets for playback, with a count of the sockets. Sync is only the number [syncPermits].
 * [calls] holds the calls, `playbackEnded` among them.
 */
internal class TestConnections(val calls: Calls = Calls()) : Connections by FakeConnections(calls) {
    private val real = RealConnections()
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val most = AtomicInteger()

    /** Sync permits that are open. pauseCatalog closes them. */
    var syncPermits = 0
    val openSockets: Int get() = sockets.count { !it.isClosed }
    val mostOpenSockets: Int get() = most.get()
    var permit: Permit? = null
        private set

    /** Runs when the catalog requests are paused. */
    var whenPaused: () -> Unit = {}

    override fun openForPlayback(account: AccountId): Permit {
        calls.done("openForPlayback", account)
        return CountingPermit(account, real.openForPlayback(account)).also { permit = it }
    }

    override fun pauseCatalog(account: AccountId): Boolean {
        calls.done("pauseCatalog", account)
        whenPaused()
        return (syncPermits > 0).also { syncPermits = 0 }
    }

    private inner class CountingPermit(private val account: AccountId, private val permit: Permit) : Permit by permit {
        override fun requests(client: OkHttpClient): Call.Factory = permit.requests(
            client.newBuilder().addNetworkInterceptor { chain ->
                sockets += chain.connection()!!.socket()
                most.accumulateAndGet(openSockets, ::maxOf)
                chain.proceed(chain.request())
            }.build(),
        )

        override fun close() {
            val wasOpen = isOpen
            permit.close()
            if (wasOpen) calls.done("playbackEnded", account)
        }
    }
}
