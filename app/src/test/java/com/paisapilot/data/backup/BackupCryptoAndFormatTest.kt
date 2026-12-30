package com.paisapilot.data.backup

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * JVM tests for portable AES-256-GCM + PBKDF2-600k + header AAD encrypted backup format.
 * Uses fast iteration override for unit speed while explicitly verifying default == 600,000.
 */
class BackupCryptoAndFormatTest {

    private val testIterations = 10_000

    @Test fun defaultKdfIterationsAtLeast600k() {
        assertTrue(EncryptedBackupCrypto.DEFAULT_ITERATIONS >= 600_000)
    }

    @Test fun roundTripEncryptDecryptAndBufferZeroization() {
        val sampleJson = """{"schemaVersion":1,"accounts":[{"id":"a1","openingBalancePaise":150000}]}""".toByteArray(StandardCharsets.UTF_8)
        val encPass = "StrongPassphrase!2026".toCharArray()
        val envelope = EncryptedBackupCrypto.encrypt(sampleJson, encPass, iterations = testIterations)

        // Caller passphrase must be zeroized after encrypt
        assertTrue(encPass.all { it == '\u0000' })

        val decPass = "StrongPassphrase!2026".toCharArray()
        val res = EncryptedBackupCrypto.decrypt(envelope, decPass)
        assertTrue(decPass.all { it == '\u0000' })
        assertTrue(res is EncryptedBackupCrypto.CryptoResult.Ok)
        assertArrayEquals(sampleJson, (res as EncryptedBackupCrypto.CryptoResult.Ok).value)
    }

    @Test fun wrongPassphraseRejected() {
        val payload = """{"schemaVersion":1}""".toByteArray(StandardCharsets.UTF_8)
        val envelope = EncryptedBackupCrypto.encrypt(payload, "CorrectPass".toCharArray(), iterations = testIterations)
        val res = EncryptedBackupCrypto.decrypt(envelope, "WrongPass".toCharArray())
        assertTrue(res is EncryptedBackupCrypto.CryptoResult.Err)
        assertEquals(
            EncryptedBackupCrypto.FailureReason.AUTHENTICATION_FAILED,
            (res as EncryptedBackupCrypto.CryptoResult.Err).reason,
        )
    }

    @Test fun aadHeaderTamperSchemaVersionRejected() {
        val payload = """{"schemaVersion":1}""".toByteArray(StandardCharsets.UTF_8)
        val envelope = EncryptedBackupCrypto.encrypt(payload, "Pass123!".toCharArray(), iterations = testIterations)
        val headerLen = ByteBuffer.wrap(envelope, 4, 4).int
        val headerJson = String(envelope, 8, headerLen, StandardCharsets.UTF_8)
        val tamperedHeader = headerJson.replace(""""schemaVersion":1""", """"schemaVersion":2""")
            .toByteArray(StandardCharsets.UTF_8)
        val tampered = envelope.copyOf()
        System.arraycopy(tamperedHeader, 0, tampered, 8, headerLen)
        val res = EncryptedBackupCrypto.decrypt(tampered, "Pass123!".toCharArray())
        assertTrue(res is EncryptedBackupCrypto.CryptoResult.Err)
        assertEquals(
            EncryptedBackupCrypto.FailureReason.AUTHENTICATION_FAILED,
            (res as EncryptedBackupCrypto.CryptoResult.Err).reason,
        )
    }

    @Test fun aadHeaderTamperKdfParamsAndFormatVersionRejected() {
        val payload = """{"schemaVersion":1}""".toByteArray(StandardCharsets.UTF_8)
        val envelope = EncryptedBackupCrypto.encrypt(payload, "Pass123!".toCharArray(), iterations = testIterations)
        val headerLen = ByteBuffer.wrap(envelope, 4, 4).int
        val headerJson = String(envelope, 8, headerLen, StandardCharsets.UTF_8)

        // Tamper formatVersion (same length 1 -> 2)
        val tamperedFmt = envelope.copyOf()
        val fmtBytes = headerJson.replace(""""formatVersion":1""", """"formatVersion":2""").toByteArray(StandardCharsets.UTF_8)
        System.arraycopy(fmtBytes, 0, tamperedFmt, 8, headerLen)
        assertTrue(EncryptedBackupCrypto.decrypt(tamperedFmt, "Pass123!".toCharArray()) is EncryptedBackupCrypto.CryptoResult.Err)

        // Tamper kdfParams (same length: 10000 -> 10001)
        val tamperedKdf = envelope.copyOf()
        val kdfBytes = headerJson.replace("iterations=10000", "iterations=10001").toByteArray(StandardCharsets.UTF_8)
        System.arraycopy(kdfBytes, 0, tamperedKdf, 8, headerLen)
        assertTrue(EncryptedBackupCrypto.decrypt(tamperedKdf, "Pass123!".toCharArray()) is EncryptedBackupCrypto.CryptoResult.Err)
    }

    @Test fun ciphertextTamperRejected() {
        val payload = """{"schemaVersion":1,"secret":"42"}""".toByteArray(StandardCharsets.UTF_8)
        val envelope = EncryptedBackupCrypto.encrypt(payload, "Pass123!".toCharArray(), iterations = testIterations)
        val tampered = envelope.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
        val res = EncryptedBackupCrypto.decrypt(tampered, "Pass123!".toCharArray())
        assertTrue(res is EncryptedBackupCrypto.CryptoResult.Err)
        assertEquals(
            EncryptedBackupCrypto.FailureReason.AUTHENTICATION_FAILED,
            (res as EncryptedBackupCrypto.CryptoResult.Err).reason,
        )
    }
}

