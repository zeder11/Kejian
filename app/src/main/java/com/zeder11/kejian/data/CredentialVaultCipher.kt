package com.zeder11.kejian.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal fun newVaultEncryptionCipher(store: KeyStore, keyAlias: String, transformation: String): Cipher {
    val cipher = Cipher.getInstance(transformation)
    try {
        val existingKey = store.getKey(keyAlias, null) as? SecretKey
        if (existingKey != null) {
            cipher.init(Cipher.ENCRYPT_MODE, existingKey)
            return cipher
        }
    } catch (_: GeneralSecurityException) {
        store.deleteEntry(keyAlias)
    }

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
    val replacementKey = generator.generateKey()
    return Cipher.getInstance(transformation).apply { init(Cipher.ENCRYPT_MODE, replacementKey) }
}
