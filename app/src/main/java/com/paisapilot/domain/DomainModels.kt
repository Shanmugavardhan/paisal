package com.paisapilot.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// --- Enums ---

enum class AccountType { BANK, CASH, WALLET, CREDIT_CARD }
enum class EntityStatus { ACTIVE, ARCHIVED }
enum class PlanType { INCOME, LIABILITY, EXPENSE, TRANSFER }
enum class LiabilityType { EMI, PERSONAL_LOAN, BORROWING, OTHER }
enum class RecurrenceFrequency { ONCE, WEEKLY, BIWEEKLY, MONTHLY, QUARTERLY, YEARLY }
enum class AccountingRole {
    INCOME_INFLOW,
    EXPENSE_OUTFLOW,
    LIABILITY_DIRECT_PAYMENT,
    CARD_EMI_CHARGE,
    PLANNED_TRANSFER,
}
enum class OccurrenceStatus { EXPECTED, PARTIAL, MATCHED, SKIPPED, CANCELLED }
enum class TransactionType {
    INCOME,
    EXPENSE,
    LIABILITY_PAYMENT,
    TRANSFER,
    REFUND,
    REVERSAL,
    ADJUSTMENT,
}
enum class TransactionDirection { INFLOW, OUTFLOW }
enum class AssignmentStatus { ASSIGNED, UNASSIGNED_ACCOUNT }
enum class TransactionSource { MANUAL, BANK_SMS }
enum class TransferStatus { PENDING_PAIR, PAIRED, REVIEW_REQUIRED, CANCELLED }
enum class EmiConversionMode { ISSUER_REVERSAL, MANUAL_RECLASSIFICATION }
enum class TransactionStatus { POSTED, DELETED_SOFT }
enum class MatchType { AUTO_SUGGESTED, MANUAL_CONFIRMED }
enum class ReconciliationStatus { PENDING_CONFIRMATION, CONFIRMED, VOIDED }
enum class GoalType { GENERAL, EMERGENCY_FUND }
enum class GoalStatus { ACTIVE, COMPLETED, ARCHIVED }
enum class AllocationMode { ACCOUNT_LINKED, EXTERNAL_TRACKED }

// --- Conceptual Entities (12) + Promoted Logical Headers (2) ---

/** #1 UserProfile */
data class UserProfile(
    val id: Long = 1L,
    val displayName: String,
    val defaultCurrency: String = "INR",
    val financialZoneId: ZoneId,
    val createdAt: Instant,
)

/** #2 Account — toString() redacted to satisfy T-3 (sensitive financial data). */
data class Account(
    val id: String,
    val profileId: Long = 1L,
    val name: String,
    val type: AccountType,
    val providerName: String? = null,
    val currencyCode: String = "INR",
    val openingBalancePaise: Long,
    val openingBalanceCutoffAt: Instant,
    val openingBalanceZoneId: ZoneId,
    val confirmedBalancePaise: Long? = null,
    val confirmedAt: Instant? = null,
    val creditLimitPaise: Long? = null,
    val reportedAvailableCreditPaise: Long? = null,
    val reportedAvailableCreditAt: Instant? = null,
    val accountHint: String? = null,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val createdAt: Instant,
    val archivedAt: Instant? = null,
) {
    val isLiquid: Boolean
        get() = type == AccountType.BANK || type == AccountType.CASH || type == AccountType.WALLET

    override fun toString(): String =
        "Account(id=$id, type=$type, currency=$currencyCode, status=$status, [REDACTED])"
}

/** #3 PlannedIncome */
data class PlannedIncome(
    val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: LocalDate? = null,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val createdAt: Instant,
    val archivedAt: Instant? = null,
)

/** #4 Liability — remainingInstallments & nextDueDate are strictly read-only derived values. */
data class Liability(
    val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val type: LiabilityType,
    val linkedAccountId: String? = null,
    val outstandingPaise: Long? = null,
    val annualInterestRateBps: Int? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: LocalDate? = null,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val createdAt: Instant,
    val archivedAt: Instant? = null,
) {
    val isCardEmi: Boolean get() = linkedAccountId != null
}

/** #5 PlannedExpense */
data class PlannedExpense(
    val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: LocalDate? = null,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val createdAt: Instant,
    val archivedAt: Instant? = null,
)

/** #6 PlannedTransfer */
data class PlannedTransfer(
    val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: LocalDate? = null,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val createdAt: Instant,
    val archivedAt: Instant? = null,
)

/** #12 ScheduleVersionSnapshot — strictly immutable historical plan version. */
data class ScheduleVersionSnapshot(
    val planType: PlanType,
    val planId: String,
    val scheduleVersion: Int,
    val amountPaise: Long,
    val category: String? = null,
    val currencyCode: String = "INR",
    val frequency: RecurrenceFrequency,
    val anchorDate: LocalDate,
    val anchorDay: Int,
    val anchorMonth: Int? = null,
    val effectiveFromDate: LocalDate,
    val generationEnabled: Boolean = true,
    val startLocalRecurrenceIndex: Int = 0,
    val authorizedNewCount: Int? = null,
    val sourceAccountId: String? = null,
    val destinationAccountId: String? = null,
    val linkedAccountId: String? = null,
    val paymentAccountId: String? = null,
    val accountingRole: AccountingRole,
    val createdAt: Instant,
)

/** #7 PlannedOccurrence */
data class PlannedOccurrence(
    val id: String,
    val planType: PlanType,
    val planId: String,
    val scheduleVersion: Int,
    val contractualSequence: Int? = null,
    val recurrenceIndex: Int,
    val dueDate: LocalDate,
    val expectedAmountPaise: Long,
    val currencyCode: String = "INR",
    val accountingRole: AccountingRole,
    val sourceAccountId: String? = null,
    val destinationAccountId: String? = null,
    val status: OccurrenceStatus = OccurrenceStatus.EXPECTED,
) {
    val isUnsettled: Boolean
        get() = status == OccurrenceStatus.EXPECTED ||
            status == OccurrenceStatus.PARTIAL ||
            status == OccurrenceStatus.SKIPPED
}

/** #8 Transaction — toString() redacted to satisfy T-3 (sensitive financial data). */
data class Transaction(
    val id: String,
    val accountId: String? = null,
    val assignmentStatus: AssignmentStatus = if (accountId != null) AssignmentStatus.ASSIGNED else AssignmentStatus.UNASSIGNED_ACCOUNT,
    val type: TransactionType,
    val direction: TransactionDirection,
    val amountPaise: Long,
    val currencyCode: String = "INR",
    val category: String = "OTHER",
    val merchant: String? = null,
    val paymentRail: String? = null,
    val accountHint: String? = null,
    val occurredAt: Instant,
    val occurredZoneId: ZoneId,
    val source: TransactionSource = TransactionSource.MANUAL,
    val sourceMessageId: String? = null,
    val confidence: Double = 1.0,
    val reviewed: Boolean = true,
    val excludedFromSpending: Boolean = false,
    val emiConversionLiabilityId: String? = null,
    val emiConversionMode: EmiConversionMode? = null,
    val emiConversionReversalTransactionId: String? = null,
    val emiChargeLiabilityId: String? = null,
    val conversionSourceTransactionId: String? = null,
    val originalTransactionId: String? = null,
    val transferGroupId: String? = null,
    val transferStatus: TransferStatus? = null,
    val correctionGroupId: String? = null,
    val reversesTransferGroupId: String? = null,
    val status: TransactionStatus = TransactionStatus.POSTED,
) {
    override fun toString(): String =
        "Transaction(id=$id, type=$type, direction=$direction, status=$status, source=$source, [REDACTED])"
}

/** Promoted header table: transfer_groups (`ADR-006`). */
data class TransferGroup(
    val id: String,
    val sourceAccountId: String? = null,
    val destinationAccountId: String? = null,
    val amountPaise: Long,
    val currencyCode: String = "INR",
    val status: TransferStatus,
    val createdAt: Instant,
)

/** Promoted header table: transfer_correction_groups (`ADR-006`). */
data class TransferCorrectionGroup(
    val id: String,
    val reversesTransferGroupId: String,
    val sharedAmountPaise: Long,
    val currencyCode: String = "INR",
    val createdAt: Instant,
)

/** #9 ReconciliationLink — strict XOR between transactionId and transferGroupId. */
data class ReconciliationLink(
    val id: String,
    val transactionId: String? = null,
    val transferGroupId: String? = null,
    val occurrenceId: String,
    val allocatedAmountPaise: Long,
    val currencyCode: String = "INR",
    val matchType: MatchType,
    val status: ReconciliationStatus,
    val confirmedAt: Instant? = null,
    val voidedAt: Instant? = null,
    val notes: String? = null,
)

/** #10 FinancialGoal */
data class FinancialGoal(
    val id: String,
    val profileId: Long = 1L,
    val name: String,
    val goalType: GoalType = GoalType.GENERAL,
    val targetPaise: Long,
    val currencyCode: String = "INR",
    val targetDate: LocalDate? = null,
    val priority: Int = 0,
    val status: GoalStatus = GoalStatus.ACTIVE,
)

/** #11 GoalAllocation */
data class GoalAllocation(
    val id: String,
    val goalId: String,
    val allocationMode: AllocationMode,
    val accountId: String? = null,
    val allocatedPaise: Long,
    val currencyCode: String = "INR",
    val externalLabel: String? = null,
    val externalAttestedAt: Instant? = null,
    val updatedAt: Instant,
)

/** Derived read-only liability summary (`DEF-DOM-060`, `DEF-DOM-078`). */
data class DerivedLiabilitySummary(
    val liabilityId: String,
    val remainingInstallments: Int,
    val nextDueDate: LocalDate?,
    val scheduledRemainingPaymentsPaise: Long,
)

/** Incoming SMS payload — toString() redacted to satisfy T-3. */
data class RawSmsInput(
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val providerMessageId: String? = null,
) {
    override fun toString(): String = "RawSmsInput(hasProviderId=${providerMessageId != null}, [REDACTED])"
}

/** Parsed SMS result ready for `ImportBankSmsUseCase` — toString() redacted (`T-3`). */
data class ParsedBankSms(
    val sourceMessageId: String,
    val type: TransactionType,
    val direction: TransactionDirection,
    val amountPaise: Long,
    val currencyCode: String = "INR",
    val category: String = "OTHER",
    val merchant: String? = null,
    val paymentRail: String? = null,
    val accountHint: String? = null,
    val occurredAt: Instant,
    val occurredZoneId: ZoneId,
    val confidence: Double = 1.0,
) {
    override fun toString(): String =
        "ParsedBankSms(type=$type, direction=$direction, currency=$currencyCode, [REDACTED])"
}

