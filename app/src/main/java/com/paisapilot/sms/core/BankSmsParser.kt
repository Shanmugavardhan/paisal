package com.paisapilot.sms.core

import com.paisapilot.domain.*
import java.time.ZoneId

/**
 * Pure-Kotlin Indian bank SMS parser (`10-SYSTEM-ARCHITECTURE.md` §7, `R&D/08-APPENDICES.md` Appendix B).
 *
 * - Hard **2,000-character body cap** enforced BEFORE any regex evaluation (`T-5`).
 * - Word-boundary `\brent\b` avoids matching `"different"` (`DEF-006`).
 * - Merchant extraction stops at `\bvia\b`, `\bon\b`, `\bref\b`, `\bavl\b`.
 * - Classifies `REFUND` (`INFLOW`, reduces Spending) and `REVERSAL` candidates (`INFLOW`, needs link).
 * - Flags personal 10-digit mobile senders as low confidence (`T-5`, `DEF-009`).
 * - Never persists or logs raw SMS bodies (`ADR-003`).
 */
object BankSmsParser {
    const val MAX_BODY_LENGTH = 2_000

    private val OTP_PATTERN = Regex("\\b(otp|one[\\s-]?time[\\s-]?password|verification\\s+code|cvv|do\\s+not\\s+share)\\b", RegexOption.IGNORE_CASE)
    private val PROMO_PATTERN = Regex("\\b(loan\\s+offer|pre[\\s-]?approved|instant\\s+loan|apply\\s+now|zero\\s+processing\\s+fee|get\\s+up\\s+to)\\b", RegexOption.IGNORE_CASE)
    private val BALANCE_ONLY_PATTERN = Regex("\\b(available\\s+balance|avl\\s*bal|current\\s+bal)\\b", RegexOption.IGNORE_CASE)

    private val AMOUNT_PATTERN = Regex(
        "(?:rs\\.?|inr|₹)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)",
        RegexOption.IGNORE_CASE,
    )
    private val DEBIT_PATTERN = Regex("\\b(debited|spent|paid|withdrawn|purchase|charged|sent)\\b", RegexOption.IGNORE_CASE)
    private val CREDIT_PATTERN = Regex("\\b(credited|received|deposited)\\b", RegexOption.IGNORE_CASE)
    private val REFUND_PATTERN = Regex("\\b(refunded|refund)\\b", RegexOption.IGNORE_CASE)
    private val REVERSAL_PATTERN = Regex("\\b(reversed|reversal)\\b", RegexOption.IGNORE_CASE)

    private val ACCOUNT_HINT_PATTERN = Regex(
        "(?:a/c|ac|acct|account|card)\\s*(?:ending\\s*(?:with|in)?\\s*|no\\.?\\s*|xx|\\*)?([0-9]{4})",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_ACCOUNT_HINT_PATTERN = Regex(
        "\\bfrom\\s+(?:x{2,}|\\*+)([0-9]{4})\\b",
        RegexOption.IGNORE_CASE,
    )
    private val MERCHANT_PRIMARY_PATTERN = Regex(
        "(?:\\bat\\b|\\btowards\\b|\\bto\\b)\\s+([A-Za-z0-9][A-Za-z0-9 &._'-]{1,40})",
        RegexOption.IGNORE_CASE,
    )
    private val MERCHANT_INFLOW_PATTERN = Regex(
        "(?:\\bfrom\\b|\\bby\\b|\\bat\\b)\\s+([A-Za-z0-9][A-Za-z0-9 &._'-]{1,40})",
        RegexOption.IGNORE_CASE,
    )
    private val MERCHANT_FROM_PATTERN = Regex(
        "\\bfrom\\b\\s+([A-Za-z0-9][A-Za-z0-9 &._'-]{1,40})",
        RegexOption.IGNORE_CASE,
    )
    private val MERCHANT_STOP_TOKEN = Regex("\\s+(?:via|on|ref|avl|towards|for)\\b", RegexOption.IGNORE_CASE)
    private val MASKED_ACCOUNT_TOKEN = Regex("^(?:x{2,}|\\*+)[0-9]{4}$", RegexOption.IGNORE_CASE)
    private val DLT_PROMO_SUFFIX = Regex("-[Pp]$")

    private val PERSONAL_MOBILE_SENDER = Regex("^\\+?91[0-9]{10}$|^[6-9][0-9]{9}$")

    // Category word-boundary rules
    private val RENT_PATTERN = Regex("\\brent\\b", RegexOption.IGNORE_CASE)
    private val FOOD_PATTERN = Regex("\\b(swiggy|zomato|restaurant|cafe|food|blinkit|zepto)\\b", RegexOption.IGNORE_CASE)
    private val UTILITIES_PATTERN = Regex("\\b(airtel|jio|vi|broadband|electricity|water|gas|bill|recharge)\\b", RegexOption.IGNORE_CASE)
    private val ATM_PATTERN = Regex("\\b(atm|withdrawn|cash\\s+withdrawal)\\b", RegexOption.IGNORE_CASE)

    // Rail patterns
    private val UPI_PATTERN = Regex("\\bupi\\b", RegexOption.IGNORE_CASE)
    private val NEFT_PATTERN = Regex("\\bneft\\b", RegexOption.IGNORE_CASE)
    private val IMPS_PATTERN = Regex("\\bimps\\b", RegexOption.IGNORE_CASE)
    private val RTGS_PATTERN = Regex("\\brtgs\\b", RegexOption.IGNORE_CASE)

    /** Returns `null` for non-transactional, OTP, promo, balance-only, zero-amount, or oversized (>2,000 char) SMS. */
    fun parse(input: RawSmsInput, defaultZoneId: ZoneId): ParsedBankSms? {
        // Hard 2,000-character body cap BEFORE regex evaluation (T-5 / ReDoS protection)
        if (input.body.length > MAX_BODY_LENGTH) return null
        val body = input.body.trim()
        if (body.isEmpty()) return null

        // Reject OTP & promotional noise
        if (OTP_PATTERN.containsMatchIn(body)) return null
        if (PROMO_PATTERN.containsMatchIn(body)) return null

        val isRefund = REFUND_PATTERN.containsMatchIn(body)
        val isReversal = REVERSAL_PATTERN.containsMatchIn(body)
        val isDebit = DEBIT_PATTERN.containsMatchIn(body)
        val isCredit = CREDIT_PATTERN.containsMatchIn(body)

        // Reject balance-only messages with no transaction verb
        if (!isRefund && !isReversal && !isDebit && !isCredit) {
            if (BALANCE_ONLY_PATTERN.containsMatchIn(body)) return null
            return null
        }

        val amountPaise = extractAmountPaise(body) ?: return null
        if (amountPaise <= 0L) return null

        val (type, direction) = when {
            isReversal -> TransactionType.REVERSAL to TransactionDirection.INFLOW
            isRefund -> TransactionType.REFUND to TransactionDirection.INFLOW
            isDebit && !isCredit -> TransactionType.EXPENSE to TransactionDirection.OUTFLOW
            isCredit && !isDebit -> TransactionType.INCOME to TransactionDirection.INFLOW
            else -> TransactionType.EXPENSE to TransactionDirection.OUTFLOW
        }

        val hint = ACCOUNT_HINT_PATTERN.find(body)?.groupValues?.getOrNull(1)
            ?: BARE_ACCOUNT_HINT_PATTERN.find(body)?.groupValues?.getOrNull(1)
        val rail = extractRail(body)
        val merchant = extractMerchant(body, direction)
        val category = classifyCategory(body, merchant, rail)
        val confidence = scoreConfidence(input.sender, isReversal)

        val sourceMessageId = input.providerMessageId?.takeIf { it.isNotBlank() }
            ?: CanonicalSmsId.fallbackId(input.sender, input.receivedAt, input.body)

        return ParsedBankSms(
            sourceMessageId = sourceMessageId,
            type = type,
            direction = direction,
            amountPaise = amountPaise,
            currencyCode = "INR",
            category = category,
            merchant = merchant,
            paymentRail = rail,
            accountHint = hint,
            occurredAt = input.receivedAt,
            occurredZoneId = defaultZoneId,
            confidence = confidence,
        )
    }

    private fun extractAmountPaise(body: String): Long? {
        val raw = AMOUNT_PATTERN.find(body)?.groupValues?.getOrNull(1) ?: return null
        val cleaned = raw.replace(",", "")
        val parts = cleaned.split('.')
        val rupees = parts[0].toLongOrNull() ?: return null
        val paise = when (parts.size) {
            1 -> 0L
            2 -> parts[1].padEnd(2, '0').take(2).toLongOrNull() ?: return null
            else -> return null
        }
        return try {
            Math.addExact(Math.multiplyExact(rupees, 100L), paise)
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun extractRail(body: String): String? = when {
        ATM_PATTERN.containsMatchIn(body) -> "ATM"
        UPI_PATTERN.containsMatchIn(body) -> "UPI"
        NEFT_PATTERN.containsMatchIn(body) -> "NEFT"
        IMPS_PATTERN.containsMatchIn(body) -> "IMPS"
        RTGS_PATTERN.containsMatchIn(body) -> "RTGS"
        else -> null
    }

    private fun extractMerchant(body: String, direction: TransactionDirection): String? {
        val candidates = if (direction == TransactionDirection.INFLOW) {
            sequenceOf(
                MERCHANT_INFLOW_PATTERN.findAll(body).map { it.groupValues[1] },
                MERCHANT_PRIMARY_PATTERN.findAll(body).map { it.groupValues[1] },
            ).flatten()
        } else {
            sequenceOf(
                MERCHANT_PRIMARY_PATTERN.findAll(body).map { it.groupValues[1] },
                MERCHANT_FROM_PATTERN.findAll(body).map { it.groupValues[1] },
            ).flatten()
        }
        for (raw in candidates) {
            val stopped = MERCHANT_STOP_TOKEN.split(raw, limit = 2).first().trim()
            if (stopped.isNotEmpty() &&
                !stopped.startsWith("A/c", ignoreCase = true) &&
                !stopped.startsWith("Account", ignoreCase = true) &&
                !stopped.startsWith("your", ignoreCase = true) &&
                !stopped.equals("report", ignoreCase = true) &&
                !stopped.matches(MASKED_ACCOUNT_TOKEN)
            ) {
                return stopped
            }
        }
        return null
    }

    private fun classifyCategory(body: String, merchant: String?, rail: String?): String {
        if (rail == "ATM") return "CASH_WITHDRAWAL"
        val haystack = "${merchant.orEmpty()} $body"
        return when {
            RENT_PATTERN.containsMatchIn(haystack) -> "RENT"
            FOOD_PATTERN.containsMatchIn(haystack) -> "FOOD"
            UTILITIES_PATTERN.containsMatchIn(haystack) -> "UTILITIES"
            else -> "OTHER"
        }
    }

    private fun scoreConfidence(sender: String, isReversal: Boolean): Double {
        val trimmedSender = sender.trim()
        val isPromoDlt = DLT_PROMO_SUFFIX.containsMatchIn(trimmedSender)
        val normalizedSender = CanonicalSmsId.canonicalSender(sender)
        val isPersonalMobile = PERSONAL_MOBILE_SENDER.matches(normalizedSender)
        return when {
            isPersonalMobile || isPromoDlt -> 0.4
            isReversal -> 0.7
            else -> 0.95
        }
    }
}

