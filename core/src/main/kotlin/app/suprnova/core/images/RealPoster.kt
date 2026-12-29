package app.suprnova.core.images

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.Tunables
import app.suprnova.core.connections.Connections
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.hosts.Clients
import app.suprnova.core.hosts.HostList
import app.suprnova.core.storage.PictureStore
import app.suprnova.core.xc.Addresses
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.okhttp.asNetworkClient
import coil3.request.ImageRequest
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("images")

/** An address with marks that stands for the provider's own server. */
private val OWN_SERVER = Regex("""://([^/]*@)?\{server\}""")

/**
 * Loads the picture of a movie with Coil, over the client for pictures and through the shared caches. A picture on the
 * provider's own server takes a connection of the account while it is downloaded, and gives it up to every other request.
 * The request belongs to the composable: when it leaves the screen, the download ends.
 *
 * @param now the time in UTC seconds
 * @param network the thread for the check of the host, which may wait
 * @param background outlives a poster, so that a failure is saved after the screen is left
 */
class RealPoster(
    private val loader: ImageLoader,
    private val addresses: Addresses,
    private val hosts: HostList,
    private val clients: Clients,
    private val connections: Connections,
    private val pictures: PictureStore,
    private val device: DeviceFacts,
    private val now: () -> Long,
    private val network: CoroutineDispatcher,
    private val background: CoroutineScope,
) : Poster {
    @Composable
    override fun Show(source: PosterSource, modifier: Modifier) = Picture(source, modifier) { PlainTitle(source.title) }

    /** The picture by the rules of the class. [without] shows while it loads and after every failure. */
    @Composable
    internal fun Picture(source: PosterSource, modifier: Modifier, without: @Composable () -> Unit) {
        // Another movie in the same place starts from nothing.
        key(source) {
            val context = LocalContext.current
            val request by produceState<ImageRequest?>(null) { value = request(context, source) }
            var pictured by remember { mutableStateOf(false) }
            Box(modifier) {
                if (!pictured) without()
                request?.let {
                    AsyncImage(
                        model = it, contentDescription = null, imageLoader = loader, modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop, onState = { state -> pictured = state is AsyncImagePainter.State.Success },
                    )
                }
            }
        }
    }

    /** Null: there is no picture to show. */
    private suspend fun request(context: Context, source: PosterSource): ImageRequest? {
        val stored = source.address ?: return null
        val failedAt = pictures.facts(stored)?.failedAt
        if (failedAt != null && now() - failedAt < Tunables.PICTURE_RETRY.inWholeSeconds) return null
        val url = addresses.toRequest(source.account, stored) ?: return null
        // Not saved as a failure: the address may be fine once pictures are switched on again.
        if (!withContext(network) { hosts.allowed(url.host, ClientPurpose.PICTURE) }) return null
        // The key has the marks, so that no cache holds the login.
        val cacheKey = "${source.account.value} $stored"
        val load = Load(source.account, OWN_SERVER.containsMatchIn(stored))
        return ImageRequest.Builder(context)
            .data(url.toString())
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .fetcherFactory(NetworkFetcher.Factory(networkClient = { PictureClient(load) }))
            .listener(onError = { _, _ -> failed(stored, cacheKey, load) })
            .build()
    }

    /** A lost connection or network says nothing about the picture. Every other failure lets the address rest. */
    private fun failed(stored: String, cacheKey: String, load: Load) {
        // What is no picture must not stay, or the next try would read it again.
        loader.diskCache?.remove(cacheKey)
        if (load.withoutConnection || !device.hasNetwork) return
        log.debug("A picture could not be loaded")
        background.launch { pictures.failed(stored, now()) }
    }

    /** One picture on its way. [withoutConnection]: it got no connection of the account, or lost it. */
    private class Load(val account: AccountId, val ownServer: Boolean) {
        @Volatile var withoutConnection = false
    }

    private inner class PictureClient(private val load: Load) : NetworkClient {
        override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (NetworkResponse) -> T): T {
            val permit = if (!load.ownServer) {
                null
            } else {
                connections.openForPicture(load.account) ?: run {
                    load.withoutConnection = true
                    throw IOException("No connection is free for a picture")
                }
            }
            try {
                val client = clients.client(ClientPurpose.PICTURE)
                val sender = permit?.requests(client) ?: client
                return coroutineScope {
                    var sent: Call? = null
                    // Cancelling must close the call at once, also while the body is being read.
                    val watcher = launch(Dispatchers.Unconfined) {
                        try {
                            awaitCancellation()
                        } finally {
                            sent?.cancel()
                        }
                    }
                    try {
                        val calls = Call.Factory { sender.newCall(it).also { call -> sent = call } }
                        calls.asNetworkClient().executeRequest(request, block)
                    } finally {
                        watcher.cancel()
                    }
                }
            } finally {
                if (permit != null && !permit.isOpen) load.withoutConnection = true
                permit?.close()
            }
        }
    }
}

/** The backdrop by the rules and with the caches of [RealPoster]. Without a picture it stays empty. */
class RealBackdrop(private val pictures: RealPoster) : Backdrop {
    @Composable
    override fun Show(source: PosterSource, modifier: Modifier) = pictures.Picture(source, modifier) {}
}
