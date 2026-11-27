package com.zeder11.kejian.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class SitLoginCredentials(val account: String, val password: String)

internal class SitLoginVault(context: Context, private val keyAlias: String = "kejian.sit-login.v1") {
    private val path = File(context.noBackupFilesDir, "sit-login.enc")
    private val file = AtomicFile(path)

    suspend fun isConfigured(): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) { path.exists() }
    }

    suspend fun save(account: String, password: String) = withContext(Dispatchers.IO) {
        require(account.isNotBlank() && account.length <= 128 && password.isNotBlank() && password.length <= 256)
        synchronized(lock) {
            val store = keyStore()
            val key = (store.getKey(keyAlias, null) as? SecretKey) ?: KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build())
                }.generateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
            val plain = JSONArray().put(account.trim()).put(password).toString().toByteArray(Charsets.UTF_8)
            val sealed = try { cipher.doFinal(plain) } finally { plain.fill(0) }
            check(cipher.iv.size == IV_SIZE)
            val stream = file.startWrite()
            try {
                stream.write(cipher.iv)
                stream.write(sealed)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        }
    }

    suspend fun read(): SitLoginCredentials? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (!path.exists()) return@synchronized null
            val key = keyStore().getKey(keyAlias, null) as? SecretKey ?: throw IOException("Missing local key")
            val bytes = file.readFully()
            if (bytes.size <= IV_SIZE + 16 || bytes.size > 8192) throw IOException("Invalid local credentials")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_SIZE))
            val decoded = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
            try {
                val fields = JSONArray(decoded.toString(Charsets.UTF_8))
                SitLoginCredentials(fields.getString(0), fields.getString(1))
            } finally {
                decoded.fill(0)
            }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            file.delete()
            if (path.exists()) throw IOException("Could not clear local credentials")
            keyStore().deleteEntry(keyAlias)
        }
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        val lock = Any()
    }
}
