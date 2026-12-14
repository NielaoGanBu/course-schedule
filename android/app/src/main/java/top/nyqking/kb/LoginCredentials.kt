package top.nyqking.kb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object LoginCredentials {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "remembered_usst_login"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    class Entry(val username: String, val password: String)

    private fun file(context: Context) =
        AtomicFile(File(context.noBackupFilesDir, "usst-login.enc"))

    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        val stored = store.getKey(ALIAS, null) as? SecretKey
        if (stored != null || !create) return stored
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    @Synchronized
    fun read(context: Context): Entry? = runCatching {
        val bytes = file(context).readFully()
        if (bytes.size !in (IV_BYTES + TAG_BITS / 8 + 1)..4096) return null
        val key = key(create = false) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        val raw = JSONObject(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).toString(Charsets.UTF_8))
        Entry(raw.getString("username"), raw.getString("password"))
            .takeIf { it.username.isNotBlank() && it.password.isNotEmpty() }
    }.getOrNull()

    @Synchronized
    fun save(context: Context, username: String, password: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, checkNotNull(key(create = true)))
        check(cipher.iv.size == IV_BYTES)
        val raw = JSONObject().put("username", username).put("password", password).toString().toByteArray(Charsets.UTF_8)
        val encrypted = cipher.iv + cipher.doFinal(raw)
        check(encrypted.size <= 4096)
        val file = file(context)
        val stream = file.startWrite()
        try {
            stream.write(encrypted)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }.isSuccess

    @Synchronized
    fun forget(context: Context) {
        file(context).delete()
    }
}
