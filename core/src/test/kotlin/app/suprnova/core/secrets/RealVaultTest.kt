package app.suprnova.core.secrets

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import java.io.File
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Does the vault keep the logins and the PIN, and does it never lose or show them when the file or the key fails? */
class RealVaultTest {
    @get:Rule val folder = TemporaryFolder()

    /** Keys as the key store of a device keeps them: they survive a restart of the app. */
    private class TestKeys : VaultKeys {
        var key: SecretKey? = null
        var failures = 0
        var reads = 0
        var made = 0
        override fun current(): SecretKey? {
            reads++
            if (failures > 0) throw ProviderException("Key store failed").also { failures-- }
            return key
        }
        override fun renew(): SecretKey = KeyGenerator.getInstance("AES").run { init(256); generateKey() }.also { key = it; made++ }
    }

    private val keys = TestKeys()
    private var finished = false
    private val setup = Pass(Purpose.SETUP)
    private val settings = Pass(Purpose.SETTINGS)
    private val ended = mutableSetOf<Pass>()
    private val one = AccountId(1)
    private val two = AccountId(2)
    private val login = Login("viewer-one", "secret-one")
    private val other = Login("viewer-two", "secret-two")
    private val file get() = File(folder.root, "vault.bin")

    /** Each new vault is a new start of the app. */
    private fun TestScope.start(setupFinished: suspend () -> Boolean = { finished }) = RealVault(
        folder.root, keys, setupFinished, { pass, purpose -> pass.purpose == purpose && pass !in ended }, StandardTestDispatcher(testScheduler),
    )

    private suspend fun RealVault.finishSetup() {
        assertEquals(VaultResult.Ok(Unit), saveLogin(setup, one, login))
        assertTrue(savePin("1234", null))
        finished = true
    }

    private suspend fun assertUnreadable(vault: RealVault) {
        assertEquals(VaultResult.Unreadable, vault.readPin())
        assertEquals(VaultResult.Unreadable, vault.login(one))
        assertEquals(VaultResult.Unreadable, vault.username(settings, one))
        assertEquals(VaultResult.Unreadable, vault.saveLogin(settings, one, other))
        assertEquals(VaultResult.Unreadable, vault.removeLogin(settings, one))
        assertFalse(vault.savePin("5678", null))
    }

    @Test
    fun whatWasSavedIsThereAfterARestart() = runTest {
        start().finishSetup()
        val vault = start()
        assertEquals(VaultResult.Ok("1234"), vault.readPin())
        assertEquals(VaultResult.Ok(login), vault.login(one))
        assertEquals(VaultResult.Ok("viewer-one"), vault.username(settings, one))
        assertEquals(VaultResult.Ok(null), vault.login(two))
        assertEquals(listOf("vault.bin"), folder.root.list()?.toList())
    }

    @Test
    fun beforeTheSetupTheVaultIsEmpty() = runTest {
        val vault = start()
        assertEquals(VaultResult.Ok(null), vault.readPin())
        assertEquals(VaultResult.Ok(null), vault.login(one))
        assertFalse(file.exists())
    }

    @Test
    fun loginsAreAddedChangedAndRemovedAndThePinStays() = runTest {
        start().finishSetup()
        start().saveLogin(settings, two, other)
        start().saveLogin(settings, one, Login("new", "newer"))
        assertEquals(VaultResult.Ok(Unit), start().removeLogin(settings, two))
        val vault = start()
        assertEquals(VaultResult.Ok(Login("new", "newer")), vault.login(one))
        assertEquals(VaultResult.Ok(null), vault.login(two))
        assertEquals(VaultResult.Ok("1234"), vault.readPin())
        assertEquals("only the setup makes a key", 1, keys.made)
    }

    @Test
    fun aNewPinKeepsTheLoginsAndTakesAConfirmedOne() = runTest {
        start().finishSetup()
        assertTrue(start().savePin("5678", null))
        assertEquals(VaultResult.Ok(login), start().login(one))
        assertTrue(start().savePin("9012", two to other))
        val vault = start()
        assertEquals(VaultResult.Ok("9012"), vault.readPin())
        assertEquals(VaultResult.Ok(login), vault.login(one))
        assertEquals(VaultResult.Ok(other), vault.login(two))
    }

    @Test
    fun aPassThatEndedOrHasAnotherPurposeIsRefused() = runTest {
        start().finishSetup()
        val before = file.readBytes()
        ended += settings
        ended += setup
        val vault = start()
        for (pass in listOf(settings, setup, Pass(Purpose.NEW_PIN))) {
            assertEquals(VaultResult.PassRefused, vault.saveLogin(pass, one, other))
            assertEquals(VaultResult.PassRefused, vault.username(pass, one))
            assertEquals(VaultResult.PassRefused, vault.removeLogin(pass, one))
        }
        assertEquals("a setup shows no saved login", VaultResult.PassRefused, vault.username(Pass(Purpose.SETUP), one))
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun aDeletedKeyIsUnreadableAndDeletesNothing() = runTest {
        start().finishSetup()
        val before = file.readBytes()
        val key = keys.key
        keys.key = null
        assertUnreadable(start())
        assertArrayEquals(before, file.readBytes())
        keys.key = key
        assertEquals("the next start tries again", VaultResult.Ok("1234"), start().readPin())
    }

    @Test
    fun aDamagedFileIsUnreadableAndDeletesNothing() = runTest {
        start().finishSetup()
        val whole = file.readBytes()
        val changed = whole.clone().also { it[it.size - 1] = (it.last() + 1).toByte() }
        val otherFormat = whole.clone().also { it[0] = 2 }
        for (damaged in listOf(ByteArray(0), whole.copyOf(5), whole.copyOf(13), whole.copyOf(whole.size - 1), changed, otherFormat)) {
            file.writeBytes(damaged)
            assertUnreadable(start())
            assertArrayEquals(damaged, file.readBytes())
        }
    }

    @Test
    fun aMissingFileAfterTheSetupIsUnreadable() = runTest {
        start().finishSetup()
        assertTrue(file.delete())
        assertUnreadable(start())
        assertFalse(file.exists())
        assertEquals("the key stays", 1, keys.made)
    }

    @Test
    fun oneFailureOfTheKeyStoreDoesNotCount() = runTest {
        start().finishSetup()
        keys.failures = 1
        assertEquals(VaultResult.Ok("1234"), start().readPin())
        keys.failures = 2
        val vault = start()
        keys.reads = 0
        assertEquals(VaultResult.Unreadable, vault.readPin())
        assertEquals(VaultResult.Unreadable, vault.login(one))
        assertEquals("not again before the next start", 2, keys.reads)
        assertEquals(VaultResult.Ok("1234"), start().readPin())
    }

    @Test
    fun aNewPinWithALoginReplacesAnUnreadableFile() = runTest {
        start().finishSetup()
        start().saveLogin(settings, two, other)
        keys.key = null
        val vault = start()
        assertFalse(vault.savePin("5678", null))
        assertTrue(vault.savePin("5678", one to login))
        for (now in listOf(vault, start())) {
            assertEquals(VaultResult.Ok("5678"), now.readPin())
            assertEquals(VaultResult.Ok(login), now.login(one))
            assertEquals(VaultResult.Ok(null), now.login(two))
        }
        assertTrue(file.delete())
        assertTrue("also a missing one", start().savePin("9012", one to login))
        assertEquals(VaultResult.Ok("9012"), start().readPin())
    }

    @Test
    fun aSetupReplacesEveryOldFile() = runTest {
        val spoil = listOf<() -> Unit>({}, { file.writeBytes(byteArrayOf(1, 2, 3)) }, { keys.key = null })
        for (change in spoil) {
            start().finishSetup()
            change()
            finished = false
            val made = keys.made
            assertEquals(VaultResult.Ok(Unit), start().saveLogin(setup, two, other))
            val vault = start()
            assertEquals(VaultResult.Ok(null), vault.readPin())
            assertEquals(VaultResult.Ok(null), vault.login(one))
            assertEquals(VaultResult.Ok(other), vault.login(two))
            assertEquals(made + 1, keys.made)
        }
    }

    @Test
    fun aFailedWriteKeepsTheOldFile() = runTest {
        val vault = start()
        vault.finishSetup()
        val before = file.readBytes()
        // A folder in the place of the second file fails as a full storage does.
        val inTheWay = File(folder.root, "vault.tmp").also { it.mkdir() }
        assertFalse(vault.savePin("5678", null))
        assertEquals(VaultResult.Unreadable, vault.saveLogin(settings, two, other))
        assertEquals(VaultResult.Ok("1234"), vault.readPin())
        assertEquals(VaultResult.Ok(null), vault.login(two))
        assertArrayEquals(before, file.readBytes())
        inTheWay.delete()
        assertTrue(vault.savePin("5678", null))
        assertEquals(VaultResult.Ok("5678"), start().readPin())
    }

    @Test
    fun aFailedSetupReportsItAndCanBeRepeated() = runTest {
        val inTheWay = File(folder.root, "vault.tmp").also { it.mkdir() }
        val vault = start()
        assertEquals(VaultResult.Unreadable, vault.saveLogin(setup, one, login))
        inTheWay.delete()
        vault.finishSetup()
        assertEquals(VaultResult.Ok(login), start().login(one))
    }

    @Test
    fun aSetupDuringTheFirstReadIsNotForgotten() = runTest {
        val answer = CompletableDeferred<Boolean>()
        val vault = start { answer.await() }
        val read = async { vault.readPin() }
        runCurrent()
        val save = async { vault.saveLogin(setup, one, login) }
        runCurrent()
        answer.complete(false)
        assertEquals(VaultResult.Ok(null), read.await())
        assertEquals(VaultResult.Ok(Unit), save.await())
        assertEquals(VaultResult.Ok(login), vault.login(one))
    }

    @Test
    fun theFileHasItsFormatAndHidesTheLogin() = runTest {
        start().finishSetup()
        val bytes = file.readBytes()
        assertEquals(1.toByte(), bytes[0])
        val text = bytes.toString(Charsets.ISO_8859_1)
        for (secret in listOf(login.username, login.password, "username", "pin")) assertFalse(secret, text.contains(secret))
        val first = bytes.copyOfRange(1, 13)
        start().savePin("1234", null)
        assertFalse("each write has its own IV", first.contentEquals(file.readBytes().copyOfRange(1, 13)))
    }

    @Test
    fun theSecretsDoNotShowInTexts() {
        assertEquals("Secrets", Secrets("1234", mapOf(1L to SavedLogin("viewer", "secret"))).toString())
        assertEquals("SavedLogin", SavedLogin("viewer", "secret").toString())
    }
}
