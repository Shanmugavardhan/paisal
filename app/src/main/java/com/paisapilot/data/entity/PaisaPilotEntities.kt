package com.paisapilot.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Full 14-table Core v2.0 Room v1 schema matching `R&D/11-LOGICAL-DATA-MODEL.md` §3–§4.
 *
 * - Every FK uses `ForeignKey.RESTRICT`.
 * - Partial unique indexes (8) are created in `PaisaPilotDatabase.PARTIAL_UNIQUE_INDEX_SQL`.
 * - Unconditional unique index on `planned_occurrences(planType, planId, scheduleVersion, recurrenceIndex)`
 *   is declared directly on the `@Entity`.
 */

// 1. user_profiles (already exists in UserProfileEntity.kt — kept unchanged)

// 2. accounts
@Entity(
    tableName = "accounts",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["accountHint"]),
    ],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val profileId: Long = 1L,
    val name: String,
    val type: String,
    val providerName: String? = null,
    val currencyCode: String = "INR",
    val openingBalancePaise: Long,
    val openingBalanceCutoffAt: Long,
    val openingBalanceZoneId: String,
    val confirmedBalancePaise: Long? = null,
    val confirmedAt: Long? = null,
    val creditLimitPaise: Long? = null,
    val reportedAvailableCreditPaise: Long? = null,
    val reportedAvailableCreditAt: Long? = null,
    val accountHint: String? = null,
    val status: String = "ACTIVE",
    val createdAt: Long,
    val archivedAt: Long? = null,
)

// 3. planned_incomes
@Entity(
    tableName = "planned_incomes",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["profileId"])],
)
data class PlannedIncomeEntity(
    @PrimaryKey val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: String? = null,
    val status: String = "ACTIVE",
    val createdAt: Long,
    val archivedAt: Long? = null,
)

// 4. liabilities
@Entity(
    tableName = "liabilities",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["linkedAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["linkedAccountId"]),
    ],
)
data class LiabilityEntity(
    @PrimaryKey val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val type: String,
    val linkedAccountId: String? = null,
    val outstandingPaise: Long? = null,
    val annualInterestRateBps: Int? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: String? = null,
    val status: String = "ACTIVE",
    val createdAt: Long,
    val archivedAt: Long? = null,
)

// 5. planned_expenses
@Entity(
    tableName = "planned_expenses",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["profileId"])],
)
data class PlannedExpenseEntity(
    @PrimaryKey val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: String? = null,
    val status: String = "ACTIVE",
    val createdAt: Long,
    val archivedAt: Long? = null,
)

// 6. planned_transfers
@Entity(
    tableName = "planned_transfers",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["profileId"])],
)
data class PlannedTransferEntity(
    @PrimaryKey val id: String,
    val profileId: Long = 1L,
    val name: String,
    val notes: String? = null,
    val currencyCode: String = "INR",
    val currentScheduleVersion: Int = 1,
    val effectiveEndDate: String? = null,
    val status: String = "ACTIVE",
    val createdAt: Long,
    val archivedAt: Long? = null,
)

// 7. schedule_version_snapshots
@Entity(
    tableName = "schedule_version_snapshots",
    primaryKeys = ["planType", "planId", "scheduleVersion"],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["destinationAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["linkedAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["paymentAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["planType", "planId", "effectiveFromDate"]),
        Index(value = ["sourceAccountId"]),
        Index(value = ["destinationAccountId"]),
        Index(value = ["linkedAccountId"]),
        Index(value = ["paymentAccountId"]),
    ],
)
data class ScheduleVersionSnapshotEntity(
    val planType: String,
    val planId: String,
    val scheduleVersion: Int,
    val amountPaise: Long,
    val category: String? = null,
    val currencyCode: String = "INR",
    val frequency: String,
    val anchorDate: String,
    val anchorDay: Int,
    val anchorMonth: Int? = null,
    val effectiveFromDate: String,
    val generationEnabled: Boolean = true,
    val startLocalRecurrenceIndex: Int = 0,
    val authorizedNewCount: Int? = null,
    val sourceAccountId: String? = null,
    val destinationAccountId: String? = null,
    val linkedAccountId: String? = null,
    val paymentAccountId: String? = null,
    val accountingRole: String,
    val createdAt: Long,
)

// 8. planned_occurrences
@Entity(
    tableName = "planned_occurrences",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleVersionSnapshotEntity::class,
            parentColumns = ["planType", "planId", "scheduleVersion"],
            childColumns = ["planType", "planId", "scheduleVersion"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["destinationAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        // Unconditional unique index #1 of 9
        Index(value = ["planType", "planId", "scheduleVersion", "recurrenceIndex"], unique = true),
        Index(value = ["planType", "planId", "status", "dueDate"]),
        Index(value = ["status", "dueDate"]),
        Index(value = ["sourceAccountId", "status"]),
        Index(value = ["destinationAccountId", "status"]),
    ],
)
data class PlannedOccurrenceEntity(
    @PrimaryKey val id: String,
    val planType: String,
    val planId: String,
    val scheduleVersion: Int,
    val contractualSequence: Int? = null,
    val recurrenceIndex: Int,
    val dueDate: String,
    val expectedAmountPaise: Long,
    val currencyCode: String = "INR",
    val accountingRole: String,
    val sourceAccountId: String? = null,
    val destinationAccountId: String? = null,
    val status: String = "EXPECTED",
    val createdAt: Long,
)

// 9. transfer_groups
@Entity(
    tableName = "transfer_groups",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["destinationAccountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["sourceAccountId"]),
        Index(value = ["destinationAccountId"]),
    ],
)
data class TransferGroupEntity(
    @PrimaryKey val id: String,
    val transferStatus: String,
    val amountPaise: Long? = null,
    val currencyCode: String = "INR",
    val sourceAccountId: String? = null,
    val destinationAccountId: String? = null,
    val createdAt: Long,
    val cancelledAt: Long? = null,
)

// 10. transfer_correction_groups
@Entity(
    tableName = "transfer_correction_groups",
    foreignKeys = [
        ForeignKey(
            entity = TransferGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["reversesTransferGroupId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["reversesTransferGroupId"])],
)
data class TransferCorrectionGroupEntity(
    @PrimaryKey val id: String,
    val reversesTransferGroupId: String,
    val sharedAmountPaise: Long,
    val currencyCode: String = "INR",
    val createdAt: Long,
)

// 11. transactions
@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = LiabilityEntity::class,
            parentColumns = ["id"],
            childColumns = ["emiConversionLiabilityId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = LiabilityEntity::class,
            parentColumns = ["id"],
            childColumns = ["emiChargeLiabilityId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["emiConversionReversalTransactionId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversionSourceTransactionId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["originalTransactionId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = TransferGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["transferGroupId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = TransferCorrectionGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["correctionGroupId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["accountId", "status", "occurredAt"]),
        Index(value = ["type", "status", "occurredAt"]),
        Index(value = ["transferGroupId"]),
        Index(value = ["correctionGroupId"]),
        Index(value = ["originalTransactionId"]),
        Index(value = ["emiChargeLiabilityId"]),
        Index(value = ["emiConversionLiabilityId"]),
        Index(value = ["emiConversionReversalTransactionId"]),
        Index(value = ["conversionSourceTransactionId"]),
        Index(value = ["occurredAt"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val accountId: String? = null,
    val assignmentStatus: String,
    val type: String,
    val direction: String,
    val amountPaise: Long,
    val currencyCode: String = "INR",
    val category: String = "OTHER",
    val merchant: String? = null,
    val paymentRail: String? = null,
    val accountHint: String? = null,
    val occurredAt: Long,
    val occurredZoneId: String,
    val source: String,
    val sourceMessageId: String? = null,
    val confidence: Int = 100,
    val reviewed: Boolean = true,
    val excludedFromSpending: Boolean = false,
    val emiConversionLiabilityId: String? = null,
    val emiConversionMode: String? = null,
    val emiConversionReversalTransactionId: String? = null,
    val emiChargeLiabilityId: String? = null,
    val conversionSourceTransactionId: String? = null,
    val originalTransactionId: String? = null,
    val transferGroupId: String? = null,
    val correctionGroupId: String? = null,
    val status: String = "POSTED",
    val createdAt: Long,
    val deletedAt: Long? = null,
)

// 12. reconciliation_links
@Entity(
    tableName = "reconciliation_links",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = TransferGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["transferGroupId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = PlannedOccurrenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["occurrenceId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["transactionId", "status"]),
        Index(value = ["transferGroupId", "status"]),
        Index(value = ["occurrenceId", "status"]),
    ],
)
data class ReconciliationLinkEntity(
    @PrimaryKey val id: String,
    val transactionId: String? = null,
    val transferGroupId: String? = null,
    val occurrenceId: String,
    val allocatedAmountPaise: Long,
    val currencyCode: String = "INR",
    val matchType: String,
    val status: String,
    val confirmedAt: Long? = null,
    val notes: String? = null,
    val createdAt: Long,
    val voidedAt: Long? = null,
)

// 13. financial_goals
@Entity(
    tableName = "financial_goals",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["profileId"])],
)
data class FinancialGoalEntity(
    @PrimaryKey val id: String,
    val profileId: Long = 1L,
    val name: String,
    val goalType: String = "GENERAL",
    val targetPaise: Long,
    val currencyCode: String = "INR",
    val targetDate: String? = null,
    val priority: Int = 0,
    val status: String = "ACTIVE",
    val createdAt: Long,
    val closedAt: Long? = null,
)

// 14. goal_allocations
@Entity(
    tableName = "goal_allocations",
    foreignKeys = [
        ForeignKey(
            entity = FinancialGoalEntity::class,
            parentColumns = ["id"],
            childColumns = ["goalId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["goalId"]),
    ],
)
data class GoalAllocationEntity(
    @PrimaryKey val id: String,
    val goalId: String,
    val allocationMode: String,
    val accountId: String? = null,
    val allocatedPaise: Long,
    val currencyCode: String = "INR",
    val externalLabel: String? = null,
    val externalAttestedAt: Long? = null,
    val updatedAt: Long,
)

