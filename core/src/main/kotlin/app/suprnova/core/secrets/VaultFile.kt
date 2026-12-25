package app.suprnova.core.secrets

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the vault file holds. The logins have the number of their account as key. */
@Serializable
internal data class Secrets(val pin: String? = null, val logins: Map<Long, SavedLogin> = emptyMap()) {
    override fun toString() = "Secrets"
}

/** One login as the vault file writes it. */
@Serializable
internal data class SavedLogin(val username: String, val password: String) {
    override fun toString() = "SavedLogin"
}

/**
 * The encrypted file `vault.bin`: 1 byte format number, 12 bytes IV, then AES-256-GCM over the JSON of [Secrets].
 * GCM also notices a file that was cut or changed. Both functions throw what goes wrong.
 */
internal class VaultFile(private val folder: File, private val keys: VaultKeys) {
    private val file = File(folder, "vault.bin")

    fun exists(): Boolean = file.exists()

    fun read(): Secrets {
        val bytes = file.readBytes()
        if (bytes.size <= HEADER || bytes[0] != FORMAT) throw IOException("Not a vault file of this format")
        val key = keys.current() ?: throw IOException("The key is gone")
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 1, IV_SIZE))
        return Json.decodeFromString(cipher.doFinal(bytes, HEADER, bytes.size - HEADER).decodeToString())
    }

    /** Writes a second file and puts it in the place of the old one only when it is complete. */
    fun write(secrets: Secrets, withNewKey: Boolean) {
        val key = if (withNewKey) keys.renew() else keys.current() ?: throw IOException("The key is gone")
        // The key store refuses an IV from outside, so the cipher makes it.
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key) }
        val content = cipher.doFinal(Json.encodeToString(secrets).encodeToByteArray())
        val next = File(folder, "vault.tmp")
        next.outputStream().use {
            it.write(byteArrayOf(FORMAT) + cipher.iv + content)
            // Without this, a power cut after the rename could leave an empty file.
            it.fd.sync()
        }
        Files.move(next.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private companion object {
        const val CIPHER = "AES/GCM/NoPadding"
        const val FORMAT: Byte = 1
        const val IV_SIZE = 12
        const val HEADER = 1 + IV_SIZE
        const val TAG_BITS = 128
    }
}
