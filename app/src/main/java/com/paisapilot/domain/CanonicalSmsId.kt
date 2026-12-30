package com.paisapilot.domain

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.time.Instant

/**
 * Canonical SMS fallback ID generator (`INV-15`, `DEF-DOM-167`):
 * `"sms-fb:" + SHA-256(UTF-8(canonicalSender + "\n" + utcEpochMillis + "\n" + canonicalBody))`
 *
 * - `canonicalSender`: trimmed uppercase alphanumeric keeping `+`
 * - `utcEpochMillis`: exact UTC epoch ms
 * - `canonicalBody`: Unicode NFC + LF line endings + collapsed horizontal whitespace + trimmed
 */
object CanonicalSmsId {
    private val NON_SENDER_CHARS = Regex("[^A-Z0-9+]")
    private val HORIZONTAL_WHITESPACE = Regex("[ \\t\\x0B\\f\\r]+")
    private val LINE_ENDINGS = Regex("\\r\\n|\\r")

    fun canonicalSender(rawSender: String): String =
        Normalizer.normalize(rawSender.trim(), Normalizer.Form.NFC)
            .uppercase()
            .replace(NON_SENDER_CHARS, "")

    fun canonicalBody(rawBody: String): String =
        Normalizer.normalize(rawBody, Normalizer.Form.NFC)
            .replace(LINE_ENDINGS, "\n")
            .split('\n')
            .joinToString("\n") { line -> line.replace(HORIZONTAL_WHITESPACE, " ").trim() }
            .trim()

    fun fallbackId(sender: String, occurredAt: Instant, body: String): String {
        val payload = "${canonicalSender(sender)}\n${occurredAt.toEpochMilli()}\n${canonicalBody(body)}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "sms-fb:$hex"
    }
}

