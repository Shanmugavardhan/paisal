package com.paisapilot.data

import androidx.room.InvalidationTracker
import com.paisapilot.data.dao.*
import com.paisapilot.data.entity.*
import com.paisapilot.domain.*
import com.paisapilot.domain.ports.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// --- Mappers ---

private fun UserProfileEntity.toDomain() = UserProfile(
    id = id,
    displayName = displayName,
    defaultCurrency = defaultCurrency,
    financialZoneId = ZoneId.of(financialZoneId),
    createdAt = Instant.ofEpochMilli(createdAt),
)

private fun UserProfile.toEntity() = UserProfileEntity(
    id = id,
    displayName = displayName,
    defaultCurrency = defaultCurrency,
    financialZoneId = financialZoneId.id,
    createdAt = createdAt.toEpochMilli(),
)

private fun AccountEntity.toDomain() = Account(
    id = id,
    profileId = profileId,
    name = name,
    type = AccountType.valueOf(type),
    providerName = providerName,
    currencyCode = currencyCode,
    openingBalancePaise = openingBalancePaise,
    openingBalanceCutoffAt = Instant.ofEpochMilli(openingBalanceCutoffAt),
    openingBalanceZoneId = ZoneId.of(openingBalanceZoneId),
    confirmedBalancePaise = confirmedBalancePaise,
    confirmedAt = confirmedAt?.let(Instant::ofEpochMilli),
    creditLimitPaise = creditLimitPaise,
    reportedAvailableCreditPaise = reportedAvailableCreditPaise,
    reportedAvailableCreditAt = reportedAvailableCreditAt?.let(Instant::ofEpochMilli),
    accountHint = accountHint,
    status = EntityStatus.valueOf(status),
    createdAt = Instant.ofEpochMilli(createdAt),
    archivedAt = archivedAt?.let(Instant::ofEpochMilli),
)

private fun Account.toEntity() = AccountEntity(
    id = id,
    profileId = profileId,
    name = name,
    type = type.name,
    providerName = providerName,
    currencyCode = currencyCode,
    openingBalancePaise = openingBalancePaise,
    openingBalanceCutoffAt = openingBalanceCutoffAt.toEpochMilli(),
    openingBalanceZoneId = openingBalanceZoneId.id,
    confirmedBalancePaise = confirmedBalancePaise,
    confirmedAt = confirmedAt?.toEpochMilli(),
    creditLimitPaise = creditLimitPaise,
    reportedAvailableCreditPaise = reportedAvailableCreditPaise,
    reportedAvailableCreditAt = reportedAvailableCreditAt?.toEpochMilli(),
    accountHint = accountHint,
    status = status.name,
    createdAt = createdAt.toEpochMilli(),
    archivedAt = archivedAt?.toEpochMilli(),
)

private fun PlannedIncomeEntity.toDomain() = PlannedIncome(
    id, profileId, name, notes, currencyCode, currentScheduleVersion,
    effectiveEndDate?.let(LocalDate::parse), EntityStatus.valueOf(status),
    Instant.ofEpochMilli(createdAt), archivedAt?.let(Instant::ofEpochMilli),
)
private fun PlannedIncome.toEntity() = PlannedIncomeEntity(
    id, profileId, name, notes, currencyCode, currentScheduleVersion,
    effectiveEndDate?.toString(), status.name, createdAt.toEpochMilli(), archivedAt?.toEpochMilli(),
)

private fun LiabilityEntity.toDomain() = Liability(
    id, profileId, name, notes, LiabilityType.valueOf(type), linkedAccountId,
    outstandingPaise, annualInterestRateBps, currencyCode, currentScheduleVersion,
    effectiveEndDate?.let(LocalDate::parse), EntityStatus.valueOf(status),
    Instant.ofEpochMilli(createdAt), archivedAt?.let(Instant::ofEpochMilli),
)
private fun Liability.toEntity() = LiabilityEntity(
    id, profileId, name, notes, type.name, linkedAccountId,
    outstandingPaise, annualInterestRateBps, currencyCode, currentScheduleVersion,
    effectiveEndDate?.toString(), status.name, createdAt.toEpochMilli(), archivedAt?.toEpochMilli(),
)

private fun PlannedExpenseEntity.toDomain() = PlannedExpense(
    id, profileId, name, notes, currencyCode, currentScheduleVersion,
    effectiveEndDate?.let(LocalDate::parse), EntityStatus.valueOf(status),
    Instant.ofEpochMilli(createdAt), archivedAt?.let(Instant::ofEpochMilli),
)
private fun PlannedExpense.toEntity() = PlannedExpenseEntity(
    id, profileId, name, notes, currencyCode, currentScheduleVersion,
    effectiveEndDate?.toString(), status.name, createdAt.toEpochMilli(), archivedAt?.toEpochMilli(),
)

private fun PlannedTransferEntity.toDomain() = PlannedTransfer(
    id, profileId, name, notes, currencyCode, currentScheduleVersion,
    effectiveEndDate?.let(LocalDate::parse), EntityStatus.valueOf(status),
    Instant.ofEpochMilli(createdAt), archivedAt?.let(Instant::ofEpochMilli),
)
private fun PlannedTransfer.toEntity() = PlannedTransferEntity(
    id, profileId, name, notes, currencyCode, currentScheduleVersion,
    effectiveEndDate?.toString(), status.name, createdAt.toEpochMilli(), archivedAt?.toEpochMilli(),
)

private fun ScheduleVersionSnapshotEntity.toDomain() = ScheduleVersionSnapshot(
    planType = PlanType.valueOf(planType),
    planId = planId,
    scheduleVersion = scheduleVersion,
    amountPaise = amountPaise,
    category = category,
    currencyCode = currencyCode,
    frequency = RecurrenceFrequency.valueOf(frequency),
    anchorDate = LocalDate.parse(anchorDate),
    anchorDay = anchorDay,
    anchorMonth = anchorMonth,
    effectiveFromDate = LocalDate.parse(effectiveFromDate),
    generationEnabled = generationEnabled,
    startLocalRecurrenceIndex = startLocalRecurrenceIndex,
    authorizedNewCount = authorizedNewCount,
    sourceAccountId = sourceAccountId,
    destinationAccountId = destinationAccountId,
    linkedAccountId = linkedAccountId,
    paymentAccountId = paymentAccountId,
    accountingRole = AccountingRole.valueOf(accountingRole),
    createdAt = Instant.ofEpochMilli(createdAt),
)

private fun ScheduleVersionSnapshot.toEntity() = ScheduleVersionSnapshotEntity(
    planType = planType.name,
    planId = planId,
    scheduleVersion = scheduleVersion,
    amountPaise = amountPaise,
    category = category,
    currencyCode = currencyCode,
    frequency = frequency.name,
    anchorDate = anchorDate.toString(),
    anchorDay = anchorDay,
    anchorMonth = anchorMonth,
    effectiveFromDate = effectiveFromDate.toString(),
    generationEnabled = generationEnabled,
    startLocalRecurrenceIndex = startLocalRecurrenceIndex,
    authorizedNewCount = authorizedNewCount,
    sourceAccountId = sourceAccountId,
    destinationAccountId = destinationAccountId,
    linkedAccountId = linkedAccountId,
    paymentAccountId = paymentAccountId,
    accountingRole = accountingRole.name,
    createdAt = createdAt.toEpochMilli(),
)

private fun PlannedOccurrenceEntity.toDomain() = PlannedOccurrence(
    id = id,
    planType = PlanType.valueOf(planType),
    planId = planId,
    scheduleVersion = scheduleVersion,
    contractualSequence = contractualSequence,
    recurrenceIndex = recurrenceIndex,
    dueDate = LocalDate.parse(dueDate),
    expectedAmountPaise = expectedAmountPaise,
    currencyCode = currencyCode,
    accountingRole = AccountingRole.valueOf(accountingRole),
    sourceAccountId = sourceAccountId,
    destinationAccountId = destinationAccountId,
    status = OccurrenceStatus.valueOf(status),
)

private fun PlannedOccurrence.toEntity(createdAt: Long) = PlannedOccurrenceEntity(
    id = id,
    planType = planType.name,
    planId = planId,
    scheduleVersion = scheduleVersion,
    contractualSequence = contractualSequence,
    recurrenceIndex = recurrenceIndex,
    dueDate = dueDate.toString(),
    expectedAmountPaise = expectedAmountPaise,
    currencyCode = currencyCode,
    accountingRole = accountingRole.name,
    sourceAccountId = sourceAccountId,
    destinationAccountId = destinationAccountId,
    status = status.name,
    createdAt = createdAt,
)

private fun TransferGroupEntity.toDomain() = TransferGroup(
    id = id,
    sourceAccountId = sourceAccountId,
    destinationAccountId = destinationAccountId,
    amountPaise = amountPaise ?: 0L,
    currencyCode = currencyCode,
    status = TransferStatus.valueOf(transferStatus),
    createdAt = Instant.ofEpochMilli(createdAt),
)

private fun TransferGroup.toEntity() = TransferGroupEntity(
    id = id,
    transferStatus = status.name,
    amountPaise = amountPaise,
    currencyCode = currencyCode,
    sourceAccountId = sourceAccountId,
    destinationAccountId = destinationAccountId,
    createdAt = createdAt.toEpochMilli(),
    cancelledAt = if (status == TransferStatus.CANCELLED) System.currentTimeMillis() else null,
)

private fun TransferCorrectionGroupEntity.toDomain() = TransferCorrectionGroup(
    id = id,
    reversesTransferGroupId = reversesTransferGroupId,
    sharedAmountPaise = sharedAmountPaise,
    currencyCode = currencyCode,
    createdAt = Instant.ofEpochMilli(createdAt),
)

private fun TransferCorrectionGroup.toEntity() = TransferCorrectionGroupEntity(
    id = id,
    reversesTransferGroupId = reversesTransferGroupId,
    sharedAmountPaise = sharedAmountPaise,
    currencyCode = currencyCode,
    createdAt = createdAt.toEpochMilli(),
)

private fun TransactionEntity.toDomain(
    transferGroupsById: Map<String, TransferGroupEntity>,
    correctionsById: Map<String, TransferCorrectionGroupEntity>,
) = Transaction(
    id = id,
    accountId = accountId,
    assignmentStatus = AssignmentStatus.valueOf(assignmentStatus),
    type = TransactionType.valueOf(type),
    direction = TransactionDirection.valueOf(direction),
    amountPaise = amountPaise,
    currencyCode = currencyCode,
    category = category,
    merchant = merchant,
    paymentRail = paymentRail,
    accountHint = accountHint,
    occurredAt = Instant.ofEpochMilli(occurredAt),
    occurredZoneId = ZoneId.of(occurredZoneId),
    source = TransactionSource.valueOf(source),
    sourceMessageId = sourceMessageId,
    confidence = confidence / 100.0,
    reviewed = reviewed,
    excludedFromSpending = excludedFromSpending,
    emiConversionLiabilityId = emiConversionLiabilityId,
    emiConversionMode = emiConversionMode?.let(EmiConversionMode::valueOf),
    emiConversionReversalTransactionId = emiConversionReversalTransactionId,
    emiChargeLiabilityId = emiChargeLiabilityId,
    conversionSourceTransactionId = conversionSourceTransactionId,
    originalTransactionId = originalTransactionId,
    transferGroupId = transferGroupId,
    transferStatus = transferGroupId?.let { transferGroupsById[it]?.transferStatus?.let(TransferStatus::valueOf) },
    correctionGroupId = correctionGroupId,
    reversesTransferGroupId = correctionGroupId?.let { correctionsById[it]?.reversesTransferGroupId },
    status = TransactionStatus.valueOf(status),
)

private fun Transaction.toEntity(createdAt: Long) = TransactionEntity(
    id = id,
    accountId = accountId,
    assignmentStatus = assignmentStatus.name,
    type = type.name,
    direction = direction.name,
    amountPaise = amountPaise,
    currencyCode = currencyCode,
    category = category,
    merchant = merchant,
    paymentRail = paymentRail,
    accountHint = accountHint,
    occurredAt = occurredAt.toEpochMilli(),
    occurredZoneId = occurredZoneId.id,
    source = source.name,
    sourceMessageId = sourceMessageId,
    confidence = (confidence * 100.0).toInt().coerceIn(0, 100),
    reviewed = reviewed,
    excludedFromSpending = excludedFromSpending,
    emiConversionLiabilityId = emiConversionLiabilityId,
    emiConversionMode = emiConversionMode?.name,
    emiConversionReversalTransactionId = emiConversionReversalTransactionId,
    emiChargeLiabilityId = emiChargeLiabilityId,
    conversionSourceTransactionId = conversionSourceTransactionId,
    originalTransactionId = originalTransactionId,
    transferGroupId = transferGroupId,
    correctionGroupId = correctionGroupId,
    status = status.name,
    createdAt = createdAt,
    deletedAt = if (status == TransactionStatus.DELETED_SOFT) createdAt else null,
)

private fun ReconciliationLinkEntity.toDomain() = ReconciliationLink(
    id = id,
    transactionId = transactionId,
    transferGroupId = transferGroupId,
    occurrenceId = occurrenceId,
    allocatedAmountPaise = allocatedAmountPaise,
    currencyCode = currencyCode,
    matchType = MatchType.valueOf(matchType),
    status = ReconciliationStatus.valueOf(status),
    confirmedAt = confirmedAt?.let(Instant::ofEpochMilli),
    voidedAt = voidedAt?.let(Instant::ofEpochMilli),
    notes = notes,
)

private fun ReconciliationLink.toEntity(createdAt: Long) = ReconciliationLinkEntity(
    id = id,
    transactionId = transactionId,
    transferGroupId = transferGroupId,
    occurrenceId = occurrenceId,
    allocatedAmountPaise = allocatedAmountPaise,
    currencyCode = currencyCode,
    matchType = matchType.name,
    status = status.name,
    confirmedAt = confirmedAt?.toEpochMilli(),
    notes = notes,
    createdAt = createdAt,
    voidedAt = voidedAt?.toEpochMilli(),
)

private fun FinancialGoalEntity.toDomain() = FinancialGoal(
    id = id,
    profileId = profileId,
    name = name,
    goalType = GoalType.valueOf(goalType),
    targetPaise = targetPaise,
    currencyCode = currencyCode,
    targetDate = targetDate?.let(LocalDate::parse),
    priority = priority,
    status = GoalStatus.valueOf(status),
)

private fun FinancialGoal.toEntity(createdAt: Long) = FinancialGoalEntity(
    id = id,
    profileId = profileId,
    name = name,
    goalType = goalType.name,
    targetPaise = targetPaise,
    currencyCode = currencyCode,
    targetDate = targetDate?.toString(),
    priority = priority,
    status = status.name,
    createdAt = createdAt,
    closedAt = if (status != GoalStatus.ACTIVE) createdAt else null,
)

private fun GoalAllocationEntity.toDomain() = GoalAllocation(
    id = id,
    goalId = goalId,
    allocationMode = AllocationMode.valueOf(allocationMode),
    accountId = accountId,
    allocatedPaise = allocatedPaise,
    currencyCode = currencyCode,
    externalLabel = externalLabel,
    externalAttestedAt = externalAttestedAt?.let(Instant::ofEpochMilli),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun GoalAllocation.toEntity() = GoalAllocationEntity(
    id = id,
    goalId = goalId,
    allocationMode = allocationMode.name,
    accountId = accountId,
    allocatedPaise = allocatedPaise,
    currencyCode = currencyCode,
    externalLabel = externalLabel,
    externalAttestedAt = externalAttestedAt?.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

// --- 6 Repository Adapters ---

class RoomProfileRepository(private val dao: ProfileDao) : ProfileRepository {
    override fun observeProfile(): Flow<UserProfile?> = dao.observeProfile().map { it?.toDomain() }
    override suspend fun getProfile(): UserProfile? = dao.getProfile()?.toDomain()
    override suspend fun saveProfile(profile: UserProfile) = dao.saveProfile(profile.toEntity())
    override suspend fun updateFinancialZoneId(zoneId: ZoneId) = dao.updateFinancialZoneId(zoneId.id)
}

class RoomAccountRepository(private val dao: AccountDao) : AccountRepository {
    override fun observeAllAccounts(): Flow<List<Account>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun getAllAccounts(): List<Account> = dao.getAll().map { it.toDomain() }
    override suspend fun getAccountById(id: String): Account? = dao.getById(id)?.toDomain()
    override suspend fun findAccountsByHint(hint: String): List<Account> = dao.findByHint(hint).map { it.toDomain() }
    override suspend fun insertAccount(account: Account) = dao.insert(account.toEntity())
    override suspend fun updateMetadata(account: Account) = dao.update(account.toEntity())
    override suspend fun updateAccountConfirmation(accountId: String, confirmedBalancePaise: Long?, confirmedAt: Instant?) =
        dao.updateConfirmation(accountId, confirmedBalancePaise, confirmedAt?.toEpochMilli())
    override suspend fun archiveAccount(accountId: String, archivedAt: Instant) =
        dao.archive(accountId, archivedAt.toEpochMilli())
}

class RoomPlanRepository(
    private val dao: PlanDao,
    private val timeProvider: TimeProvider,
) : PlanRepository {
    override fun observeIncomes(): Flow<List<PlannedIncome>> = dao.observeIncomes().map { it.map(PlannedIncomeEntity::toDomain) }
    override fun observeLiabilities(): Flow<List<Liability>> = dao.observeLiabilities().map { it.map(LiabilityEntity::toDomain) }
    override fun observeExpenses(): Flow<List<PlannedExpense>> = dao.observeExpenses().map { it.map(PlannedExpenseEntity::toDomain) }
    override fun observeTransfers(): Flow<List<PlannedTransfer>> = dao.observeTransfers().map { it.map(PlannedTransferEntity::toDomain) }
    override suspend fun getIncome(id: String): PlannedIncome? = dao.getIncome(id)?.toDomain()
    override suspend fun getLiability(id: String): Liability? = dao.getLiability(id)?.toDomain()
    override suspend fun getExpense(id: String): PlannedExpense? = dao.getExpense(id)?.toDomain()
    override suspend fun getTransfer(id: String): PlannedTransfer? = dao.getTransfer(id)?.toDomain()
    override suspend fun getAllIncomes(): List<PlannedIncome> = dao.getAllIncomes().map(PlannedIncomeEntity::toDomain)
    override suspend fun getAllLiabilities(): List<Liability> = dao.getAllLiabilities().map(LiabilityEntity::toDomain)
    override suspend fun getAllExpenses(): List<PlannedExpense> = dao.getAllExpenses().map(PlannedExpenseEntity::toDomain)
    override suspend fun getAllTransfers(): List<PlannedTransfer> = dao.getAllTransfers().map(PlannedTransferEntity::toDomain)
    override suspend fun insertIncome(income: PlannedIncome) = dao.insertIncome(income.toEntity())
    override suspend fun insertLiability(liability: Liability) = dao.insertLiability(liability.toEntity())
    override suspend fun insertExpense(expense: PlannedExpense) = dao.insertExpense(expense.toEntity())
    override suspend fun insertTransfer(transfer: PlannedTransfer) = dao.insertTransfer(transfer.toEntity())
    override suspend fun updateIncome(income: PlannedIncome) = dao.updateIncome(income.toEntity())
    override suspend fun updateLiability(liability: Liability) = dao.updateLiability(liability.toEntity())
    override suspend fun updateExpense(expense: PlannedExpense) = dao.updateExpense(expense.toEntity())
    override suspend fun updateTransfer(transfer: PlannedTransfer) = dao.updateTransfer(transfer.toEntity())
    override suspend fun getSnapshotsForPlan(planType: PlanType, planId: String): List<ScheduleVersionSnapshot> =
        dao.getSnapshotsForPlan(planType.name, planId).map(ScheduleVersionSnapshotEntity::toDomain)
    override suspend fun getSnapshot(planType: PlanType, planId: String, version: Int): ScheduleVersionSnapshot? =
        dao.getSnapshot(planType.name, planId, version)?.toDomain()
    override suspend fun insertSnapshot(snapshot: ScheduleVersionSnapshot) = dao.insertSnapshot(snapshot.toEntity())
    override fun observeOccurrences(): Flow<List<PlannedOccurrence>> = dao.observeOccurrences().map { it.map(PlannedOccurrenceEntity::toDomain) }
    override suspend fun getAllOccurrencesForPlan(planType: PlanType, planId: String): List<PlannedOccurrence> =
        dao.getAllOccurrencesForPlan(planType.name, planId).map(PlannedOccurrenceEntity::toDomain)
    override suspend fun getOccurrenceById(id: String): PlannedOccurrence? = dao.getOccurrenceById(id)?.toDomain()
    override suspend fun insertOccurrences(occurrences: List<PlannedOccurrence>) {
        val now = timeProvider.now().toEpochMilli()
        dao.insertOccurrences(occurrences.map { it.toEntity(now) })
    }
    override suspend fun updateOccurrenceStatus(occurrenceId: String, status: OccurrenceStatus) =
        dao.updateOccurrenceStatus(occurrenceId, status.name)

    override suspend fun hasActivePlanOrUnsettledOccurrenceForAccount(accountId: String): Boolean {
        val activeKeys = buildSet {
            dao.getAllIncomes().filter { it.status == "ACTIVE" }.forEach { add(Triple("INCOME", it.id, it.currentScheduleVersion)) }
            dao.getAllLiabilities().filter { it.status == "ACTIVE" }.forEach { add(Triple("LIABILITY", it.id, it.currentScheduleVersion)) }
            dao.getAllExpenses().filter { it.status == "ACTIVE" }.forEach { add(Triple("EXPENSE", it.id, it.currentScheduleVersion)) }
            dao.getAllTransfers().filter { it.status == "ACTIVE" }.forEach { add(Triple("TRANSFER", it.id, it.currentScheduleVersion)) }
        }
        val activeSnapHit = dao.getAllSnapshots().any { snap ->
            Triple(snap.planType, snap.planId, snap.scheduleVersion) in activeKeys &&
                (snap.sourceAccountId == accountId || snap.destinationAccountId == accountId ||
                    snap.linkedAccountId == accountId || snap.paymentAccountId == accountId)
        }
        if (activeSnapHit) return true
        return dao.getAllOccurrences().any { occ ->
            (occ.status == "EXPECTED" || occ.status == "PARTIAL" || occ.status == "SKIPPED") &&
                (occ.sourceAccountId == accountId || occ.destinationAccountId == accountId)
        }
    }
}

class RoomLedgerRepository(
    private val dao: LedgerDao,
    private val timeProvider: TimeProvider,
) : LedgerRepository {
    private suspend fun mapList(entities: List<TransactionEntity>): List<Transaction> {
        val tgMap = dao.getAllTransferGroups().associateBy { it.id }
        return entities.map { it.toDomain(tgMap, emptyMap()) }
    }

    override fun observePostedTransactions(): Flow<List<Transaction>> =
        dao.observePosted().map { mapList(it) }

    override suspend fun getAllTransactions(): List<Transaction> = mapList(dao.getAll())
    override suspend fun getTransactionById(id: String): Transaction? {
        val e = dao.getById(id) ?: return null
        val tgMap = dao.getAllTransferGroups().associateBy { it.id }
        return e.toDomain(tgMap, emptyMap())
    }
    override suspend fun getBySourceMessageId(source: TransactionSource, sourceMessageId: String): Transaction? {
        val e = dao.getBySourceMessageId(source.name, sourceMessageId) ?: return null
        val tgMap = dao.getAllTransferGroups().associateBy { it.id }
        return e.toDomain(tgMap, emptyMap())
    }
    override suspend fun getRefundsAndReversalsFor(txId: String): List<Transaction> = mapList(dao.getRefundsAndReversalsFor(txId))
    override suspend fun getConversionOffsetFor(purchaseId: String): Transaction? {
        val e = dao.getConversionOffsetFor(purchaseId) ?: return null
        return e.toDomain(emptyMap(), emptyMap())
    }
    override suspend fun getPurchasesReferencingReversal(txId: String): List<Transaction> = mapList(dao.getPurchasesReferencingReversal(txId))
    override suspend fun insertTransaction(tx: Transaction) = dao.insertTransaction(tx.toEntity(timeProvider.now().toEpochMilli()))
    override suspend fun updateTransaction(tx: Transaction) = dao.updateTransaction(tx.toEntity(timeProvider.now().toEpochMilli()))
    override suspend fun softDeleteTransaction(txId: String) = dao.softDelete(txId, timeProvider.now().toEpochMilli())
    override fun observeTransferGroups(): Flow<List<TransferGroup>> =
        dao.observeTransferGroups().map { list -> list.map(TransferGroupEntity::toDomain) }
    override suspend fun getTransferGroup(id: String): TransferGroup? = dao.getTransferGroup(id)?.toDomain()
    override suspend fun getTransactionsInTransferGroup(groupId: String): List<Transaction> =
        mapList(dao.getTransactionsInTransferGroup(groupId))
    override suspend fun upsertTransferGroup(group: TransferGroup) = dao.upsertTransferGroup(group.toEntity())
    override suspend fun getCorrectionGroupsFor(transferGroupId: String): List<TransferCorrectionGroup> =
        dao.getCorrectionGroupsFor(transferGroupId).map(TransferCorrectionGroupEntity::toDomain)
    override suspend fun insertCorrectionGroup(group: TransferCorrectionGroup) = dao.insertCorrectionGroup(group.toEntity())
}

class RoomReconciliationRepository(
    private val dao: ReconciliationDao,
    private val timeProvider: TimeProvider,
) : ReconciliationRepository {
    override fun observeConfirmedLinks(): Flow<List<ReconciliationLink>> =
        dao.observeConfirmed().map { list -> list.map(ReconciliationLinkEntity::toDomain) }
    override suspend fun getAllLinks(): List<ReconciliationLink> = dao.getAll().map(ReconciliationLinkEntity::toDomain)
    override suspend fun getLinkById(id: String): ReconciliationLink? = dao.getById(id)?.toDomain()
    override suspend fun getLinksForOccurrence(occurrenceId: String): List<ReconciliationLink> =
        dao.getForOccurrence(occurrenceId).map(ReconciliationLinkEntity::toDomain)
    override suspend fun getLinksForTransaction(transactionId: String): List<ReconciliationLink> =
        dao.getForTransaction(transactionId).map(ReconciliationLinkEntity::toDomain)
    override suspend fun getLinksForTransferGroup(transferGroupId: String): List<ReconciliationLink> =
        dao.getForTransferGroup(transferGroupId).map(ReconciliationLinkEntity::toDomain)
    override suspend fun insertLink(link: ReconciliationLink) = dao.insert(link.toEntity(timeProvider.now().toEpochMilli()))
    override suspend fun updateLink(link: ReconciliationLink) = dao.update(link.toEntity(timeProvider.now().toEpochMilli()))
}

class RoomGoalRepository(
    private val dao: GoalDao,
    private val timeProvider: TimeProvider,
) : GoalRepository {
    override fun observeGoals(): Flow<List<FinancialGoal>> = dao.observeGoals().map { it.map(FinancialGoalEntity::toDomain) }
    override fun observeAllocations(): Flow<List<GoalAllocation>> = dao.observeAllocations().map { it.map(GoalAllocationEntity::toDomain) }
    override suspend fun getAllGoals(): List<FinancialGoal> = dao.getAllGoals().map(FinancialGoalEntity::toDomain)
    override suspend fun getGoalById(id: String): FinancialGoal? = dao.getGoalById(id)?.toDomain()
    override suspend fun getActiveEmergencyFundGoal(): FinancialGoal? = dao.getActiveEmergencyFund()?.toDomain()
    override suspend fun getAllAllocations(): List<GoalAllocation> = dao.getAllAllocations().map(GoalAllocationEntity::toDomain)
    override suspend fun getActiveAccountLinkedAllocationsForAccount(accountId: String): List<GoalAllocation> =
        dao.getActiveAccountLinkedForAccount(accountId).map(GoalAllocationEntity::toDomain)
    override suspend fun insertGoal(goal: FinancialGoal) = dao.insertGoal(goal.toEntity(timeProvider.now().toEpochMilli()))
    override suspend fun updateGoalStatus(goalId: String, status: GoalStatus) {
        val closedAt = if (status != GoalStatus.ACTIVE) timeProvider.now().toEpochMilli() else null
        dao.updateGoalStatus(goalId, status.name, closedAt)
    }
    override suspend fun upsertAllocation(allocation: GoalAllocation) = dao.upsertAllocation(allocation.toEntity())
    override suspend fun deleteAllocation(allocationId: String) = dao.deleteAllocation(allocationId)
}

/**
 * Anti-tearing reactive assembler (`10-SYSTEM-ARCHITECTURE.md` §5):
 * listens to Room invalidation ticks + `dayTick`, performs one atomic `@Transaction`
 * snapshot read, and recomputes [FinancialSnapshot] off the main thread.
 */
class DashboardStateAssembler(
    private val db: PaisaPilotDatabase,
    private val timeProvider: TimeProvider,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val watchedTables = arrayOf(
        "user_profiles",
        "accounts",
        "transactions",
        "transfer_groups",
        "liabilities",
        "schedule_version_snapshots",
        "planned_occurrences",
        "financial_goals",
        "goal_allocations",
    )

    private fun invalidationTicks(): Flow<Unit> = callbackFlow {
        val observer = object : InvalidationTracker.Observer(watchedTables) {
            override fun onInvalidated(tables: Set<String>) {
                trySend(Unit)
            }
        }
        db.invalidationTracker.addObserver(observer)
        trySend(Unit) // Initial emission
        awaitClose { db.invalidationTracker.removeObserver(observer) }
    }

    fun observeSnapshot(dayTick: Flow<Unit>): Flow<DomainResult<FinancialSnapshot>> =
        merge(invalidationTicks(), dayTick)
            .conflate()
            .map {
                val raw = db.snapshotDao().loadAtomicSnapshot()
                val profile = raw.profile?.toDomain()
                    ?: return@map DomainResult.Err(DomainError.ProfileNotInitialized)
                val today = timeProvider.todayIn(profile.financialZoneId)
                val tgMap = raw.transferGroups.associateBy { it.id }
                FinancialIntelligenceEngine.computeSnapshot(
                    profile = profile,
                    today = today,
                    accounts = raw.accounts.map(AccountEntity::toDomain),
                    transactions = raw.transactions.map { it.toDomain(tgMap, emptyMap()) },
                    transferGroups = raw.transferGroups.map(TransferGroupEntity::toDomain),
                    liabilities = raw.liabilities.map(LiabilityEntity::toDomain),
                    snapshots = raw.snapshots.map(ScheduleVersionSnapshotEntity::toDomain),
                    occurrences = raw.occurrences.map(PlannedOccurrenceEntity::toDomain),
                    goals = raw.goals.map(FinancialGoalEntity::toDomain),
                    allocations = raw.allocations.map(GoalAllocationEntity::toDomain),
                )
            }
            .flowOn(defaultDispatcher)
}

