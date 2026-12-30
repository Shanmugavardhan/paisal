package com.paisapilot.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure Kotlin result wrapper returned by all fallible domain/application operations.
 * No raw exceptions cross the UseCase -> ViewModel boundary (`ADR-010`).
 */
sealed class DomainResult<out T> {
    data class Ok<T>(
        val value: T,
        val warnings: List<DomainWarning> = emptyList(),
    ) : DomainResult<T>()

    data class Err(val error: DomainError) : DomainResult<Nothing>()

    val isOk: Boolean get() = this is Ok
    val isErr: Boolean get() = this is Err

    fun getOrNull(): T? = (this as? Ok)?.value
    fun errorOrNull(): DomainError? = (this as? Err)?.error
    fun warningsOrEmpty(): List<DomainWarning> = (this as? Ok)?.warnings ?: emptyList()

    inline fun <R> map(transform: (T) -> R): DomainResult<R> = when (this) {
        is Ok -> Ok(transform(value), warnings)
        is Err -> this
    }

    inline fun <R> flatMap(transform: (T) -> DomainResult<R>): DomainResult<R> = when (this) {
        is Ok -> when (val next = transform(value)) {
            is Ok -> Ok(next.value, warnings + next.warnings)
            is Err -> next
        }
        is Err -> this
    }
}

/**
 * Exhaustive blocking domain error taxonomy (`10-SYSTEM-ARCHITECTURE.md` §4.1).
 */
sealed class DomainError(open val message: String) {
    // Lookup / Bootstrap
    data class EntityNotFound(val entity: String, val id: String) :
        DomainError("$entity not found: $id")

    data object ProfileNotInitialized :
        DomainError("UserProfile must be initialized before performing financial operations")

    // Monetary / Math
    data class InvalidAmount(override val message: String) : DomainError(message)
    data class ArithmeticOverflow(override val message: String) : DomainError(message)
    data class CurrencyMismatch(val expected: String, val actual: String) :
        DomainError("Currency mismatch: expected $expected, got $actual")

    data class NegativeCashWalletBalance(val accountId: String, val projectedPaise: Long) :
        DomainError("Manual outflow would make CASH/WALLET account $accountId negative ($projectedPaise)")

    // Account & Archival
    data class AccountArchived(val accountId: String) :
        DomainError("Account $accountId is archived and cannot accept new manual postings")

    data class AccountArchivalBlocked(val accountId: String, val reasons: List<String>) :
        DomainError("Cannot archive account $accountId: ${reasons.joinToString("; ")}")

    data class InvalidOpeningCutoff(override val message: String) : DomainError(message)
    data class ConfirmationBeforeCutoff(val confirmedAt: Instant, val cutoffAt: Instant) :
        DomainError("confirmedAt ($confirmedAt) must be >= openingBalanceCutoffAt ($cutoffAt)")

    data class BalanceUnavailableBeforeCutoff(val requestedAt: Instant, val cutoffAt: Instant) :
        DomainError("Historical balance unavailable before opening cutoff ($requestedAt < $cutoffAt)")

    // Schedule & Quota
    data class InvalidAnchor(override val message: String) : DomainError(message)
    data class InvalidEffectiveInterval(val from: LocalDate, val end: LocalDate) :
        DomainError("Effective interval invalid: end ($end) must be > from ($from)")

    data class TargetBelowPreservedFloor(val target: Int, val preservedFloor: Int) :
        DomainError("targetUnsettledCount ($target) is below preserved floor ($preservedFloor)")

    data class FrequencyChangeRequiresPositiveTarget(override val message: String = "Frequency change requires positive targetUnsettledCount") :
        DomainError(message)

    data class InvalidFrequencyChangeToZero(override val message: String = "Cannot change frequency when reducing unsettled count to 0") :
        DomainError(message)

    data class InvalidParameterCombination(override val message: String) : DomainError(message)
    data class SettledOnceLiabilityCannotExtend(val liabilityId: String) :
        DomainError("Settled ONCE liability $liabilityId cannot be extended with ONCE frequency")

    data class OnceLiabilityMustHaveSingleInstallment(val requested: Int) :
        DomainError("ONCE liability must have exactly 1 installment (got $requested)")

    data class InterleavedRetainedOccurrence(val minReplacedDueDate: LocalDate, val retainedDueDate: LocalDate) :
        DomainError("Retained occurrence on $retainedDueDate is after min replaced due date $minReplacedDueDate")

    data class OccurrenceDateCollision(val dueDate: LocalDate) :
        DomainError("Non-cancelled occurrence already exists on $dueDate")

    data class StartDateBeforeLastOccurrence(val newStartDate: LocalDate, val boundaryDate: LocalDate) :
        DomainError("newStartDate ($newStartDate) must be strictly after $boundaryDate")

    data class QuotaOutOfInterval(val dueDate: LocalDate, val from: LocalDate, val end: LocalDate?) :
        DomainError("Candidate occurrence dueDate ($dueDate) falls outside [$from, ${end ?: "∞"})")

    data class LiabilityArchivalBlocked(val liabilityId: String, val unsettledCount: Int) :
        DomainError("Cannot archive liability $liabilityId with $unsettledCount unsettled occurrence(s)")

    data class CardEmiMustBeMonthly(val frequency: RecurrenceFrequency) :
        DomainError("Card EMI liability must use MONTHLY frequency (got $frequency)")

    // Transfer & Reversal
    data class InvalidTypeDirection(override val message: String) : DomainError(message)
    data class InvalidTransferGroup(override val message: String) : DomainError(message)
    data class InvalidCorrectionGroup(override val message: String) : DomainError(message)
    data class TransferReversalRequiresPairedCorrection(val transferGroupId: String) :
        DomainError("Transfer $transferGroupId must be reversed using a paired correctionGroup")

    data class AdjustmentReversalProhibited(val adjustmentId: String) :
        DomainError("Direct REVERSAL of ADJUSTMENT $adjustmentId is prohibited")

    data class RefundReversalCapExceeded(override val message: String) : DomainError(message)
    data class DeletionBlockedByReferences(val transactionId: String, override val message: String) :
        DomainError(message)

    data class DuplicateSourceMessageId(val source: TransactionSource, val sourceMessageId: String) :
        DomainError("Duplicate ($source, $sourceMessageId)")

    // EMI Conversion
    data class EmiAccountMismatch(override val message: String) : DomainError(message)
    data class PartialEmiConversionNotSupported(val purchasePaise: Long, val conversionPaise: Long) :
        DomainError("Partial EMI conversion not supported: purchase=$purchasePaise, requested=$conversionPaise")

    data class AlreadyConvertedToEmi(val purchaseId: String) :
        DomainError("Purchase $purchaseId is already converted to EMI")

    data class DuplicateConversionOffset(val purchaseId: String) :
        DomainError("Offsetting ADJUSTMENT already exists for purchase $purchaseId")

    data class InvalidEmiReference(override val message: String) : DomainError(message)
    data class InvalidEmiAmountMismatch(val actualPaise: Long, val installmentPaise: Long) :
        DomainError("Card EMI charge amount ($actualPaise) must equal installmentPaise ($installmentPaise)")

    // Reconciliation
    data class InvalidReconciliationSource(override val message: String) : DomainError(message)
    data class IncompatibleReconciliationMatch(override val message: String) : DomainError(message)
    data class AllocationCapExceeded(override val message: String) : DomainError(message)
    data class AllocationSelectionRequired(
        val targetId: String,
        val excessPaise: Long,
        val candidateLinkIds: List<String>,
    ) : DomainError("Excess allocation of $excessPaise on $targetId requires explicit link selection")

    data class InvalidLinkStateTransition(override val message: String) : DomainError(message)
    data class OccurrenceNotReconcilable(override val message: String) : DomainError(message)

    // Goals
    data class DuplicateActiveEmergencyFund(override val message: String = "At most one active EMERGENCY_FUND goal is permitted") :
        DomainError(message)

    data class AllocationExceedsBalance(val accountId: String, val requiredPaise: Long, val availablePaise: Long) :
        DomainError("Allocation on $accountId ($requiredPaise) exceeds available balance ($availablePaise)")

    data class MissingExternalAttestation(val goalId: String) :
        DomainError("EXTERNAL_TRACKED allocation for goal $goalId requires externalAttestedAt")
}

/**
 * Non-blocking informational warnings (`10-SYSTEM-ARCHITECTURE.md` §4.2).
 */
sealed class DomainWarning {
    data class ReconciliationDriftWarning(
        val accountId: String,
        val driftPaise: Long,
        val confirmedAt: Instant,
    ) : DomainWarning()

    data class ReserveBreachedWarning(
        val accountId: String,
        val balancePaise: Long,
        val allocatedPaise: Long,
    ) : DomainWarning()

    data class NegativeCashWalletImportWarning(
        val accountId: String,
        val transactionId: String,
        val newBalancePaise: Long,
    ) : DomainWarning()

    data class TransferPendingReviewWarning(
        val transferGroupId: String,
        val status: TransferStatus,
    ) : DomainWarning()

    data class UnassignedAccountCompletenessNotice(
        val unassignedCount: Int,
    ) : DomainWarning()

    data class ArchivedAccountSmsFallbackWarning(
        val transactionId: String,
        val archivedAccountId: String,
    ) : DomainWarning()

    data class VoidedLinksAfterEmiUndoNotice(
        val purchaseTransactionId: String,
        val voidedCount: Int,
    ) : DomainWarning()
}

/**
 * Deterministic time source (`10-SYSTEM-ARCHITECTURE.md` §6).
 */
interface TimeProvider {
    fun now(): Instant
    fun todayIn(zoneId: ZoneId): LocalDate = now().atZone(zoneId).toLocalDate()
}

class SystemTimeProvider(private val clock: Clock = Clock.systemUTC()) : TimeProvider {
    override fun now(): Instant = clock.instant()
}

class FixedTimeProvider(var currentInstant: Instant) : TimeProvider {
    override fun now(): Instant = currentInstant
}

