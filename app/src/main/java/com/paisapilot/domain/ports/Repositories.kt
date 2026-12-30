package com.paisapilot.domain.ports

import com.paisapilot.domain.*
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

/**
 * Complete repository port contracts (`10-SYSTEM-ARCHITECTURE.md` §3.2).
 * Pure domain types only — zero Room/SQLite/Android imports.
 */

interface ProfileRepository {
    fun observeProfile(): Flow<UserProfile?>
    suspend fun getProfile(): UserProfile?
    suspend fun saveProfile(profile: UserProfile)
    suspend fun updateFinancialZoneId(zoneId: java.time.ZoneId)
}

interface AccountRepository {
    fun observeAllAccounts(): Flow<List<Account>>
    suspend fun getAllAccounts(): List<Account>
    suspend fun getAccountById(id: String): Account?
    suspend fun findAccountsByHint(hint: String): List<Account>
    suspend fun insertAccount(account: Account)
    suspend fun updateMetadata(account: Account)
    suspend fun updateAccountConfirmation(accountId: String, confirmedBalancePaise: Long?, confirmedAt: Instant?)
    suspend fun archiveAccount(accountId: String, archivedAt: Instant)
}

interface PlanRepository {
    fun observeIncomes(): Flow<List<PlannedIncome>>
    fun observeLiabilities(): Flow<List<Liability>>
    fun observeExpenses(): Flow<List<PlannedExpense>>
    fun observeTransfers(): Flow<List<PlannedTransfer>>

    suspend fun getIncome(id: String): PlannedIncome?
    suspend fun getLiability(id: String): Liability?
    suspend fun getExpense(id: String): PlannedExpense?
    suspend fun getTransfer(id: String): PlannedTransfer?

    suspend fun getAllIncomes(): List<PlannedIncome>
    suspend fun getAllLiabilities(): List<Liability>
    suspend fun getAllExpenses(): List<PlannedExpense>
    suspend fun getAllTransfers(): List<PlannedTransfer>

    suspend fun insertIncome(income: PlannedIncome)
    suspend fun insertLiability(liability: Liability)
    suspend fun insertExpense(expense: PlannedExpense)
    suspend fun insertTransfer(transfer: PlannedTransfer)

    suspend fun updateIncome(income: PlannedIncome)
    suspend fun updateLiability(liability: Liability)
    suspend fun updateExpense(expense: PlannedExpense)
    suspend fun updateTransfer(transfer: PlannedTransfer)

    suspend fun getSnapshotsForPlan(planType: PlanType, planId: String): List<ScheduleVersionSnapshot>
    suspend fun getSnapshot(planType: PlanType, planId: String, version: Int): ScheduleVersionSnapshot?
    suspend fun insertSnapshot(snapshot: ScheduleVersionSnapshot)

    fun observeOccurrences(): Flow<List<PlannedOccurrence>>
    suspend fun getAllOccurrencesForPlan(planType: PlanType, planId: String): List<PlannedOccurrence>
    suspend fun getOccurrenceById(id: String): PlannedOccurrence?
    suspend fun insertOccurrences(occurrences: List<PlannedOccurrence>)
    suspend fun updateOccurrenceStatus(occurrenceId: String, status: OccurrenceStatus)
    suspend fun hasActivePlanOrUnsettledOccurrenceForAccount(accountId: String): Boolean
}

interface LedgerRepository {
    fun observePostedTransactions(): Flow<List<Transaction>>
    suspend fun getAllTransactions(): List<Transaction>
    suspend fun getTransactionById(id: String): Transaction?
    suspend fun getBySourceMessageId(source: TransactionSource, sourceMessageId: String): Transaction?
    suspend fun getRefundsAndReversalsFor(txId: String): List<Transaction>
    suspend fun getConversionOffsetFor(purchaseId: String): Transaction?
    suspend fun getPurchasesReferencingReversal(txId: String): List<Transaction>
    suspend fun insertTransaction(tx: Transaction)
    suspend fun updateTransaction(tx: Transaction)
    suspend fun softDeleteTransaction(txId: String)

    fun observeTransferGroups(): Flow<List<TransferGroup>>
    suspend fun getTransferGroup(id: String): TransferGroup?
    suspend fun getTransactionsInTransferGroup(groupId: String): List<Transaction>
    suspend fun upsertTransferGroup(group: TransferGroup)
    suspend fun getCorrectionGroupsFor(transferGroupId: String): List<TransferCorrectionGroup>
    suspend fun insertCorrectionGroup(group: TransferCorrectionGroup)
}

interface ReconciliationRepository {
    fun observeConfirmedLinks(): Flow<List<ReconciliationLink>>
    suspend fun getAllLinks(): List<ReconciliationLink>
    suspend fun getLinkById(id: String): ReconciliationLink?
    suspend fun getLinksForOccurrence(occurrenceId: String): List<ReconciliationLink>
    suspend fun getLinksForTransaction(transactionId: String): List<ReconciliationLink>
    suspend fun getLinksForTransferGroup(transferGroupId: String): List<ReconciliationLink>
    suspend fun insertLink(link: ReconciliationLink)
    suspend fun updateLink(link: ReconciliationLink)
}

interface GoalRepository {
    fun observeGoals(): Flow<List<FinancialGoal>>
    fun observeAllocations(): Flow<List<GoalAllocation>>
    suspend fun getAllGoals(): List<FinancialGoal>
    suspend fun getGoalById(id: String): FinancialGoal?
    suspend fun getActiveEmergencyFundGoal(): FinancialGoal?
    suspend fun getAllAllocations(): List<GoalAllocation>
    suspend fun getActiveAccountLinkedAllocationsForAccount(accountId: String): List<GoalAllocation>
    suspend fun insertGoal(goal: FinancialGoal)
    suspend fun updateGoalStatus(goalId: String, status: GoalStatus)
    suspend fun upsertAllocation(allocation: GoalAllocation)
    suspend fun deleteAllocation(allocationId: String)
}

