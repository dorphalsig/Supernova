package app.suprnova.core.parts

import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.hosts.Clients
import app.suprnova.core.hosts.HostList
import app.suprnova.core.hosts.ProviderHost
import app.suprnova.core.profiles.Pass
import java.net.InetAddress
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient

class FakeClients(val calls: Calls = Calls()) : Clients {
    override fun client(purpose: ClientPurpose): OkHttpClient = calls.answer("client", purpose)
}

class FakeHostList(val calls: Calls = Calls()) : HostList {
    override fun allowed(host: String, purpose: ClientPurpose): Boolean = calls.answer("allowed", host, purpose)
    override fun allowedAddress(host: String, address: InetAddress, purpose: ClientPurpose): Boolean =
        calls.answer("allowedAddress", host, address, purpose)
    override fun allowTyped(address: String): AutoCloseable = calls.answer("allowTyped", address)
    override val pictureHosts: StateFlow<List<String>> get() = calls.answer("pictureHosts")
    override val pictureNoticeNeeded: StateFlow<Boolean?> get() = calls.answer("pictureNoticeNeeded")
    override val publicHosts: List<String> get() = calls.answer("publicHosts")
    override val providerHosts: StateFlow<List<ProviderHost>> get() = calls.answer("providerHosts")
    override suspend fun pictureNoticeSeen() = calls.done("pictureNoticeSeen")
    override suspend fun setProviderPictures(pass: Pass, on: Boolean): Boolean = calls.answer("setProviderPictures", pass, on)
    override suspend fun setPublicGuides(pass: Pass, on: Boolean): Boolean = calls.answer("setPublicGuides", pass, on)
    override suspend fun setChannelReference(pass: Pass, on: Boolean): Boolean = calls.answer("setChannelReference", pass, on)
}
