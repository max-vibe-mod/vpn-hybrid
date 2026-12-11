package app.vpnhybrid

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import java.io.File

class ProfileStore(context: Context) {
    private val app = context.applicationContext
    private val encryptedFile = File(app.filesDir, "vault.bin")
    private val plainFile = File(app.filesDir, "vault.json")
    private val lock = Any()

    fun load(): Vault = synchronized(lock) {
        val raw = readEncrypted() ?: readPlain() ?: return Vault()
        return try {
            vaultFromJson(raw)
        } catch (_: Exception) {
            Vault()
        }
    }

    fun save(vault: Vault) = synchronized(lock) {
        val bytes = vault.toJson().toString().toByteArray()
        try {
            if (encryptedFile.exists()) encryptedFile.delete()
            encrypted().openFileOutput().use { it.write(bytes) }
            if (plainFile.exists()) plainFile.delete()
        } catch (_: Exception) {
            plainFile.writeBytes(bytes)
        }
    }

    private fun readEncrypted(): String? {
        if (!encryptedFile.exists()) return null
        return try {
            encrypted().openFileInput().use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: Exception) {
            null
        }
    }

    private fun readPlain(): String? {
        if (!plainFile.exists()) return null
        return plainFile.readText()
    }

    private fun encrypted(): EncryptedFile {
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedFile.Builder(
            app,
            encryptedFile,
            key,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
        ).build()
    }
}
