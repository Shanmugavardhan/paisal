package com.paisapilot.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Result of loading/creating the SQLCipher DB key wrapped by Android Keystore AES-256-GCM.
 * Never silently wipes the database on Keystore failure — surfaces a typed recovery state.
 */
sealed class KeyLoadResult {
    data class Success(val key: ByteArray) : KeyLoadResult() {
        override fun toString(): String = "KeyLoadResult.Success([REDACTED])"
    }

    sealed class Failure(val cause: Throwable) : KeyLoadResult() {
        class BadTag(cause: AEADBadTagException) : Failure(cause)
        class KeyInvalidated(cause: KeyPermanentlyInvalidatedException) : Failure(cause)
        class UnrecoverableKey(cause: UnrecoverableKeyException) : Failure(cause)
        class SecurityFailure(cause: GeneralSecurityException) : Failure(cause)
    }
}

/**
 * Generates a 32-byte `SecureRandom` SQLCipher key on first launch, wraps it with
 * Android Keystore AES-256-GCM (`setUserAuthenticationRequired(false)` with standard TEE fallback),
 * and stores `[ivLen(1 byte)][iv][ciphertext+tag]` in `context.noBackupFilesDir`.
 */
class SqlCipherKeyManager(
    private val context: Context,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
    private val blobFileName: String = DEFAULT_BLOB_FILE,
) {
    private val blobFile: File
        get() = File(context.noBackupFilesDir, blobFileName)

    fun loadOrCreateKey(): KeyLoadResult {
        return try {
            if (blobFile.exists()) {
                unwrapExistingKey()
            } else {
                createAndWrapKey()
            }
        } catch (e: AEADBadTagException) {
            KeyLoadResult.Failure.BadTag(e)
        } catch (e: KeyPermanentlyInvalidatedException) {
            KeyLoadResult.Failure.KeyInvalidated(e)
        } catch (e: UnrecoverableKeyException) {
            KeyLoadResult.Failure.UnrecoverableKey(e)
        } catch (e: GeneralSecurityException) {
            KeyLoadResult.Failure.SecurityFailure(e)
        }
    }

    fun wrapAndStoreKey(rawKey: ByteArray) {
        try {
            val wrappingKey = getOrCreateWrappingKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(rawKey)
            val blob = ByteArray(1 + iv.size + ciphertext.size)
            blob[0] = iv.size.toByte()
            System.arraycopy(iv, 0, blob, 1, iv.size)
            System.arraycopy(ciphertext, 0, blob, 1 + iv.size, ciphertext.size)
            blobFile.parentFile?.mkdirs()
            blobFile.writeBytes(blob)
        } finally {
            rawKey.fill(0)
        }
    }

    fun deleteKeyAndBlob() {
        if (blobFile.exists()) blobFile.delete()
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(keyAlias)) ks.deleteEntry(keyAlias)
        }
    }

    private fun createAndWrapKey(): KeyLoadResult.Success {
        val rawKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val wrappingKey = getOrCreateWrappingKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(rawKey)
        val blob = ByteArray(1 + iv.size + ciphertext.size)
        blob[0] = iv.size.toByte()
        System.arraycopy(iv, 0, blob, 1, iv.size)
        System.arraycopy(ciphertext, 0, blob, 1 + iv.size, ciphertext.size)
        blobFile.parentFile?.mkdirs()
        blobFile.writeBytes(blob)
        return KeyLoadResult.Success(rawKey)
    }

    private fun unwrapExistingKey(): KeyLoadResult.Success {
        val blob = blobFile.readBytes()
        require(blob.size > 13) { "Corrupt wrapped key blob" }
        val ivLen = blob[0].toInt() and 0xFF
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val ciphertext = blob.copyOfRange(1 + ivLen, blob.size)
        val wrappingKey = getExistingWrappingKey()
            ?: throw UnrecoverableKeyException("Keystore alias $keyAlias missing while blob exists")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey, GCMParameterSpec(128, iv))
        val rawKey = cipher.doFinal(ciphertext)
        return KeyLoadResult.Success(rawKey)
    }

    private fun getExistingWrappingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateWrappingKey(): SecretKey {
        getExistingWrappingKey()?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "paisapilot_db_wrap_v1"
        const val DEFAULT_BLOB_FILE = "pp_db_key.bin"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

