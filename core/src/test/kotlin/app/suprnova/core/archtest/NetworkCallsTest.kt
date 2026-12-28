package app.suprnova.core.archtest

import app.suprnova.core.graph.CoreGraph
import com.tngtech.archunit.core.importer.ClassFileImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does every request go through `hosts` and `connections`, which check the host and count the connections? */
class NetworkCallsTest {
    /** Classes that open a connection by themselves, and their subclasses. */
    private val ownConnection = listOf(
        "java.net.Socket", "java.net.ServerSocket", "java.net.DatagramSocket", "javax.net.SocketFactory",
        "java.nio.channels.SocketChannel", "java.net.URLConnection", "androidx.media3.datasource.DefaultHttpDataSource",
        "androidx.media3.datasource.DefaultHttpDataSource\$Factory",
    )

    /**
     * Exception: `playback` derives a client from the checked one, to see when the stream connects. It keeps the host checks,
     * and the requests still go through the permit.
     */
    private val derivedClient = "app.suprnova.core.playback.StreamPlayer"

    @Test
    fun coreOpensConnectionsOnlyInHostsAndConnections() {
        val classes = ClassFileImporter().importUrl(CoreGraph::class.java.protectionDomain.codeSource.location)
            .filter { it.packageName.startsWith("app.suprnova.core") }
        assertTrue(classes.any { it.name == derivedClient })
        val found = classes
            .filterNot { it.packageName.startsWith("app.suprnova.core.hosts") || it.packageName.startsWith("app.suprnova.core.connections") }
            .flatMap { origin ->
                val types = origin.directDependenciesFromSelf.map { it.targetClass.baseComponentType }.filter { target ->
                    target.name.startsWith("android.webkit.") || ownConnection.any { target.isAssignableTo(it) }
                }.map { "${origin.name} uses ${it.name}" }
                val calls = origin.codeUnitCallsFromSelf.filter { call ->
                    val owner = call.targetOwner.name
                    val name = call.target.name
                    owner.startsWith("okhttp3.OkHttpClient") && name == "<init>" ||
                        owner == "okhttp3.OkHttpClient" && name == "newBuilder" && !origin.name.startsWith(derivedClient) ||
                        owner == "java.net.URL" && name in setOf("openConnection", "openStream", "getContent") ||
                        // Kotlin's `URL.readText()` and `URL.readBytes()`.
                        owner.startsWith("kotlin.io.") && call.target.rawParameterTypes.any { it.name == "java.net.URL" }
                }.map { it.description }
                types.distinct() + calls
            }
        assertEquals(emptyList<String>(), found)
    }

    /** `tv`, `tablet` and `app` have no reason to name any of these, so their source is enough. */
    private val networkNames = Regex(
        """\b(Socket|ServerSocket|DatagramSocket|SocketFactory|SSLSocketFactory|SocketChannel|URLConnection|HttpURLConnection""" +
            """|HttpsURLConnection|OkHttpClient|DefaultHttpDataSource|WebView|openConnection|openStream)\b|\bandroid\.webkit\.""" +
            """|\bjava\.net\.URL\b""",
    )

    private fun violations(source: String): List<String> =
        Code(source).let { code -> networkNames.findAll(code.code).map { "${code.line(it.range.first)}: ${it.value}" }.toList() }

    @Test
    fun tvTabletAndAppOpenNoConnection() {
        val found = listOf("tv", "tablet", "app").flatMap { sources("$it/src/main") }
            .flatMap { file -> violations(file.readText()).map { "$file:$it" } }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun theSourceRuleSeesAConnectionAndAllowsTheRest() {
        listOf("val s = Socket(h, 80)", "OkHttpClient()", "url.openConnection()", "WebView(context)", "import java.net.URL")
            .forEach { assertTrue(it, violations(it).isNotEmpty()) }
        assertEquals(emptyList<String>(), violations("import java.net.URI\n// a Socket\nval webViewNote = 1"))
    }
}
