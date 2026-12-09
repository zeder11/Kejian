package com.zeder11.kejian.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal fun newVaultEncryptionCipher(store: KeyStore, keyAlias: String, transformation: String): Cipher =
    newVaultEncryptionCipher(
        loadExistingKey = { store.getKey(keyAlias, null) as? SecretKey },
        deleteKey = { runCatching { store.deleteEntry(keyAlias) } },
        initCipher = { key -> Cipher.getInstance(transformation).apply { init(Cipher.ENCRYPT_MODE, key) } },
        generateReplacementKey = {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generator.generateKey()
        }
    )

internal inline fun <K, C> newVaultEncryptionCipher(
    loadExistingKey: () -> K?,
    deleteKey: () -> Unit,
    initCipher: (K) -> C,
    generateReplacementKey: () -> K
): C {
    try {
        val existingKey = loadExistingKey()
        if (existingKey != null) {
            return initCipher(existingKey)
        }
    } catch (_: GeneralSecurityException) {
        runCatching { deleteKey() }
    } catch (_: ProviderException) {
        runCatching { deleteKey() }
    }
    return initCipher(generateReplacementKey())
}
