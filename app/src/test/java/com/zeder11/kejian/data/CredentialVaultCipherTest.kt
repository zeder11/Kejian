package com.zeder11.kejian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.ProviderException

class CredentialVaultCipherTest {

    @Test
    fun recreatesKeyWhenExistingKeyThrowsGeneralSecurityException() {
        var deleted = false
        var generated = false
        val cipher = newVaultEncryptionCipher(
            loadExistingKey = { "stale-key" },
            deleteKey = { deleted = true },
            initCipher = { key ->
                if (key == "stale-key") throw GeneralSecurityException("key permanently invalidated")
                "cipher:$key"
            },
            generateReplacementKey = {
                generated = true
                "fresh-key"
            }
        )
        assertTrue(deleted)
        assertTrue(generated)
        assertEquals("cipher:fresh-key", cipher)
    }

    @Test
    fun recreatesKeyWhenExistingKeyThrowsProviderExceptionAndToleratesDeleteFailure() {
        var deleteAttempted = false
        var generated = false
        val cipher = newVaultEncryptionCipher(
            loadExistingKey = { "broken-tee-key" },
            deleteKey = {
                deleteAttempted = true
                throw ProviderException("Keystore operation failed")
            },
            initCipher = { key ->
                if (key == "broken-tee-key") throw ProviderException("TEE error")
                "cipher:$key"
            },
            generateReplacementKey = {
                generated = true
                "replacement-key"
            }
        )
        assertTrue(deleteAttempted)
        assertTrue(generated)
        assertEquals("cipher:replacement-key", cipher)
    }
}
