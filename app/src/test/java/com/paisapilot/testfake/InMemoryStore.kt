package com.paisapilot.testfake

import com.paisapilot.domain.*
import com.paisapilot.domain.ports.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/**
 * Rollback-accurate in-memory snapshot + Mutex test fake matching the production
 * Room `RollbackSignal` + write-Mutex contract (`10-SYSTEM-ARCHITECTURE.md` §3.1).
 *
 * Rolls back ALL writes on BOTH thrown exceptions AND returned `DomainResult.Err`.
 */
class InMemoryStore :
    TransactionRunner,
    ProfileRepository,
    AccountRepository,
    PlanRepository,
    LedgerRepository,
    ReconciliationRepository,
    GoalRepository {

    private data class Snapshot(
        val profile: UserProfile?,
        val accounts: Map<String, Account>,
        val incomes: Map<String, PlannedIncome>,
        val liabilities: Map<String, Liability>,
        val expenses: Map<String, PlannedExpense>,
        val transfers: Map<String, PlannedTransfer>,
        val snapshots: Map<Triple<PlanType, String, Int>, ScheduleVersionSnapshot>,
        val occurrences: Map<String, PlannedOccurrence>,
        val transactions: Map<String, Transaction>,
        val transferGroups: Map<String, TransferGroup>,
        val correctionGroups: Map<String, TransferCorrectionGroup>,
        val links: Map<String, ReconciliationLink>,
        val goals: Map<String, FinancialGoal>,
        val allocations: Map<String, GoalAllocation>,
    )

    private val mutex = Mutex()
    private val state = MutableStateFlow(
        Snapshot(
            profile = null,
            accounts = emptyMap(),
            incomes = emptyMap(),
            liabilities = emptyMap(),
            expenses = emptyMap(),
            transfers = emptyMap(),
            snapshots = emptyMap(),
            occurrences = emptyMap(),
            transactions = emptyMap(),
            transferGroups = emptyMap(),
            correctionGroups = emptyMap(),
            links = emptyMap(),
            goals = emptyMap(),
            allocations = emptyMap(),
        ),
    )

    override suspend fun <T> inTransactionResult(
        block: suspend () -> DomainResult<T>,
    ): DomainResult<T> = mutex.withLock {
        val before = state.value
        try {
            val result = block()
            if (result is DomainResult.Err) {
                state.value = before
            }
            result
        } catch (t: Throwable) {
            state.value = before
            throw t
        }
    }

    // --- ProfileRepository ---
    override fun observeProfile(): Flow<UserProfile?> = state.map { it.profile }
    override suspend fun getProfile(): UserProfile? = state.value.profile
    override suspend fun saveProfile(profile: UserProfile) {
        state.value = state.value.copy(profile = profile)
    }
    override suspend fun updateFinancialZoneId(zoneId: ZoneId) {
        val p = state.value.profile ?: return
        state.value = state.value.copy(profile = p.copy(financialZoneId = zoneId))
    }

    // --- AccountRepository ---
    override fun observeAllAccounts(): Flow<List<Account>> = state.map { it.accounts.values.toList() }
    override suspend fun getAllAccounts(): List<Account> = state.value.accounts.values.toList()
    override suspend fun getAccountById(id: String): Account? = state.value.accounts[id]
    override suspend fun findAccountsByHint(hint: String): List<Account> {
        val norm = hint.trim().uppercase()
        return state.value.accounts.values.filter { it.accountHint?.trim()?.uppercase() == norm }
    }
    override suspend fun insertAccount(account: Account) {
        state.value = state.value.copy(accounts = state.value.accounts + (account.id to account))
    }
    override suspend fun updateMetadata(account: Account) {
        state.value = state.value.copy(accounts = state.value.accounts + (account.id to account))
    }
    override suspend fun updateAccountConfirmation(accountId: String, confirmedBalancePaise: Long?, confirmedAt: Instant?) {
        val acc = state.value.accounts[accountId] ?: return
        state.value = state.value.copy(
            accounts = state.value.accounts + (accountId to acc.copy(confirmedBalancePaise = confirmedBalancePaise, confirmedAt = confirmedAt)),
        )
    }
    override suspend fun archiveAccount(accountId: String, archivedAt: Instant) {
        val acc = state.value.accounts[accountId] ?: return
        state.value = state.value.copy(
            accounts = state.value.accounts + (accountId to acc.copy(status = EntityStatus.ARCHIVED, archivedAt = archivedAt)),
        )
    }

    // --- PlanRepository ---
    override fun observeIncomes(): Flow<List<PlannedIncome>> = state.map { it.incomes.values.toList() }
    override fun observeLiabilities(): Flow<List<Liability>> = state.map { it.liabilities.values.toList() }
    override fun observeExpenses(): Flow<List<PlannedExpense>> = state.map { it.expenses.values.toList() }
    override fun observeTransfers(): Flow<List<PlannedTransfer>> = state.map { it.transfers.values.toList() }
    override suspend fun getIncome(id: String): PlannedIncome? = state.value.incomes[id]
    override suspend fun getLiability(id: String): Liability? = state.value.liabilities[id]
    override suspend fun getExpense(id: String): PlannedExpense? = state.value.expenses[id]
    override suspend fun getTransfer(id: String): PlannedTransfer? = state.value.transfers[id]
    override suspend fun getAllIncomes(): List<PlannedIncome> = state.value.incomes.values.toList()
    override suspend fun getAllLiabilities(): List<Liability> = state.value.liabilities.values.toList()
    override suspend fun getAllExpenses(): List<PlannedExpense> = state.value.expenses.values.toList()
    override suspend fun getAllTransfers(): List<PlannedTransfer> = state.value.transfers.values.toList()
    override suspend fun insertIncome(income: PlannedIncome) {
        state.value = state.value.copy(incomes = state.value.incomes + (income.id to income))
    }
    override suspend fun insertLiability(liability: Liability) {
        state.value = state.value.copy(liabilities = state.value.liabilities + (liability.id to liability))
    }
    override suspend fun insertExpense(expense: PlannedExpense) {
        state.value = state.value.copy(expenses = state.value.expenses + (expense.id to expense))
    }
    override suspend fun insertTransfer(transfer: PlannedTransfer) {
        state.value = state.value.copy(transfers = state.value.transfers + (transfer.id to transfer))
    }
    override suspend fun updateIncome(income: PlannedIncome) = insertIncome(income)
    override suspend fun updateLiability(liability: Liability) = insertLiability(liability)
    override suspend fun updateExpense(expense: PlannedExpense) = insertExpense(expense)
    override suspend fun updateTransfer(transfer: PlannedTransfer) = insertTransfer(transfer)
    override suspend fun getSnapshotsForPlan(planType: PlanType, planId: String): List<ScheduleVersionSnapshot> =
        state.value.snapshots.values.filter { it.planType == planType && it.planId == planId }
            .sortedBy { it.scheduleVersion }
    override suspend fun getSnapshot(planType: PlanType, planId: String, version: Int): ScheduleVersionSnapshot? =
        state.value.snapshots[Triple(planType, planId, version)]
    override suspend fun insertSnapshot(snapshot: ScheduleVersionSnapshot) {
        val key = Triple(snapshot.planType, snapshot.planId, snapshot.scheduleVersion)
        state.value = state.value.copy(snapshots = state.value.snapshots + (key to snapshot))
    }
    override fun observeOccurrences(): Flow<List<PlannedOccurrence>> = state.map { it.occurrences.values.toList() }
    override suspend fun getAllOccurrencesForPlan(planType: PlanType, planId: String): List<PlannedOccurrence> =
        state.value.occurrences.values.filter { it.planType == planType && it.planId == planId }
    override suspend fun getOccurrenceById(id: String): PlannedOccurrence? = state.value.occurrences[id]
    override suspend fun insertOccurrences(occurrences: List<PlannedOccurrence>) {
        val map = state.value.occurrences.toMutableMap()
        occurrences.forEach { map[it.id] = it }
        state.value = state.value.copy(occurrences = map)
    }
    override suspend fun updateOccurrenceStatus(occurrenceId: String, status: OccurrenceStatus) {
        val occ = state.value.occurrences[occurrenceId] ?: return
        state.value = state.value.copy(occurrences = state.value.occurrences + (occurrenceId to occ.copy(status = status)))
    }
    override suspend fun hasActivePlanOrUnsettledOccurrenceForAccount(accountId: String): Boolean {
        val s = state.value
        val activePlanIds = buildSet {
            s.incomes.values.filter { it.status == EntityStatus.ACTIVE }.forEach { add(PlanType.INCOME to it.id to it.currentScheduleVersion) }
            s.liabilities.values.filter { it.status == EntityStatus.ACTIVE }.forEach { add(PlanType.LIABILITY to it.id to it.currentScheduleVersion) }
            s.expenses.values.filter { it.status == EntityStatus.ACTIVE }.forEach { add(PlanType.EXPENSE to it.id to it.currentScheduleVersion) }
            s.transfers.values.filter { it.status == EntityStatus.ACTIVE }.forEach { add(PlanType.TRANSFER to it.id to it.currentScheduleVersion) }
        }
        val activeRef = s.snapshots.values.any { snap ->
            (snap.planType to snap.planId to snap.scheduleVersion) in activePlanIds &&
                (snap.sourceAccountId == accountId || snap.destinationAccountId == accountId ||
                    snap.linkedAccountId == accountId || snap.paymentAccountId == accountId)
        }
        if (activeRef) return true
        return s.occurrences.values.any { occ ->
            occ.isUnsettled && (occ.sourceAccountId == accountId || occ.destinationAccountId == accountId)
        }
    }

    // --- LedgerRepository ---
    override fun observePostedTransactions(): Flow<List<Transaction>> =
        state.map { s -> s.transactions.values.filter { it.status == TransactionStatus.POSTED } }
    override suspend fun getAllTransactions(): List<Transaction> = state.value.transactions.values.toList()
    override suspend fun getTransactionById(id: String): Transaction? = state.value.transactions[id]
    override suspend fun getBySourceMessageId(source: TransactionSource, sourceMessageId: String): Transaction? =
        state.value.transactions.values.firstOrNull { it.source == source && it.sourceMessageId == sourceMessageId }
    override suspend fun getRefundsAndReversalsFor(txId: String): List<Transaction> =
        state.value.transactions.values.filter {
            it.status == TransactionStatus.POSTED &&
                it.originalTransactionId == txId &&
                (it.type == TransactionType.REFUND || it.type == TransactionType.REVERSAL)
        }
    override suspend fun getConversionOffsetFor(purchaseId: String): Transaction? =
        state.value.transactions.values.firstOrNull {
            it.status == TransactionStatus.POSTED &&
                it.type == TransactionType.ADJUSTMENT &&
                it.conversionSourceTransactionId == purchaseId
        }
    override suspend fun getPurchasesReferencingReversal(txId: String): List<Transaction> =
        state.value.transactions.values.filter {
            it.status == TransactionStatus.POSTED && it.emiConversionReversalTransactionId == txId
        }
    override suspend fun insertTransaction(tx: Transaction) {
        state.value = state.value.copy(transactions = state.value.transactions + (tx.id to tx))
    }
    override suspend fun updateTransaction(tx: Transaction) = insertTransaction(tx)
    override suspend fun softDeleteTransaction(txId: String) {
        val tx = state.value.transactions[txId] ?: return
        state.value = state.value.copy(
            transactions = state.value.transactions + (txId to tx.copy(status = TransactionStatus.DELETED_SOFT)),
        )
    }
    override fun observeTransferGroups(): Flow<List<TransferGroup>> = state.map { it.transferGroups.values.toList() }
    override suspend fun getTransferGroup(id: String): TransferGroup? = state.value.transferGroups[id]
    override suspend fun getTransactionsInTransferGroup(groupId: String): List<Transaction> =
        state.value.transactions.values.filter { it.transferGroupId == groupId }
    override suspend fun upsertTransferGroup(group: TransferGroup) {
        state.value = state.value.copy(transferGroups = state.value.transferGroups + (group.id to group))
    }
    override suspend fun getCorrectionGroupsFor(transferGroupId: String): List<TransferCorrectionGroup> =
        state.value.correctionGroups.values.filter { it.reversesTransferGroupId == transferGroupId }
    override suspend fun insertCorrectionGroup(group: TransferCorrectionGroup) {
        state.value = state.value.copy(correctionGroups = state.value.correctionGroups + (group.id to group))
    }

    // --- ReconciliationRepository ---
    override fun observeConfirmedLinks(): Flow<List<ReconciliationLink>> =
        state.map { s -> s.links.values.filter { it.status == ReconciliationStatus.CONFIRMED } }
    override suspend fun getAllLinks(): List<ReconciliationLink> = state.value.links.values.toList()
    override suspend fun getLinkById(id: String): ReconciliationLink? = state.value.links[id]
    override suspend fun getLinksForOccurrence(occurrenceId: String): List<ReconciliationLink> =
        state.value.links.values.filter { it.occurrenceId == occurrenceId }
    override suspend fun getLinksForTransaction(transactionId: String): List<ReconciliationLink> =
        state.value.links.values.filter { it.transactionId == transactionId }
    override suspend fun getLinksForTransferGroup(transferGroupId: String): List<ReconciliationLink> =
        state.value.links.values.filter { it.transferGroupId == transferGroupId }
    override suspend fun insertLink(link: ReconciliationLink) {
        state.value = state.value.copy(links = state.value.links + (link.id to link))
    }
    override suspend fun updateLink(link: ReconciliationLink) = insertLink(link)

    // --- GoalRepository ---
    override fun observeGoals(): Flow<List<FinancialGoal>> = state.map { it.goals.values.toList() }
    override fun observeAllocations(): Flow<List<GoalAllocation>> = state.map { it.allocations.values.toList() }
    override suspend fun getAllGoals(): List<FinancialGoal> = state.value.goals.values.toList()
    override suspend fun getGoalById(id: String): FinancialGoal? = state.value.goals[id]
    override suspend fun getActiveEmergencyFundGoal(): FinancialGoal? =
        state.value.goals.values.firstOrNull { it.status == GoalStatus.ACTIVE && it.goalType == GoalType.EMERGENCY_FUND }
    override suspend fun getAllAllocations(): List<GoalAllocation> = state.value.allocations.values.toList()
    override suspend fun getActiveAccountLinkedAllocationsForAccount(accountId: String): List<GoalAllocation> {
        val activeIds = state.value.goals.values.filter { it.status == GoalStatus.ACTIVE }.map { it.id }.toSet()
        return state.value.allocations.values.filter {
            it.goalId in activeIds && it.allocationMode == AllocationMode.ACCOUNT_LINKED && it.accountId == accountId
        }
    }
    override suspend fun insertGoal(goal: FinancialGoal) {
        state.value = state.value.copy(goals = state.value.goals + (goal.id to goal))
    }
    override suspend fun updateGoalStatus(goalId: String, status: GoalStatus) {
        val g = state.value.goals[goalId] ?: return
        state.value = state.value.copy(goals = state.value.goals + (goalId to g.copy(status = status)))
    }
    override suspend fun upsertAllocation(allocation: GoalAllocation) {
        state.value = state.value.copy(allocations = state.value.allocations + (allocation.id to allocation))
    }
    override suspend fun deleteAllocation(allocationId: String) {
        state.value = state.value.copy(allocations = state.value.allocations - allocationId)
    }

    // Read-only test helper
    fun allOccurrences(): List<PlannedOccurrence> = state.value.occurrences.values.toList()
    fun allSnapshots(): List<ScheduleVersionSnapshot> = state.value.snapshots.values.toList()
}

