package app.suprnova.core.secrets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import java.io.File
import java.security.KeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does the vault work with Android's own key store, which only a device has? */
@RunWith(AndroidJUnit4::class)
class VaultDeviceTest {
    private val folder = File(ApplicationProvider.getApplicationContext<Context>().noBackupFilesDir, "vault-test")
    private val file = File(folder, "vault.bin")
    private val account = AccountId(1)
    private val login = Login("viewer-one", "secret-one")
    private var finished = false

    /** Each new vault is a new start of the app: it knows only the file and the key store. */
    private fun start() =
        RealVault(folder, DeviceKeys(ALIAS), { finished }, { pass, purpose -> pass.purpose == purpose }, Dispatchers.IO.limitedParallelism(1))

    private fun deleteKey() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)

    @Before
    fun setUp() = runBlocking {
        folder.deleteRecursively()
        folder.mkdirs()
        val vault = start()
        assertEquals(VaultResult.Ok(Unit), vault.saveLogin(Pass(Purpose.SETUP), account, login))
        assertTrue(vault.savePin("1234", null))
        finished = true
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
        deleteKey()
    }

    @Test
    fun whatWasSavedIsThereAfterARestart() = runBlocking {
        val vault = start()
        assertEquals(VaultResult.Ok("1234"), vault.readPin())
        assertEquals(VaultResult.Ok(login), vault.login(account))
        val text = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(text.contains(login.username) || text.contains(login.password))
    }

    @Test
    fun aDeletedKeyIsUnreadableUntilALoginReplacesTheFile() = runBlocking {
        val before = file.readBytes()
        deleteKey()
        val vault = start()
        assertEquals(VaultResult.Unreadable, vault.login(account))
        assertFalse(vault.savePin("5678", null))
        assertArrayEquals(before, file.readBytes())
        assertTrue(vault.savePin("5678", account to login))
        assertEquals(VaultResult.Ok("5678"), start().readPin())
    }

    @Test
    fun aCutFileIsUnreadableAndStays() = runBlocking {
        val cut = file.readBytes().let { it.copyOf(it.size / 2) }
        file.writeBytes(cut)
        assertEquals(VaultResult.Unreadable, start().readPin())
        assertArrayEquals(cut, file.readBytes())
    }

    @Test
    fun aSetupReplacesAFileWithAnotherKey() = runBlocking {
        deleteKey()
        DeviceKeys(ALIAS).renew()
        assertEquals(VaultResult.Unreadable, start().readPin())
        assertEquals(VaultResult.Ok(Unit), start().saveLogin(Pass(Purpose.SETUP), account, login))
        val vault = start()
        assertEquals(VaultResult.Ok(login), vault.login(account))
        assertEquals(VaultResult.Ok(null), vault.readPin())
    }

    private companion object {
        const val ALIAS = "suprnova.vault.test"
    }
}
