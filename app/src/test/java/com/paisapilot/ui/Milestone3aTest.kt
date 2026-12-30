package com.paisapilot.ui

import androidx.biometric.BiometricManager
import com.paisapilot.domain.*
import com.paisapilot.ui.format.UiFormatters
import com.paisapilot.ui.format.UiFormatters.toUiBanner
import com.paisapilot.ui.format.UiFormatters.toUserMessage
import com.paisapilot.ui.format.WarningSeverity
import com.paisapilot.ui.security.BiometricAuthHelper
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * JVM tests for Milestone 3A:
 * - `BigDecimal` INR formatting & typographic minus (`DEF-013`)
 * - TalkBack currency descriptions
 * - Exhaustive `DomainError` & all 7 `DomainWarning` UI mappers (`DEF-012`)
 * - `BiometricManager.canAuthenticate` no-lock-screen fallback logic
 * - `dayTick` rollover in `financialZoneId`
 */
class Milestone3aTest {

    @Test fun bigDecimalInrFormattingAndParsing() {
        assertEquals("₹1,500.00", UiFormatters.formatInr(150_000L))
        assertEquals("\u2212₹1,250.50", UiFormatters.formatInr(-125_050L))
        assertEquals("+₹500.00", UiFormatters.formatInr(50_000L, showPlus = true))
        assertEquals(150_050L, UiFormatters.parseRupeesToPaise("1,500.50"))
        assertEquals(99_900L, UiFormatters.parseRupeesToPaise("999"))
        assertNull(UiFormatters.parseRupeesToPaise("abc"))
        assertNull(UiFormatters.parseRupeesToPaise("10.123"))
    }

    @Test fun talkBackCurrencyContentDescription() {
        assertEquals("Balance: Debit 1,500 rupees", UiFormatters.formatCurrencyContentDescription(-150_000L, "Balance"))
        assertEquals("1,500 rupees and 50 paise", UiFormatters.formatCurrencyContentDescription(150_050L))
    }

    @Test fun allSevenDomainWarningsMapToBanners() {
        val now = Instant.parse("2026-12-30T10:00:00Z")
        val warnings = listOf(
            DomainWarning.ReconciliationDriftWarning("a1", -500_00L, now),
            DomainWarning.ReserveBreachedWarning("a1", 1000_00L, 5000_00L),
            DomainWarning.NegativeCashWalletImportWarning("a1", "t1", -200_00L),
            DomainWarning.TransferPendingReviewWarning("tg1", TransferStatus.REVIEW_REQUIRED),
            DomainWarning.UnassignedAccountCompletenessNotice(3),
            DomainWarning.ArchivedAccountSmsFallbackWarning("t2", "a2"),
            DomainWarning.VoidedLinksAfterEmiUndoNotice("p1", 2),
        )
        val banners = warnings.map { it.toUiBanner() }
        assertEquals(7, banners.size)
        assertEquals(WarningSeverity.CRITICAL, banners[1].severity)
        assertTrue(banners.all { it.title.isNotBlank() && it.message.isNotBlank() })
    }

    @Test fun representativeDomainErrorsMapToNonBlankMessages() {
        val errors: List<DomainError> = listOf(
            DomainError.ProfileNotInitialized,
            DomainError.DuplicateActiveEmergencyFund(),
            DomainError.AllocationSelectionRequired("t1", 300_00L, listOf("l1", "l2")),
            DomainError.InvalidEmiAmountMismatch(1000_00L, 1200_00L),
            DomainError.StartDateBeforeLastOccurrence(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1)),
            DomainError.AccountArchivalBlocked("a1", listOf("balance != 0")),
        )
        assertTrue(errors.all { it.toUserMessage().isNotBlank() })
    }

    @Test fun biometricCanAuthenticateFallbackLogic() {
        assertTrue(BiometricAuthHelper.isAuthStatusUsable(BiometricManager.BIOMETRIC_SUCCESS))
        assertFalse(BiometricAuthHelper.isAuthStatusUsable(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED))
        assertFalse(BiometricAuthHelper.isAuthStatusUsable(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE))
        assertFalse(BiometricAuthHelper.isAuthStatusUsable(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE))
    }

    @Test fun dayTickRolloverUsesFinancialZoneId() {
        val ist = ZoneId.of("Asia/Kolkata")
        val before = FixedTimeProvider(Instant.parse("2026-12-31T18:29:59Z"))
        val after = FixedTimeProvider(Instant.parse("2026-12-31T18:30:01Z"))
        assertEquals(LocalDate.of(2026, 12, 31), before.todayIn(ist))
        assertEquals(LocalDate.of(2027, 1, 1), after.todayIn(ist))
    }
}

