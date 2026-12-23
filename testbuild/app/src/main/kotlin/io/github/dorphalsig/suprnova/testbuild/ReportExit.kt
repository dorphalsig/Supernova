package io.github.dorphalsig.suprnova.testbuild

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket

/** Serves the report to a browser in the home network, only while the report screen is open. */
class ReportServer(private val text: () -> String) : AutoCloseable {
    private val socket = runCatching { ServerSocket(8765) }.getOrNull()

    init {
        socket?.let { server ->
            Thread {
                while (!server.isClosed) {
                    runCatching {
                        server.accept().use { client ->
                            client.soTimeout = 3000
                            val reader = client.getInputStream().bufferedReader()
                            while (!reader.readLine().isNullOrEmpty()) Unit
                            val body = text().toByteArray()
                            client.getOutputStream().apply {
                                write(
                                    ("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                                        "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
                                )
                                write(body)
                                flush()
                            }
                        }
                    }
                }
            }.start()
        }
    }

    val address: String?
        get() {
            if (socket == null) return null
            val ip = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            return ip?.let { "http://${it.hostAddress}:8765" }
        }

    override fun close() {
        socket?.close()
    }
}

/** Also saves the report as a file in Downloads. Returns false before Android 10 or on failure. */
fun saveToDownloads(context: Context, text: String): Boolean {
    if (Build.VERSION.SDK_INT < 29) return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "suprnova-report-${System.currentTimeMillis() / 1000}.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
    }.isSuccess
}
