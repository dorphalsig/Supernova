package app.suprnova.core.hosts

import app.suprnova.core.profiles.Pass
import java.net.InetAddress
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient

enum class ClientPurpose { PROVIDER, STREAM, PUBLIC_FILE, PICTURE }

interface Clients { fun client(purpose: ClientPurpose): OkHttpClient }

interface HostList {
    fun allowed(host: String, purpose: ClientPurpose): Boolean
    fun allowedAddress(host: String, address: InetAddress, purpose: ClientPurpose): Boolean
    fun allowTyped(address: String): AutoCloseable                        // PROVIDER may reach this address until close()
    val pictureHosts: StateFlow<List<String>>                             // hosts of pictures that are not on the provider's servers
    val pictureNoticeNeeded: StateFlow<Boolean?>                          // there are such hosts, and the notice was not seen. null: the stored data is not read yet
    val publicHosts: List<String>                                         // hosts of all lines of guide-sources.json
    val providerHosts: StateFlow<List<ProviderHost>>                      // "servers your provider uses"
    suspend fun pictureNoticeSeen()
    suspend fun setProviderPictures(pass: Pass, on: Boolean): Boolean
    suspend fun setPublicGuides(pass: Pass, on: Boolean): Boolean
    suspend fun setChannelReference(pass: Pass, on: Boolean): Boolean
}

data class ProviderHost(val host: String, val source: Source) { enum class Source { FIRST_ADDRESS, OTHER_ADDRESS, REDIRECT } }
