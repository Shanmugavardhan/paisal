package com.paisapilot.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.paisapilot.data.entity.*
import kotlinx.coroutines.flow.Flow

/** Anti-tearing bundle read inside one `@Transaction` for `DashboardStateAssembler`. */
data class AtomicFinancialSnapshotRaw(
    val profile: UserProfileEntity?,
    val accounts: List<AccountEntity>,
    val transactions: List<TransactionEntity>,
    val transferGroups: List<TransferGroupEntity>,
    val liabilities: List<LiabilityEntity>,
    val snapshots: List<ScheduleVersionSnapshotEntity>,
    val occurrences: List<PlannedOccurrenceEntity>,
    val goals: List<FinancialGoalEntity>,
    val allocations: List<GoalAllocationEntity>,
)

@Dao
interface ProfileDao {
    @Query("SELECT * FROM user_profiles LIMIT 1")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profiles LIMIT 1")
    suspend fun getProfile(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: UserProfileEntity)

    @Query("UPDATE user_profiles SET financialZoneId = :zoneId WHERE id = 1")
    suspend fun updateFinancialZoneId(zoneId: String)
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE UPPER(TRIM(accountHint)) = UPPER(TRIM(:hint))")
    suspend fun findByHint(hint: String): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AccountEntity)

    @Update
    suspend fun update(entity: AccountEntity)

    @Query("UPDATE accounts SET confirmedBalancePaise = :bal, confirmedAt = :at WHERE id = :id")
    suspend fun updateConfirmation(id: String, bal: Long?, at: Long?)

    @Query("UPDATE accounts SET status = 'ARCHIVED', archivedAt = :archivedAt WHERE id = :id")
    suspend fun archive(id: String, archivedAt: Long)
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM planned_incomes") fun observeIncomes(): Flow<List<PlannedIncomeEntity>>
    @Query("SELECT * FROM liabilities") fun observeLiabilities(): Flow<List<LiabilityEntity>>
    @Query("SELECT * FROM planned_expenses") fun observeExpenses(): Flow<List<PlannedExpenseEntity>>
    @Query("SELECT * FROM planned_transfers") fun observeTransfers(): Flow<List<PlannedTransferEntity>>

    @Query("SELECT * FROM planned_incomes WHERE id = :id") suspend fun getIncome(id: String): PlannedIncomeEntity?
    @Query("SELECT * FROM liabilities WHERE id = :id") suspend fun getLiability(id: String): LiabilityEntity?
    @Query("SELECT * FROM planned_expenses WHERE id = :id") suspend fun getExpense(id: String): PlannedExpenseEntity?
    @Query("SELECT * FROM planned_transfers WHERE id = :id") suspend fun getTransfer(id: String): PlannedTransferEntity?

    @Query("SELECT * FROM planned_incomes") suspend fun getAllIncomes(): List<PlannedIncomeEntity>
    @Query("SELECT * FROM liabilities") suspend fun getAllLiabilities(): List<LiabilityEntity>
    @Query("SELECT * FROM planned_expenses") suspend fun getAllExpenses(): List<PlannedExpenseEntity>
    @Query("SELECT * FROM planned_transfers") suspend fun getAllTransfers(): List<PlannedTransferEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertIncome(e: PlannedIncomeEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertLiability(e: LiabilityEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertExpense(e: PlannedExpenseEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertTransfer(e: PlannedTransferEntity)

    @Update suspend fun updateIncome(e: PlannedIncomeEntity)
    @Update suspend fun updateLiability(e: LiabilityEntity)
    @Update suspend fun updateExpense(e: PlannedExpenseEntity)
    @Update suspend fun updateTransfer(e: PlannedTransferEntity)

    @Query("SELECT * FROM schedule_version_snapshots WHERE planType = :planType AND planId = :planId ORDER BY scheduleVersion ASC")
    suspend fun getSnapshotsForPlan(planType: String, planId: String): List<ScheduleVersionSnapshotEntity>

    @Query("SELECT * FROM schedule_version_snapshots WHERE planType = :planType AND planId = :planId AND scheduleVersion = :version")
    suspend fun getSnapshot(planType: String, planId: String, version: Int): ScheduleVersionSnapshotEntity?

    @Query("SELECT * FROM schedule_version_snapshots")
    suspend fun getAllSnapshots(): List<ScheduleVersionSnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSnapshot(snapshot: ScheduleVersionSnapshotEntity)

    @Query("SELECT * FROM planned_occurrences")
    fun observeOccurrences(): Flow<List<PlannedOccurrenceEntity>>

    @Query("SELECT * FROM planned_occurrences WHERE planType = :planType AND planId = :planId")
    suspend fun getAllOccurrencesForPlan(planType: String, planId: String): List<PlannedOccurrenceEntity>

    @Query("SELECT * FROM planned_occurrences")
    suspend fun getAllOccurrences(): List<PlannedOccurrenceEntity>

    @Query("SELECT * FROM planned_occurrences WHERE id = :id")
    suspend fun getOccurrenceById(id: String): PlannedOccurrenceEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOccurrences(occurrences: List<PlannedOccurrenceEntity>)

    @Query("UPDATE planned_occurrences SET status = :status WHERE id = :id")
    suspend fun updateOccurrenceStatus(id: String, status: String)
}

@Dao
interface LedgerDao {
    @Query("SELECT * FROM transactions WHERE status = 'POSTED'")
    fun observePosted(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions")
    suspend fun getAll(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE source = :source AND sourceMessageId = :sourceMessageId LIMIT 1")
    suspend fun getBySourceMessageId(source: String, sourceMessageId: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE status = 'POSTED' AND originalTransactionId = :txId AND (type = 'REFUND' OR type = 'REVERSAL')")
    suspend fun getRefundsAndReversalsFor(txId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE status = 'POSTED' AND type = 'ADJUSTMENT' AND conversionSourceTransactionId = :purchaseId LIMIT 1")
    suspend fun getConversionOffsetFor(purchaseId: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE status = 'POSTED' AND emiConversionReversalTransactionId = :txId")
    suspend fun getPurchasesReferencingReversal(txId: String): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransaction(entity: TransactionEntity)

    @Update
    suspend fun updateTransaction(entity: TransactionEntity)

    @Query("UPDATE transactions SET status = 'DELETED_SOFT', deletedAt = :deletedAt WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Long)

    @Query("SELECT * FROM transfer_groups")
    fun observeTransferGroups(): Flow<List<TransferGroupEntity>>

    @Query("SELECT * FROM transfer_groups")
    suspend fun getAllTransferGroups(): List<TransferGroupEntity>

    @Query("SELECT * FROM transfer_groups WHERE id = :id")
    suspend fun getTransferGroup(id: String): TransferGroupEntity?

    @Query("SELECT * FROM transactions WHERE transferGroupId = :groupId")
    suspend fun getTransactionsInTransferGroup(groupId: String): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransferGroup(group: TransferGroupEntity)

    @Query("SELECT * FROM transfer_correction_groups WHERE reversesTransferGroupId = :transferGroupId")
    suspend fun getCorrectionGroupsFor(transferGroupId: String): List<TransferCorrectionGroupEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCorrectionGroup(group: TransferCorrectionGroupEntity)
}

@Dao
interface ReconciliationDao {
    @Query("SELECT * FROM reconciliation_links WHERE status = 'CONFIRMED'")
    fun observeConfirmed(): Flow<List<ReconciliationLinkEntity>>

    @Query("SELECT * FROM reconciliation_links")
    suspend fun getAll(): List<ReconciliationLinkEntity>

    @Query("SELECT * FROM reconciliation_links WHERE id = :id")
    suspend fun getById(id: String): ReconciliationLinkEntity?

    @Query("SELECT * FROM reconciliation_links WHERE occurrenceId = :occId")
    suspend fun getForOccurrence(occId: String): List<ReconciliationLinkEntity>

    @Query("SELECT * FROM reconciliation_links WHERE transactionId = :txId")
    suspend fun getForTransaction(txId: String): List<ReconciliationLinkEntity>

    @Query("SELECT * FROM reconciliation_links WHERE transferGroupId = :groupId")
    suspend fun getForTransferGroup(groupId: String): List<ReconciliationLinkEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ReconciliationLinkEntity)

    @Update
    suspend fun update(entity: ReconciliationLinkEntity)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM financial_goals")
    fun observeGoals(): Flow<List<FinancialGoalEntity>>

    @Query("SELECT * FROM goal_allocations")
    fun observeAllocations(): Flow<List<GoalAllocationEntity>>

    @Query("SELECT * FROM financial_goals")
    suspend fun getAllGoals(): List<FinancialGoalEntity>

    @Query("SELECT * FROM financial_goals WHERE id = :id")
    suspend fun getGoalById(id: String): FinancialGoalEntity?

    @Query("SELECT * FROM financial_goals WHERE goalType = 'EMERGENCY_FUND' AND status = 'ACTIVE' LIMIT 1")
    suspend fun getActiveEmergencyFund(): FinancialGoalEntity?

    @Query("SELECT * FROM goal_allocations")
    suspend fun getAllAllocations(): List<GoalAllocationEntity>

    @Query(
        """
        SELECT ga.* FROM goal_allocations ga
        INNER JOIN financial_goals fg ON fg.id = ga.goalId
        WHERE fg.status = 'ACTIVE' AND ga.allocationMode = 'ACCOUNT_LINKED' AND ga.accountId = :accountId
        """,
    )
    suspend fun getActiveAccountLinkedForAccount(accountId: String): List<GoalAllocationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGoal(goal: FinancialGoalEntity)

    @Query("UPDATE financial_goals SET status = :status, closedAt = :closedAt WHERE id = :id")
    suspend fun updateGoalStatus(id: String, status: String, closedAt: Long?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllocation(allocation: GoalAllocationEntity)

    @Query("DELETE FROM goal_allocations WHERE id = :id")
    suspend fun deleteAllocation(id: String)
}

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM user_profiles LIMIT 1") suspend fun _profile(): UserProfileEntity?
    @Query("SELECT * FROM accounts") suspend fun _accounts(): List<AccountEntity>
    @Query("SELECT * FROM transactions") suspend fun _transactions(): List<TransactionEntity>
    @Query("SELECT * FROM transfer_groups") suspend fun _transferGroups(): List<TransferGroupEntity>
    @Query("SELECT * FROM liabilities") suspend fun _liabilities(): List<LiabilityEntity>
    @Query("SELECT * FROM schedule_version_snapshots") suspend fun _snapshots(): List<ScheduleVersionSnapshotEntity>
    @Query("SELECT * FROM planned_occurrences") suspend fun _occurrences(): List<PlannedOccurrenceEntity>
    @Query("SELECT * FROM financial_goals") suspend fun _goals(): List<FinancialGoalEntity>
    @Query("SELECT * FROM goal_allocations") suspend fun _allocations(): List<GoalAllocationEntity>

    @Transaction
    suspend fun loadAtomicSnapshot(): AtomicFinancialSnapshotRaw = AtomicFinancialSnapshotRaw(
        profile = _profile(),
        accounts = _accounts(),
        transactions = _transactions(),
        transferGroups = _transferGroups(),
        liabilities = _liabilities(),
        snapshots = _snapshots(),
        occurrences = _occurrences(),
        goals = _goals(),
        allocations = _allocations(),
    )
}

