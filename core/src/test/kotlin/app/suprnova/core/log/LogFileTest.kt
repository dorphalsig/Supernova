package app.suprnova.core.log

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.TitleId
import app.suprnova.core.graph.CoreGraph
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Optional
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import org.slf4j.LoggerFactory

/** Does a readable log reach the file, the copy and logcat, and never a private value? */
@RunWith(AndroidJUnit4::class)
class LogFileTest {
    @get:Rule val temp = TemporaryFolder()

    private val log = LoggerFactory.getLogger("playback")

    private val login = "zebrafjord"
    private val password = "quokkamoss"
    private val host = "walrusinn.example"
    private val address = "http://$host/live/$login/$password/1.ts"

    @Before fun start() {
        LogOutput.detach()
        ShadowLog.clear()
    }

    @After fun stop() = LogOutput.detach()

    private fun logFile(testBuild: Boolean = false, sizeLimit: Long = 100_000) =
        RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), temp.root, testBuild, sizeLimit)

    private fun written() = listOf("log-old.txt", "log.txt").map { temp.root.resolve("log/$it") }
        .filter { it.exists() }.joinToString("") { it.readText() }

    private fun logcat() = ShadowLog.getLogs().filter { it.tag == "Suprnova" }.map { it.msg }

    /** Every mistake that a developer could make with a private value. */
    private fun logPrivateValues() {
        log.info("Opening {}", address)
        log.info("Opening {}", StringBuilder(address))
        log.info("Opening {}", URI.create(address))
        log.info("Opening {}", arrayOf(address) as Any)
        log.info("Opening {}", listOf(login, password))
        log.info("Opening {}", Optional.of(host))
        log.info("Opening {} of {}", login, host)
        log.info("Failed", IOException("cannot open $host", RuntimeException("$login:$password")))
        log.warn("Failed {}", 7, IOException(password))
        log.atInfo().addKeyValue("address", host).log("Opening")
        log.atInfo().addKeyValue(login, password).addArgument(host).log("Opening {}")
        log.atError().setCause(IOException(login)).log("Failed")
        log.atError().addArgument(IOException(login)).log("Failed")
        log.info("Too many values {}", 1, address)
        // A text put together in the code, with an address: the whole line is dropped.
        log.info("Opening $address")
    }

    private fun assertNoPrivateValue(text: String) =
        listOf(login, password, host).forEach { assertFalse("$it in:\n$text", it in text) }

    @Test
    fun noPrivateValueReachesTheFile() {
        logFile(testBuild = true)
        logPrivateValues()
        val text = written()
        assertNoPrivateValue(text)
        assertTrue(text, "INFO playback Opening [String removed] of [String removed]" in text)
        assertTrue(text, "WARN playback Failed 7\n  error java.io.IOException\n    at " in text)
        assertTrue(text, "caused by java.lang.RuntimeException" in text)
        assertFalse(text, "://" in text)
    }

    @Test
    fun aLineHasTimeLevelPartAndTheAllowedValues() {
        logFile()
        log.info("Account {} title {} listing {} {} channel {} {} {}", AccountId(1), TitleId(2), ListingId(3), ServerNumber(4),
            57_526, true, DeviceType.TV)
        val line = written().trim()
        val expected = """\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d{3})?Z INFO playback Account AccountId\(value=1\) title TitleId\(value=2\) """ +
            """listing ListingId\(value=3\) ServerNumber\(value=4\) channel 57526 true TV"""
        assertTrue(line, Regex(expected).matches(line))
    }

    @Test
    fun theFirstPlacesOfAnErrorAreWritten() {
        logFile()
        log.error("Failed", IOException("x").apply { stackTrace = Array(9) { StackTraceElement("Some", "place$it", "Some.kt", it) } })
        assertTrue(written(), "Some.place4(Some.kt:4)" in written())
        assertFalse(written(), "place5" in written())
    }

    @Test
    fun debugIsWrittenOnlyWhileItIsOn() {
        val file = logFile()
        log.debug("Off at the start")
        file.setDebug(true)
        log.debug("Switched on")
        file.setDebug(false)
        log.debug("Switched off")
        assertTrue("Switched on" in written())
        assertFalse("Off at the start" in written())
        assertFalse("Switched off" in written())
    }

    @Test
    fun aTestBuildAlwaysLogsDebug() {
        val file = logFile(testBuild = true)
        file.setDebug(false)
        log.debug("A step")
        assertTrue("A step" in written())
    }

    @Test
    fun linesFromBeforeTheFileAreKept() {
        log.info("The app starts")
        log.debug("A step of the start")
        logFile(testBuild = true)
        assertTrue("The app starts" in written() && "A step of the start" in written())
    }

    @Test
    fun theSecondFileReplacesTheOlderOneAtTheSizeLimit() {
        logFile(sizeLimit = 200)
        (10..30).forEach { log.info("Message number {}", it) }
        val old = temp.root.resolve("log/log-old.txt")
        val current = temp.root.resolve("log/log.txt")
        assertEquals(2, temp.root.resolve("log").list()!!.size)
        assertTrue(old.length() in 1..200)
        assertTrue(current.length() in 1..200)
        assertFalse("number 10" in written())
        assertTrue("number 30" in current.readText())
    }

    @Test
    fun thePreparedCopyHoldsBothFilesAndCanBeWrittenAfterTheLogGoesOn() = runTest {
        val file = logFile(sizeLimit = 200)
        (10..30).forEach { log.info("Message number {}", it) }
        val both = written()
        assertTrue(file.prepare())
        (31..60).forEach { log.info("Message number {}", it) }

        val target = ByteArrayOutputStream()
        assertTrue(file.writeTo(target))
        assertEquals(both, target.toString())
        val path = file.writeToSharedStorage()
        assertEquals(both, File(path!!).readText())
    }

    @Test
    fun aCopyThatCannotBeMadeIsReported() = runTest {
        // A file where the folder of the copy should be: writing fails as on a full storage.
        temp.newFile("cache")
        val file = logFile()
        log.info("A message")
        assertFalse(file.prepare())
        assertFalse(file.writeTo(ByteArrayOutputStream()))
    }

    @Test
    fun aLineThatCannotBeWrittenDoesNotStopTheApp() {
        // A file where the folder of the log should be.
        val folder = temp.newFile("log")
        logFile(testBuild = true)
        log.info("Lost in the file")
        assertTrue(logcat().any { "Lost in the file" in it })
        // The next line is written as soon as writing works again.
        folder.delete()
        log.info("Written again")
        assertTrue("Written again" in written())
    }

    @Test
    fun onlyTheNewestLinesWaitForTheFile() {
        (1..501).forEach { log.info("Line {}.", it) }
        logFile()
        assertFalse("Line 1." in written())
        assertTrue("Line 2." in written() && "Line 501." in written())
    }

    @Test
    fun aDeviceWithoutSharedStorageGetsNoPath() = runTest {
        val file = RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), shared = null, testBuild = false)
        log.info("A message")
        assertTrue(file.prepare())
        assertNull(file.writeToSharedStorage())
    }

    @Test
    fun aCopyToSharedStorageThatFailsGetsNoPath() = runTest {
        // Nothing was prepared, so there is nothing to copy.
        assertNull(logFile().writeToSharedStorage())
    }

    @Test
    fun aTestBuildWritesToLogcatWithoutPrivateValues() {
        logFile(testBuild = true)
        logPrivateValues()
        log.debug("A step")
        assertTrue(logcat().any { "A step" in it })
        assertNoPrivateValue(logcat().joinToString("\n"))
        assertFalse(logcat().any { "://" in it })
    }

    @Test
    fun anotherBuildWritesNothingToLogcat() {
        log.info("Before the file")
        logFile().setDebug(true)
        logPrivateValues()
        assertEquals(emptyList<String>(), logcat())
    }

    private fun appWithVersion(name: String): Context = ApplicationProvider.getApplicationContext<Context>().also {
        shadowOf(it.packageManager).getInternalMutablePackageInfo(it.packageName).versionName = name
    }

    @Test
    fun aVersionNameThatEndsInTestMakesATestBuild() {
        val context = appWithVersion("0.1-test")
        assertTrue(CoreGraph(context, emptySet()).logFile is RealLogFile)
        log.debug("A step")
        assertTrue(File(context.getExternalFilesDir(null), "log.txt").readText().contains("A step"))
        assertTrue(logcat().any { "A step" in it })
    }

    @Test
    fun anotherVersionNameKeepsTheLogInTheApp() {
        val context = appWithVersion("0.1")
        assertTrue(CoreGraph(context, emptySet()).logFile is RealLogFile)
        log.info("A message")
        log.debug("A step")
        val text = File(context.filesDir, "log/log.txt").readText()
        assertTrue("A message" in text)
        assertFalse("A step" in text)
        assertFalse(File(context.getExternalFilesDir(null), "log.txt").exists())
        assertEquals(emptyList<String>(), logcat())
    }

    @Test fun theSavedCopyBeginsWithTheHeader() = runTest {
        val file = RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), temp.root, false, header = { "Suprnova 1\n" })
        log.info("A line")
        assertTrue(file.prepare())
        val copy = ByteArrayOutputStream().also { assertTrue(file.writeTo(it)) }.toString()
        assertTrue(copy, copy.startsWith("Suprnova 1\n") && "A line" in copy)
    }

    @Test fun theNameOfADecoderIsWrittenAndNoOtherText() {
        logFile()
        log.info("Decoder {}", DecoderName("c2.qti.avc.decoder"))
        log.info("Decoder {}", DecoderName(address))
        log.info("Decoder {}", DecoderName("zebrafjord quokkamoss"))
        assertTrue(written(), "Decoder c2.qti.avc.decoder" in written())
        assertNoPrivateValue(written())
    }

    @Test fun theLogFileOfTheAppNamesTheVersionTheDeviceAndItsScreen() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = CoreGraph(context, emptySet()).logFile
        assertTrue(file.prepare())
        val copy = ByteArrayOutputStream().also { assertTrue(file.writeTo(it)) }.toString()
        val lines = copy.lines()
        assertTrue(copy, lines[0].startsWith("Suprnova "))
        assertTrue(copy, lines[1] == "Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        assertTrue(copy, lines[2].startsWith("Android ${Build.VERSION.RELEASE} "))
        assertTrue(copy, Regex("""Screen: \d+x\d+ px, density \d+ dpi""").matches(lines[3]))
    }
}
