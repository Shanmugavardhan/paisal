package com.paisapilot.data.backup

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable, Keystore-independent encrypted backup crypto engine (`12-ANDROID-PLATFORM-AND-SECURITY.md`).
 *
 * - KDF: Platform `PBKDF2WithHmacSHA256`, **600,000 iterations** (explicit `kdf` & `kdfParams` in header;
 *   zero native `.so` additions, preserving 16 KB ELF alignment).
 * - Cipher: `AES/GCM/NoPadding`, 256-bit key, random 16-byte salt, random 12-byte IV, 128-bit auth tag.
 * - Header AAD binding: exact UTF-8 header bytes (`formatVersion`, `schemaVersion`, `kdf`, `kdfParams`, `salt`, `iv`)
 *   are passed into `cipher.updateAAD(headerBytes)` so modifying any header metadata fails authentication.
 * - Memory hygiene: derived key `ByteArray` and caller passphrase `CharArray` are zeroized in `finally`.
 */
object EncryptedBackupCrypto {
    private val MAGIC = byteArrayOf('P'.code.toByte(), 'P'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
    const val FORMAT_VERSION = 1
    const val CURRENT_SCHEMA_VERSION = 1
    const val KDF_NAME = "PBKDF2-HMAC-SHA256"
    const val DEFAULT_ITERATIONS = 600_000
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val KEY_BITS = 256
    const val TAG_BITS = 128

    data class EnvelopeHeader(
        val formatVersion: Int,
        val schemaVersion: Int,
        val kdf: String,
        val kdfParams: String,
        val saltB64: String,
        val ivB64: String,
    ) {
        fun toCanonicalJsonBytes(): ByteArray {
            val json = """{"formatVersion":$formatVersion,"schemaVersion":$schemaVersion,"kdf":"$kdf","kdfParams":"$kdfParams","salt":"$saltB64","iv":"$ivB64"}"""
            return json.toByteArray(StandardCharsets.UTF_8)
        }

        fun iterations(): Int {
            val match = Regex("iterations=([0-9]+)").find(kdfParams)
            return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: DEFAULT_ITERATIONS
        }
    }

    sealed class CryptoResult<out T> {
        data class Ok<T>(val value: T) : CryptoResult<T>()
        data class Err(val reason: FailureReason, val message: String) : CryptoResult<Nothing>()
    }

    enum class FailureReason {
        CORRUPT_ENVELOPE,
        UNSUPPORTED_FORMAT_VERSION,
        INCOMPATIBLE_SCHEMA_VERSION,
        AUTHENTICATION_FAILED,
        UNSUPPORTED_KDF,
    }

    /**
     * Encrypts [plaintext] using [passphrase] and returns the complete portable envelope bytes.
     * Zeroizes [passphrase] and derived key buffers before returning.
     */
    fun encrypt(
        plaintext: ByteArray,
        passphrase: CharArray,
        schemaVersion: Int = CURRENT_SCHEMA_VERSION,
        iterations: Int = DEFAULT_ITERATIONS,
    ): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val b64 = Base64.getEncoder()
        val header = EnvelopeHeader(
            formatVersion = FORMAT_VERSION,
            schemaVersion = schemaVersion,
            kdf = KDF_NAME,
            kdfParams = "iterations=$iterations;dkLen=32",
            saltB64 = b64.encodeToString(salt),
            ivB64 = b64.encodeToString(iv),
        )
        val headerBytes = header.toCanonicalJsonBytes()
        val derivedKey = deriveKey(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val secretKey = SecretKeySpec(derivedKey, "AES")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(headerBytes)
            val ciphertext = cipher.doFinal(plaintext)

            val out = ByteBuffer.allocate(MAGIC.size + 4 + headerBytes.size + ciphertext.size)
            out.put(MAGIC)
            out.putInt(headerBytes.size)
            out.put(headerBytes)
            out.put(ciphertext)
            return out.array()
        } finally {
            derivedKey.fill(0)
            passphrase.fill('\u0000')
        }
    }

    /**
     * Decrypts [envelope] strictly in memory, verifying header AAD and GCM auth tag.
     * Zeroizes [passphrase] and derived key buffers before returning.
     */
    fun decrypt(
        envelope: ByteArray,
        passphrase: CharArray,
        expectedSchemaVersion: Int = CURRENT_SCHEMA_VERSION,
    ): CryptoResult<ByteArray> {
        if (envelope.size < MAGIC.size + 4) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Envelope too short")
        }
        for (i in MAGIC.indices) {
            if (envelope[i] != MAGIC[i]) {
                passphrase.fill('\u0000')
                return CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Invalid backup header magic")
            }
        }
        val headerLen = ByteBuffer.wrap(envelope, MAGIC.size, 4).int
        val headerStart = MAGIC.size + 4
        if (headerLen <= 0 || headerStart + headerLen >= envelope.size) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Invalid header length")
        }
        val headerBytes = envelope.copyOfRange(headerStart, headerStart + headerLen)
        val ciphertext = envelope.copyOfRange(headerStart + headerLen, envelope.size)

        val header = parseHeader(String(headerBytes, StandardCharsets.UTF_8)) ?: run {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Malformed backup header JSON")
        }

        if (header.formatVersion != FORMAT_VERSION) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(
                FailureReason.UNSUPPORTED_FORMAT_VERSION,
                "Unsupported backup format version: ${header.formatVersion}",
            )
        }
        if (header.kdf != KDF_NAME) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.UNSUPPORTED_KDF, "Unsupported KDF: ${header.kdf}")
        }
        val iterations = header.iterations()
        if (iterations < 10_000) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.UNSUPPORTED_KDF, "KDF iteration count too low: $iterations")
        }

        val salt = try {
            Base64.getDecoder().decode(header.saltB64)
        } catch (_: Exception) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Invalid salt encoding")
        }
        val iv = try {
            Base64.getDecoder().decode(header.ivB64)
        } catch (_: Exception) {
            passphrase.fill('\u0000')
            return CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Invalid IV encoding")
        }

        val derivedKey = deriveKey(passphrase, salt, iterations)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(derivedKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(headerBytes) // Exact raw header bytes verified as AAD!
            val plaintext = cipher.doFinal(ciphertext)
            if (header.schemaVersion != expectedSchemaVersion) {
                plaintext.fill(0)
                CryptoResult.Err(
                    FailureReason.INCOMPATIBLE_SCHEMA_VERSION,
                    "Backup schema version ${header.schemaVersion} is incompatible with app schema $expectedSchemaVersion",
                )
            } else {
                CryptoResult.Ok(plaintext)
            }
        } catch (_: AEADBadTagException) {
            CryptoResult.Err(
                FailureReason.AUTHENTICATION_FAILED,
                "Wrong passphrase, tampered header, or corrupted backup file",
            )
        } catch (e: Exception) {
            CryptoResult.Err(FailureReason.CORRUPT_ENVELOPE, "Decryption failed: ${e.message}")
        } finally {
            derivedKey.fill(0)
            passphrase.fill('\u0000')
        }
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun parseHeader(json: String): EnvelopeHeader? {
        fun intVal(key: String): Int? =
            Regex(""""$key"\s*:\s*([0-9]+)""").find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
        fun strVal(key: String): String? =
            Regex(""""$key"\s*:\s*"([^"]*)"""").find(json)?.groupValues?.getOrNull(1)
        return EnvelopeHeader(
            formatVersion = intVal("formatVersion") ?: return null,
            schemaVersion = intVal("schemaVersion") ?: return null,
            kdf = strVal("kdf") ?: return null,
            kdfParams = strVal("kdfParams") ?: return null,
            saltB64 = strVal("salt") ?: return null,
            ivB64 = strVal("iv") ?: return null,
        )
    }
}

