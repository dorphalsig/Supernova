package app.suprnova.core.archtest

import app.suprnova.core.graph.CoreGraph
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.importer.ClassFileImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does every part use only what the table "Which part may use which" of the build spec allows it? */
class PartLinksTest {
    /** The table. `log` and `common` are for every part. `screens` and `graph` are not here, see [mayUse]. */
    private val table = mapOf(
        "common" to setOf(),
        "log" to setOf(),
        "profiles" to setOf(),
        "catalog" to setOf(),
        "guide" to setOf("catalog"),
        "connections" to setOf(),
        "secrets" to setOf("profiles"),
        "storage" to setOf("profiles", "catalog", "guide"),
        "hosts" to setOf("storage", "profiles"),
        "xc" to setOf("connections", "secrets"),
        "publicfiles" to setOf("hosts", "catalog"),
        "sync" to setOf("connections", "xc", "publicfiles", "catalog", "guide", "storage", "profiles"),
        "playback" to setOf("connections", "xc", "storage", "profiles"),
        "images" to setOf("connections", "hosts", "storage", "xc"),
    )

    private val withoutAndroid = setOf("common", "profiles", "catalog", "guide", "connections")

    /** The Compose compiler puts this note on every class of `core`, so it says nothing about the code. */
    private val addedByCompiler = "androidx.compose.runtime.internal.StabilityInferred"

    /** Exception: the build spec says `catalog` has no Android code, but its fold of names needs ICU, which Java lacks. */
    private val androidAllowed = setOf("catalog" to "android.icu.lang.UCharacter")

    /**
     * What `tv` and `tablet` may name besides `screens`, `common`, `log` and `R`: the video area, the pictures, and the data
     * classes in the states of the screens. A new data class in a state gets its name here.
     */
    private val forScreensOfTvAndTablet = setOf(
        "catalog.Genre",
        "playback.VideoArea", "playback.PlayerState", "playback.StopCause",
        "playback.TitleState", "playback.Progress",
        "images.ChannelLogo", "images.Poster", "images.Backdrop",
        "storage.ChannelCard", "storage.ChannelList", "storage.Chip", "storage.GridRow", "storage.OpenList",
        "storage.MovieCard", "storage.MovieInProgress", "storage.MovieKey", "storage.Place", "storage.TopicRow",
        "sync.CatalogPart", "sync.PartState",
    )

    /** May the part [from] use the class [name] of the part [to]? A part that is not in the table may use nothing. */
    private fun mayUse(from: String, to: String, name: String): Boolean = when {
        from == to || to in setOf("", "log", "common") || from == "graph" -> true // "" is the package of R
        to == "graph" -> false
        from == "screens" -> !(to == "secrets" && name == "SecretReader")
        from == "images" && to == "xc" -> name == "Addresses"
        else -> to in table[from].orEmpty()
    }

    private val classes = ClassFileImporter()
        .importUrl(CoreGraph::class.java.protectionDomain.codeSource.location)
        .filter { it.packageName.startsWith("app.suprnova.core") }
        .also { found -> check(found.any { it.simpleName == "RealGate" }) { "The classes of core were not found" } }

    private fun partOf(packageName: String) = packageName.removePrefix("app.suprnova.core").removePrefix(".").substringBefore('.')

    private fun dependencies(of: JavaClass) = of.directDependenciesFromSelf.map { it.targetClass.baseComponentType }.distinct()

    @Test
    fun noClassOfCoreUsesAForbiddenPart() {
        val found = classes.flatMap { origin ->
            dependencies(origin).filter {
                it.packageName.startsWith("app.suprnova.") &&
                    !mayUse(partOf(origin.packageName), partOf(it.packageName), it.name.substringAfterLast('.').substringBefore('$'))
            }.map { "${origin.name} uses ${it.name}" }
        }
        assertEquals(emptyList<String>(), found)
    }

    /** The compiler copies constants and inline functions into the caller, so only the source shows these links. */
    @Test
    fun noSourceOfCoreNamesAForbiddenPart() {
        val found = sources("core/src/main").flatMap { file ->
            val from = file.invariantSeparatorsPath.substringAfter("/app/suprnova/core/").substringBefore('/', "")
            references(file.readText()).filterNot { (to, name) -> mayUse(from, to, name) }.map { "$file names ${it.first}.${it.second}" }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun tvTabletAndAppUseOnlyWhatScreensOffer() {
        val found = listOf("tv", "tablet", "app").flatMap { module ->
            sources("$module/src/main").flatMap { file ->
                references(file.readText()).filterNot { (part, name) -> moduleMayUse(module, part, name) }
                    .map { "$file names ${it.first}.${it.second}" }
            }
        }
        assertEquals(emptyList<String>(), found)
    }

    private fun moduleMayUse(module: String, part: String, name: String) =
        part in setOf("", "screens", "common", "log") ||
            // The activities of `app` and its start code.
            if (module == "app") part == "graph" || "$part.$name" == "playback.Leaving" else "$part.$name" in forScreensOfTvAndTablet

    /** The parts of core that a source file names, each with the name behind it. */
    private fun references(source: String): List<Pair<String, String>> =
        Regex("""\bapp\.suprnova\.core\.([a-z]+)\.(\*|\w+)""").findAll(Code(source).code)
            .map { it.groupValues[1] to it.groupValues[2] }.toList()

    @Test
    fun thePartsWithoutAndroidCodeHaveNone() {
        val android = Regex("""^(android|androidx|dalvik|com\.android)\..*""")
        val found = classes.filter { partOf(it.packageName) in withoutAndroid }.flatMap { origin ->
            dependencies(origin)
                .filter { android.matches(it.name) && it.name != addedByCompiler && (partOf(origin.packageName) to it.name) !in androidAllowed }
                .map { "${origin.name} uses ${it.name}" }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun theTableRefuses() {
        assertTrue(mayUse("sync", "xc", "XcApi") && mayUse("images", "xc", "Addresses") && mayUse("catalog", "common", "Sport"))
        listOf(
            Triple("catalog", "guide", "GuideRules"), Triple("xc", "storage", "UserStore"), Triple("images", "xc", "XcApi"),
            Triple("screens", "secrets", "SecretReader"), Triple("storage", "graph", "CoreGraph"), Triple("newpart", "storage", "X"),
        ).forEach { (from, to, name) -> assertTrue("$from must not use $to.$name", !mayUse(from, to, name)) }
        assertTrue(!moduleMayUse("tv", "storage", "UserStore") && !moduleMayUse("tablet", "xc", "XcApi"))
    }
}
