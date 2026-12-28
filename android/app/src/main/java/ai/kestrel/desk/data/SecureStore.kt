package ai.kestrel.desk.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class DeskConnection(val baseUrl: String, val accessKey: String)

class SecureStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kestrel_secure", Context.MODE_PRIVATE)

    fun save(baseUrl: String, accessKey: String) {
        val encrypted = encrypt(accessKey)
        prefs.edit()
            .putString(KEY_URL, baseUrl)
            .putString(KEY_SECRET, encrypted)
            .commit()
    }

    fun load(): DeskConnection? {
        val url = prefs.getString(KEY_URL, null) ?: return null
        val encrypted = prefs.getString(KEY_SECRET, null) ?: return null
        return runCatching { DeskConnection(url, decrypt(encrypted)) }.getOrNull()
    }

    fun savedUrl(): String = prefs.getString(KEY_URL, null).orEmpty()

    fun clear() {
        prefs.edit().remove(KEY_SECRET).remove(KEY_URL).commit()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivSize = combined[0].toInt()
        val iv = combined.copyOfRange(1, 1 + ivSize)
        val ciphertext = combined.copyOfRange(1 + ivSize, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "kestrel.desk.access.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_URL = "desk_url"
        private const val KEY_SECRET = "desk_key_enc"
    }
}
