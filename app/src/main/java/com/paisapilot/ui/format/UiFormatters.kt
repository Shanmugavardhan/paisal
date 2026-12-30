package com.paisapilot.ui.format

import com.paisapilot.domain.DomainError
import com.paisapilot.domain.DomainWarning
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

enum class WarningSeverity { CRITICAL, WARNING, INFO }

data class UiWarningBanner(
    val severity: WarningSeverity,
    val title: String,
    val message: String,
)

/**
 * Deterministic INR formatting (`BigDecimal.valueOf(paise, 2)` + `Locale("en", "IN")`, `DEF-013`),
 * TalkBack descriptions, and exhaustive `DomainError`/`DomainWarning` UI mappers (`DEF-012`).
 */
object UiFormatters {
    private const val TYPOGRAPHIC_MINUS = "\u2212"
    private val IN_LOCALE = Locale("en", "IN")

    fun formatInr(paise: Long, showPlus: Boolean = false): String {
        val absPaise = if (paise == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(paise)
        val rupees = BigDecimal.valueOf(absPaise, 2)
        val nf = NumberFormat.getNumberInstance(IN_LOCALE).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
            isGroupingUsed = true
        }
        val formatted = nf.format(rupees)
        return when {
            paise < 0L -> "$TYPOGRAPHIC_MINUS\u20B9$formatted"
            showPlus && paise > 0L -> "+\u20B9$formatted"
            else -> "\u20B9$formatted"
        }
    }

    /** TalkBack-friendly currency description (e.g., `"Debit 1,500 rupees"`). */
    fun formatCurrencyContentDescription(paise: Long, label: String? = null): String {
        val absPaise = if (paise == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(paise)
        val rupees = BigDecimal.valueOf(absPaise, 2)
        val whole = rupees.toBigInteger()
        val frac = absPaise % 100L
        val nf = NumberFormat.getIntegerInstance(IN_LOCALE).apply { isGroupingUsed = true }
        val amountText = if (frac == 0L) {
            "${nf.format(whole)} rupees"
        } else {
            "${nf.format(whole)} rupees and $frac paise"
        }
        val signWord = if (paise < 0L) "Debit " else ""
        return if (label.isNullOrBlank()) "$signWord$amountText" else "$label: $signWord$amountText"
    }

    /** Parses decimal rupee text input (`KeyboardType.Decimal`) strictly into paise. */
    fun parseRupeesToPaise(input: String): Long? {
        val cleaned = input.trim().replace(",", "").removePrefix("\u20B9").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned).setScale(2, RoundingMode.UNNECESSARY)
            bd.movePointRight(2).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    /** Exhaustive user-friendly mapping for every `DomainError` subtype (`DEF-012`). */
    fun DomainError.toUserMessage(): String = when (this) {
        is DomainError.EntityNotFound -> "Item not found (${this.entity}). Please refresh and try again."
        DomainError.ProfileNotInitialized -> "Complete onboarding to set your timezone and first account."
        is DomainError.InvalidAmount -> this.message
        is DomainError.ArithmeticOverflow -> "Amount is too large to calculate safely."
        is DomainError.CurrencyMismatch -> "Currency mismatch: expected ${this.expected}, got ${this.actual}."
        is DomainError.NegativeCashWalletBalance -> "This manual outflow would make a Cash/Wallet account negative."
        is DomainError.AccountArchived -> "This account is archived and cannot accept new manual entries."
        is DomainError.AccountArchivalBlocked -> "Cannot archive account: ${this.reasons.joinToString(", ")}."
        is DomainError.InvalidOpeningCutoff -> this.message
        is DomainError.ConfirmationBeforeCutoff -> "Confirmation time cannot be earlier than the account's opening cutoff."
        is DomainError.BalanceUnavailableBeforeCutoff -> "Historical balance is unavailable before the account's opening cutoff."
        is DomainError.InvalidAnchor -> this.message
        is DomainError.InvalidEffectiveInterval -> "End date (${this.end}) must be after start date (${this.from})."
        is DomainError.TargetBelowPreservedFloor -> "Cannot reduce below ${this.preservedFloor} preserved unsettled installments."
        is DomainError.FrequencyChangeRequiresPositiveTarget -> "Changing frequency requires at least 1 remaining installment."
        is DomainError.InvalidFrequencyChangeToZero -> "Cannot change frequency while reducing remaining installments to 0."
        is DomainError.InvalidParameterCombination -> this.message
        is DomainError.SettledOnceLiabilityCannotExtend -> "A settled one-off liability cannot be extended as one-off again."
        is DomainError.OnceLiabilityMustHaveSingleInstallment -> "A one-off liability must have exactly 1 installment."
        is DomainError.InterleavedRetainedOccurrence -> "Cannot edit schedule while a retained installment (${this.retainedDueDate}) sits after ${this.minReplacedDueDate}."
        is DomainError.OccurrenceDateCollision -> "An active occurrence already exists on ${this.dueDate}."
        is DomainError.StartDateBeforeLastOccurrence -> "New start date (${this.newStartDate}) must be after ${this.boundaryDate}."
        is DomainError.QuotaOutOfInterval -> "Scheduled date (${this.dueDate}) falls outside the active plan interval."
        is DomainError.LiabilityArchivalBlocked -> "Settle or remove all ${this.unsettledCount} unsettled installment(s) before archiving."
        is DomainError.CardEmiMustBeMonthly -> "Credit-card EMIs must use monthly frequency."
        is DomainError.InvalidTypeDirection -> this.message
        is DomainError.InvalidTransferGroup -> this.message
        is DomainError.InvalidCorrectionGroup -> this.message
        is DomainError.TransferReversalRequiresPairedCorrection -> "Reverse this transfer using a paired transfer correction."
        is DomainError.AdjustmentReversalProhibited -> "Adjustments cannot be reversed directly; post an offsetting adjustment."
        is DomainError.RefundReversalCapExceeded -> this.message
        is DomainError.DeletionBlockedByReferences -> this.message
        is DomainError.DuplicateSourceMessageId -> "This message was already imported."
        is DomainError.EmiAccountMismatch -> this.message
        is DomainError.PartialEmiConversionNotSupported -> "Only full-purchase EMI conversion is supported in Core v1."
        is DomainError.AlreadyConvertedToEmi -> "This purchase is already converted to an EMI."
        is DomainError.DuplicateConversionOffset -> "An EMI conversion offset already exists for this purchase."
        is DomainError.InvalidEmiReference -> this.message
        is DomainError.InvalidEmiAmountMismatch -> "EMI charge (${formatInr(this.actualPaise)}) must equal installment (${formatInr(this.installmentPaise)})."
        is DomainError.InvalidReconciliationSource -> this.message
        is DomainError.IncompatibleReconciliationMatch -> this.message
        is DomainError.AllocationCapExceeded -> this.message
        is DomainError.AllocationSelectionRequired -> "Select which linked occurrence(s) to reduce by ${formatInr(this.excessPaise)}."
        is DomainError.InvalidLinkStateTransition -> this.message
        is DomainError.OccurrenceNotReconcilable -> this.message
        is DomainError.DuplicateActiveEmergencyFund -> "Only one active Emergency Fund goal is allowed."
        is DomainError.AllocationExceedsBalance -> "Allocation (${formatInr(this.requiredPaise)}) exceeds available balance (${formatInr(this.availablePaise)})."
        is DomainError.MissingExternalAttestation -> "Confirm the external balance attestation before saving."
    }

    /** Actionable UI banner mapping for all 7 `DomainWarning` types. */
    fun DomainWarning.toUiBanner(): UiWarningBanner = when (this) {
        is DomainWarning.ReconciliationDriftWarning -> UiWarningBanner(
            severity = WarningSeverity.WARNING,
            title = "Balance Drift Detected",
            message = "Confirmed balance differs from ledger by ${formatInr(this.driftPaise, showPlus = true)}.",
        )
        is DomainWarning.ReserveBreachedWarning -> UiWarningBanner(
            severity = WarningSeverity.CRITICAL,
            title = "Emergency Reserve Breached",
            message = "Account balance (${formatInr(this.balancePaise)}) is below earmarked goal allocations (${formatInr(this.allocatedPaise)}).",
        )
        is DomainWarning.NegativeCashWalletImportWarning -> UiWarningBanner(
            severity = WarningSeverity.WARNING,
            title = "Negative Cash/Wallet Balance",
            message = "An imported alert pushed balance to ${formatInr(this.newBalancePaise)}. Review opening balance or entries.",
        )
        is DomainWarning.TransferPendingReviewWarning -> UiWarningBanner(
            severity = WarningSeverity.WARNING,
            title = "Transfer Pending Review",
            message = "Transfer group needs pairing or cancellation (${this.status.name}).",
        )
        is DomainWarning.UnassignedAccountCompletenessNotice -> UiWarningBanner(
            severity = WarningSeverity.INFO,
            title = "Unassigned Transactions",
            message = "${this.unassignedCount} imported transaction(s) are not yet assigned to an account.",
        )
        is DomainWarning.ArchivedAccountSmsFallbackWarning -> UiWarningBanner(
            severity = WarningSeverity.WARNING,
            title = "Matched Archived Account",
            message = "Delayed alert matched an archived account and stayed unassigned.",
        )
        is DomainWarning.VoidedLinksAfterEmiUndoNotice -> UiWarningBanner(
            severity = WarningSeverity.INFO,
            title = "Reconciliation Links Voided",
            message = "${this.voidedCount} previously voided link(s) remain voided after undoing EMI conversion.",
        )
    }
}

