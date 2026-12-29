package app.suprnova.core.parts

import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.TypedAddress
import app.suprnova.core.log.LogFile
import java.io.OutputStream

class FakeDeviceFacts(val calls: Calls = Calls()) : DeviceFacts {
    override val type: DeviceType get() = calls.answer("type")
    override val country: String get() = calls.answer("country")
    override val languages: List<String> get() = calls.answer("languages")
    override val totalMemory: Long get() = calls.answer("totalMemory")
    override val hasNetwork: Boolean get() = calls.answer("hasNetwork")
    override val appVersion: String get() = calls.answer("appVersion")
}

class FakeTypedAddress(val calls: Calls = Calls()) : TypedAddress {
    override fun clean(text: String): String? = calls.answer("clean", text)
}

class FakeLogFile(val calls: Calls = Calls()) : LogFile {
    override fun setDebug(on: Boolean) = calls.done("setDebug", on)
    override suspend fun prepare(): Boolean = calls.answer("prepare")
    override suspend fun writeTo(target: OutputStream): Boolean = calls.answer("writeTo", target)
    override suspend fun writeToSharedStorage(): String? = calls.answer("writeToSharedStorage")
}
