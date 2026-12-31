package com.paisapilot.sms.core

import com.paisapilot.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * JVM test suite covering all 16 Appendix B cases (`R&D/08-APPENDICES.md`)
 * plus a ReDoS timing benchmark (10,000 alerts < 2,000 ms).
 */
class BankSmsParserTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val now = Instant.parse("2026-12-28T10:00:00Z")

    private fun parse(body: String, sender: String = "VM-HDFCBK", providerId: String? = null): ParsedBankSms? =
        BankSmsParser.parse(RawSmsInput(sender, body, now, providerId), ist)

    @Test fun case01_swiggyUpiDebit() {
        val r = parse("Your A/c XX1234 is debited by Rs. 450.00 at SWIGGY via UPI")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(TransactionDirection.OUTFLOW, r.direction)
        assertEquals(45_000L, r.amountPaise)
        assertEquals("UPI", r.paymentRail)
        assertEquals("FOOD", r.category)
        assertEquals("SWIGGY", r.merchant)
        assertEquals("1234", r.accountHint)
    }

    @Test fun case02_cardSpendWithCommaAndDecimal() {
        val r = parse("INR 1,250.50 spent on Card ending 9876 at ZOMATO on 28-12-26")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(125_050L, r.amountPaise)
        assertEquals("9876", r.accountHint)
        assertEquals("ZOMATO", r.merchant)
    }

    @Test fun case03_neftCredit() {
        val r = parse("Rs 25000.00 credited to A/c *4321 by NEFT")!!
        assertEquals(TransactionType.INCOME, r.type)
        assertEquals(TransactionDirection.INFLOW, r.direction)
        assertEquals(2_500_000L, r.amountPaise)
        assertEquals("NEFT", r.paymentRail)
        assertEquals("4321", r.accountHint)
    }

    @Test fun case04_rupeeSymbolNoDecimalsUtilities() {
        val r = parse("₹999 debited from A/c XX0012 towards AIRTEL broadband")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(99_900L, r.amountPaise)
        assertEquals("UTILITIES", r.category)
        assertEquals("0012", r.accountHint)
    }

    @Test fun case05_atmWithdrawal() {
        val r = parse("Rs. 2,000.00 withdrawn from ATM A/c XX5678")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(200_000L, r.amountPaise)
        assertEquals("ATM", r.paymentRail)
        assertEquals("CASH_WITHDRAWAL", r.category)
    }

    @Test fun case06_rentWordBoundaryMatches() {
        val r = parse("Rs. 15,000.00 paid to LANDLORD towards house rent via IMPS")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(1_500_000L, r.amountPaise)
        assertEquals("RENT", r.category)
        assertEquals("IMPS", r.paymentRail)
        assertEquals("LANDLORD", r.merchant)
    }

    @Test fun case07_differentDoesNotMatchRent() {
        val r = parse("Rs. 800.00 debited for different services at STORE")!!
        assertEquals(80_000L, r.amountPaise)
        assertEquals("OTHER", r.category)
    }

    @Test fun case08_refundReducesSpending() {
        val r = parse("Rs. 300.00 refunded to your A/c XX1234 from AMAZON")!!
        assertEquals(TransactionType.REFUND, r.type)
        assertEquals(TransactionDirection.INFLOW, r.direction)
        assertEquals(30_000L, r.amountPaise)
    }

    @Test fun case09_otpRejected() {
        assertNull(parse("Your OTP is 123456. Do not share it."))
    }

    @Test fun case10_balanceOnlyRejected() {
        assertNull(parse("Rs. 100.00 available balance in A/c XX1234"))
    }

    @Test fun case11_promoRejected() {
        assertNull(parse("Get instant loan offer of Rs. 5,00,000! Zero processing fee."))
    }

    @Test fun case12_reversalCandidateForReview() {
        val r = parse("Rs. 500.00 reversed to A/c XX1234")!!
        assertEquals(TransactionType.REVERSAL, r.type)
        assertEquals(TransactionDirection.INFLOW, r.direction)
        assertEquals(50_000L, r.amountPaise)
        assertTrue(r.confidence < 0.9)
    }

    @Test fun case13_zeroAmountRejected() {
        assertNull(parse("INR 0.00 debited from A/c XX1234"))
    }

    @Test fun case14_oversizedBodyRejectedBeforeRegex() {
        val huge = "Rs. 500.00 debited " + "a".repeat(2_000)
        assertTrue(huge.length > BankSmsParser.MAX_BODY_LENGTH)
        assertNull(parse(huge))
    }

    @Test fun case15_personalMobileSenderFlaggedLowConfidence() {
        val r = parse("Rs. 500.00 debited from A/c XX1234", sender = "+919876543210")!!
        assertTrue("Expected low confidence for personal mobile sender", r.confidence <= 0.5)
    }

    @Test fun case16_canonicalFallbackHashMatches() {
        val a = BankSmsParser.parse(RawSmsInput("+91 98765", "Debited\r\nRs  100.00   caf\u00e9 ", now), ist)!!
        val b = BankSmsParser.parse(RawSmsInput("+9198765", "Debited\nRs 100.00 cafe\u0301", now), ist)!!
        assertEquals(a.sourceMessageId, b.sourceMessageId)
        assertTrue(a.sourceMessageId.startsWith("sms-fb:"))
    }

    @Test fun case17_kotakUpiSentToPayeeWithDoubleSpace() {
        val body = "Sent Rs.1190.00 from XX1234 to PAYEE_NAME  R on 30-Dec-26. UPI ref no. 600000000001. Not you? Tap https://kotk.in/KOTAKD/xxxxxx to report -Kotak"
        val r = parse(body, sender = "JM-KOTAKD-S")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(TransactionDirection.OUTFLOW, r.direction)
        assertEquals(119_000L, r.amountPaise)
        assertEquals("UPI", r.paymentRail)
        assertEquals("1234", r.accountHint)
        assertEquals("PAYEE_NAME  R", r.merchant)
    }

    @Test fun case18_kotakUpiSentToAmazonIndia() {
        val body = "Sent Rs.1140.00 from XX1234 to Amazon India on 30-Dec-26. UPI ref no. 600000000002. Not you? Tap https://kotk.in/KOTAKD/xxxxxx to report -Kotak"
        val r = parse(body, sender = "JM-KOTAKD-S")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(TransactionDirection.OUTFLOW, r.direction)
        assertEquals(114_000L, r.amountPaise)
        assertEquals("UPI", r.paymentRail)
        assertEquals("1234", r.accountHint)
        assertEquals("Amazon India", r.merchant)
    }

    @Test fun case19_otpContainingSentRejected() {
        assertNull(parse("Your OTP 123456 was sent for Rs. 500.00 txn on XX1234"))
    }

    @Test fun case20_promoContainingSentRejected() {
        assertNull(parse("We have sent you an instant loan offer of Rs. 2,00,000"))
    }

    @Test fun case21_inflowRefundCapitalizedAccountNotCapturedAsMerchant() {
        val r = parse("Rs. 300.00 refunded to A/c XX1234 from AMAZON")!!
        assertEquals(TransactionType.REFUND, r.type)
        assertEquals(TransactionDirection.INFLOW, r.direction)
        assertEquals(30_000L, r.amountPaise)
        assertEquals("1234", r.accountHint)
        assertEquals("AMAZON", r.merchant)
    }

    @Test fun case22_bareAccountHintMultiXMask() {
        val r = parse("Sent Rs.450.00 from XXXX5678 to SWIGGY on 30-Dec-26. UPI ref no. 600000000003.", sender = "JM-KOTAKD-S")!!
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(TransactionDirection.OUTFLOW, r.direction)
        assertEquals(45_000L, r.amountPaise)
        assertEquals("5678", r.accountHint)
        assertEquals("SWIGGY", r.merchant)
    }

    @Test fun case23_traiDltServiceHeaderNormalConfidence() {
        val s = parse("Sent Rs.450.00 from XX1234 to SWIGGY on 30-Dec-26. UPI ref no. 1.", sender = "JM-KOTAKD-S")!!
        val t = parse("Your A/c XX1234 is debited by Rs. 450.00 at SWIGGY via UPI", sender = "VM-HDFCBK-T")!!
        assertTrue("Expected institutional confidence for -S, got ${s.confidence}", s.confidence >= 0.9)
        assertTrue("Expected institutional confidence for -T, got ${t.confidence}", t.confidence >= 0.9)
    }

    @Test fun case24_traiDltPromotionalSuffixRejectedOrPenalized() {
        val r = parse("Rs. 500.00 credited to A/c XX1234 for festive cashback", sender = "JM-KOTAKD-P")
        assertTrue("Expected promotional -P header to be rejected or low confidence (got ${r?.confidence})", r == null || r.confidence <= 0.5)
    }

    @Test fun redosBenchmark10000AlertsUnder2Seconds() {
        val sample = "Your A/c XX1234 is debited by Rs. 450.00 at SWIGGY via UPI on 28-12-26"
        val startNanos = System.nanoTime()
        var parsedCount = 0
        repeat(10_000) {
            if (parse(sample, providerId = "p-$it") != null) parsedCount++
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        assertEquals(10_000, parsedCount)
        assertTrue("Expected < 2000ms for 10,000 alerts, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }
}

