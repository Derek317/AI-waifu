package dev.aichan.companion.core.secret

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore as PlatformKeyStore

/**
 * Small secrets such as API keys, encrypted with a key that never leaves the Android Keystore.
 * The file, secrets.xml, is left out of backups by res/xml/backup_rules.xml and data_extraction_rules.xml.
 */
class KeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    /** Slow, like [get]: not for the main thread. Fails with an IOException. */
    fun put(name: String, secret: String) {
        val sealed = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(name.toByteArray())
            cipher.iv + cipher.doFinal(secret.toByteArray())
        } catch (e: Exception) { // GeneralSecurityException, and unchecked ones such as ProviderException
            throw IOException("The phone's secure storage failed, so the key was not saved. Try again.", e)
        }
        prefs.edit { putString(name, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
    }

    /** Null when nothing is stored or it can no longer be decrypted; ask the user for it again. */
    fun get(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return try {
            val sealed = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
            cipher.updateAAD(name.toByteArray())
            String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES))
        } catch (_: Exception) { // as in put, and IllegalArgumentException for broken text
            null
        }
    }

    fun remove(name: String) = prefs.edit { remove(name) }

    private fun key(): SecretKey = synchronized(lock) {
        val store = PlatformKeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }
            .generateKey()
    }

    private companion object {
        const val ALIAS = "aichan_secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        val lock = Any()
    }
}
