package io.github.dorphalsig.suprnova.testbuild

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import probe.Account
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The login stays on the device, encrypted with a key that never leaves Android's key store. */
class LoginStore(context: Context) {
    private val prefs = context.getSharedPreferences("login", Context.MODE_PRIVATE)
    private val alias = "suprnova-test-login"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    fun save(account: Account) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.doFinal(listOf(account.server, account.user, account.password).joinToString("\n").toByteArray())
        prefs.edit().putString("iv", Base64.encodeToString(cipher.iv, 0)).putString("data", Base64.encodeToString(data, 0)).apply()
    }

    fun load(): Account? = runCatching {
        val iv = Base64.decode(prefs.getString("iv", null)!!, 0)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        val (server, user, password) = cipher.doFinal(Base64.decode(prefs.getString("data", null)!!, 0)).decodeToString().split("\n")
        Account(server, user, password)
    }.getOrNull()

    fun delete() = prefs.edit().clear().apply()
}
