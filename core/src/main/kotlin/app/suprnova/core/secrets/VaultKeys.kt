package app.suprnova.core.secrets

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** The key of the vault file. Tests on the computer give their own, because only a device has Android's key store. */
internal interface VaultKeys {
    /** The key in use, or null if there is none. */
    fun current(): SecretKey?

    /** Makes a new key, which replaces the one in use. */
    fun renew(): SecretKey
}

/** Keeps the key in Android's key store, which never gives its bytes to the app. */
internal class DeviceKeys(private val alias: String = "suprnova.vault") : VaultKeys {
    override fun current(): SecretKey? = KeyStore.getInstance(STORE).apply { load(null) }.getKey(alias, null) as SecretKey?

    override fun renew(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
    }
}
