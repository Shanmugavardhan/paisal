package com.paisapilot.application

import com.paisapilot.domain.*
import com.paisapilot.domain.ports.*
import java.time.LocalDate
import java.util.UUID

/**
 * Plan & Liability Use Cases (#1–#7, Tx #1–#5 & Tx #13) implementing frozen
 * `09-FINANCIAL-DOMAIN-MODEL.md` v4.1 §5.2 & §5.3 (`DEF-DOM-115`–`DEF-DOM-172`).
 */

/** #1 CreateLiabilityWithScheduleUseCase — Tx #1 */
class CreateLiabilityWithScheduleUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val accountRepo: AccountRepository,
    private val planRepo: PlanRepository,
    private val timeProvider: TimeProvider,
) {
    suspend operator fun invoke(
        id: String = UUID.randomUUID().toString(),
        name: String,
        type: LiabilityType,
        frequency: RecurrenceFrequency,
        initialInstallmentCount: Int,
        installmentPaise: Long,
        firstDueDate: LocalDate,
        linkedAccountId: String? = null,
        paymentAccountId: String? = null,
        outstandingPaise: Long? = null,
        annualInterestRateBps: Int? = null,
        currencyCode: String = DomainValidators.CORE_V1_CURRENCY,
        notes: String? = null,
    ): DomainResult<Liability> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        DomainValidators.validatePositiveAmount(installmentPaise, "Liability.installmentPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        DomainValidators.validateCurrency(currencyCode, profile.defaultCurrency).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        if (initialInstallmentCount < 1) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("initialInstallmentCount must be >= 1"))
        }
        if (frequency == RecurrenceFrequency.ONCE && initialInstallmentCount != 1) {
            return@inTransactionResult DomainResult.Err(DomainError.OnceLiabilityMustHaveSingleInstallment(initialInstallmentCount))
        }
        if (linkedAccountId != null) {
            if (type != LiabilityType.EMI) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiReference("linkedAccountId requires type == EMI"))
            }
            if (frequency != RecurrenceFrequency.MONTHLY) {
                return@inTransactionResult DomainResult.Err(DomainError.CardEmiMustBeMonthly(frequency))
            }
            if (paymentAccountId != null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiReference("Card EMI must have paymentAccountId = null"))
            }
            val card = accountRepo.getAccountById(linkedAccountId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", linkedAccountId))
            if (card.type != AccountType.CREDIT_CARD || card.status != EntityStatus.ACTIVE) {
                return@inTransactionResult DomainResult.Err(DomainError.EmiAccountMismatch("linkedAccountId must be an active CREDIT_CARD"))
            }
        } else if (paymentAccountId != null) {
            val pay = accountRepo.getAccountById(paymentAccountId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", paymentAccountId))
            if (!pay.isLiquid || pay.status != EntityStatus.ACTIVE) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidTypeDirection("paymentAccountId must be an active liquid account"))
            }
        }

        val roleRes = RecurrenceEngine.resolveAccountingRole(PlanType.LIABILITY, linkedAccountId, type)
        if (roleRes is DomainResult.Err) return@inTransactionResult roleRes
        val role = (roleRes as DomainResult.Ok).value

        val anchorDay = firstDueDate.dayOfMonth
        val anchorMonth = if (frequency == RecurrenceFrequency.YEARLY) firstDueDate.monthValue else null
        RecurrenceEngine.validateAnchor(frequency, firstDueDate, anchorDay, anchorMonth).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }

        val now = timeProvider.now()
        val liability = Liability(
            id = id,
            profileId = profile.id,
            name = name.trim(),
            notes = notes,
            type = type,
            linkedAccountId = linkedAccountId,
            outstandingPaise = outstandingPaise,
            annualInterestRateBps = annualInterestRateBps,
            currencyCode = currencyCode,
            currentScheduleVersion = 1,
            effectiveEndDate = null,
            status = EntityStatus.ACTIVE,
            createdAt = now,
        )
        val snapshot = ScheduleVersionSnapshot(
            planType = PlanType.LIABILITY,
            planId = id,
            scheduleVersion = 1,
            amountPaise = installmentPaise,
            currencyCode = currencyCode,
            frequency = frequency,
            anchorDate = firstDueDate,
            anchorDay = anchorDay,
            anchorMonth = anchorMonth,
            effectiveFromDate = firstDueDate,
            generationEnabled = true,
            startLocalRecurrenceIndex = 0,
            authorizedNewCount = initialInstallmentCount,
            linkedAccountId = linkedAccountId,
            paymentAccountId = paymentAccountId,
            accountingRole = role,
            createdAt = now,
        )
        val occurrences = (0 until initialInstallmentCount).map { k ->
            val due = RecurrenceEngine.computedDueDate(snapshot, k)
            PlannedOccurrence(
                id = UUID.randomUUID().toString(),
                planType = PlanType.LIABILITY,
                planId = id,
                scheduleVersion = 1,
                contractualSequence = k,
                recurrenceIndex = k,
                dueDate = due,
                expectedAmountPaise = installmentPaise,
                currencyCode = currencyCode,
                accountingRole = role,
                sourceAccountId = if (role == AccountingRole.LIABILITY_DIRECT_PAYMENT) paymentAccountId else null,
                destinationAccountId = if (role == AccountingRole.CARD_EMI_CHARGE) linkedAccountId else null,
                status = OccurrenceStatus.EXPECTED,
            )
        }
        planRepo.insertLiability(liability)
        planRepo.insertSnapshot(snapshot)
        planRepo.insertOccurrences(occurrences)
        DomainResult.Ok(liability)
    }
}

/** #2 CreateNonLiabilityPlanUseCase — Tx #2 (`DEF-DOM-124`). */
class CreateNonLiabilityPlanUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val planRepo: PlanRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun createIncome(
        id: String = UUID.randomUUID().toString(),
        name: String,
        amountPaise: Long,
        frequency: RecurrenceFrequency,
        anchorDate: LocalDate,
        targetAccountId: String? = null,
        notes: String? = null,
    ): DomainResult<PlannedIncome> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        DomainValidators.validatePositiveAmount(amountPaise, "PlannedIncome.amountPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val anchorDay = anchorDate.dayOfMonth
        val anchorMonth = if (frequency == RecurrenceFrequency.YEARLY) anchorDate.monthValue else null
        RecurrenceEngine.validateAnchor(frequency, anchorDate, anchorDay, anchorMonth).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val now = timeProvider.now()
        val plan = PlannedIncome(id, profile.id, name.trim(), notes, profile.defaultCurrency, 1, null, EntityStatus.ACTIVE, now)
        val snap = ScheduleVersionSnapshot(
            planType = PlanType.INCOME,
            planId = id,
            scheduleVersion = 1,
            amountPaise = amountPaise,
            currencyCode = profile.defaultCurrency,
            frequency = frequency,
            anchorDate = anchorDate,
            anchorDay = anchorDay,
            anchorMonth = anchorMonth,
            effectiveFromDate = anchorDate,
            destinationAccountId = targetAccountId,
            accountingRole = AccountingRole.INCOME_INFLOW,
            createdAt = now,
        )
        planRepo.insertIncome(plan)
        planRepo.insertSnapshot(snap)
        if (frequency == RecurrenceFrequency.ONCE) {
            planRepo.insertOccurrences(listOf(buildNonLiabilityOccurrence(snap, 0, anchorDate)))
        }
        DomainResult.Ok(plan)
    }

    suspend fun createExpense(
        id: String = UUID.randomUUID().toString(),
        name: String,
        category: String,
        amountPaise: Long,
        frequency: RecurrenceFrequency,
        anchorDate: LocalDate,
        sourceAccountId: String? = null,
        notes: String? = null,
    ): DomainResult<PlannedExpense> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        DomainValidators.validatePositiveAmount(amountPaise, "PlannedExpense.amountPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val anchorDay = anchorDate.dayOfMonth
        val anchorMonth = if (frequency == RecurrenceFrequency.YEARLY) anchorDate.monthValue else null
        RecurrenceEngine.validateAnchor(frequency, anchorDate, anchorDay, anchorMonth).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val now = timeProvider.now()
        val plan = PlannedExpense(id, profile.id, name.trim(), notes, profile.defaultCurrency, 1, null, EntityStatus.ACTIVE, now)
        val snap = ScheduleVersionSnapshot(
            planType = PlanType.EXPENSE,
            planId = id,
            scheduleVersion = 1,
            amountPaise = amountPaise,
            category = category,
            currencyCode = profile.defaultCurrency,
            frequency = frequency,
            anchorDate = anchorDate,
            anchorDay = anchorDay,
            anchorMonth = anchorMonth,
            effectiveFromDate = anchorDate,
            sourceAccountId = sourceAccountId,
            accountingRole = AccountingRole.EXPENSE_OUTFLOW,
            createdAt = now,
        )
        planRepo.insertExpense(plan)
        planRepo.insertSnapshot(snap)
        if (frequency == RecurrenceFrequency.ONCE) {
            planRepo.insertOccurrences(listOf(buildNonLiabilityOccurrence(snap, 0, anchorDate)))
        }
        DomainResult.Ok(plan)
    }

    suspend fun createTransfer(
        id: String = UUID.randomUUID().toString(),
        name: String,
        sourceAccountId: String,
        destinationAccountId: String,
        amountPaise: Long,
        frequency: RecurrenceFrequency,
        anchorDate: LocalDate,
        notes: String? = null,
    ): DomainResult<PlannedTransfer> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        DomainValidators.validatePositiveAmount(amountPaise, "PlannedTransfer.amountPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        if (sourceAccountId == destinationAccountId) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidTransferGroup("PlannedTransfer source and destination must differ"))
        }
        val anchorDay = anchorDate.dayOfMonth
        val anchorMonth = if (frequency == RecurrenceFrequency.YEARLY) anchorDate.monthValue else null
        RecurrenceEngine.validateAnchor(frequency, anchorDate, anchorDay, anchorMonth).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val now = timeProvider.now()
        val plan = PlannedTransfer(id, profile.id, name.trim(), notes, profile.defaultCurrency, 1, null, EntityStatus.ACTIVE, now)
        val snap = ScheduleVersionSnapshot(
            planType = PlanType.TRANSFER,
            planId = id,
            scheduleVersion = 1,
            amountPaise = amountPaise,
            currencyCode = profile.defaultCurrency,
            frequency = frequency,
            anchorDate = anchorDate,
            anchorDay = anchorDay,
            anchorMonth = anchorMonth,
            effectiveFromDate = anchorDate,
            sourceAccountId = sourceAccountId,
            destinationAccountId = destinationAccountId,
            accountingRole = AccountingRole.PLANNED_TRANSFER,
            createdAt = now,
        )
        planRepo.insertTransfer(plan)
        planRepo.insertSnapshot(snap)
        if (frequency == RecurrenceFrequency.ONCE) {
            planRepo.insertOccurrences(listOf(buildNonLiabilityOccurrence(snap, 0, anchorDate)))
        }
        DomainResult.Ok(plan)
    }
}

private fun buildNonLiabilityOccurrence(
    snap: ScheduleVersionSnapshot,
    k: Int,
    dueDate: LocalDate,
): PlannedOccurrence = PlannedOccurrence(
    id = UUID.randomUUID().toString(),
    planType = snap.planType,
    planId = snap.planId,
    scheduleVersion = snap.scheduleVersion,
    contractualSequence = null,
    recurrenceIndex = k,
    dueDate = dueDate,
    expectedAmountPaise = snap.amountPaise,
    currencyCode = snap.currencyCode,
    accountingRole = snap.accountingRole,
    sourceAccountId = snap.sourceAccountId,
    destinationAccountId = snap.destinationAccountId,
    status = OccurrenceStatus.EXPECTED,
)

/**
 * #3 AdjustLiabilityScheduleUseCase — Tx #3.
 * Exhaustive, mutually exclusive 8-row decision table (`DEF-DOM-146`–`172`).
 */
class AdjustLiabilityScheduleUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend operator fun invoke(
        liabilityId: String,
        targetUnsettledCount: Int,
        newStartDate: LocalDate? = null,
        newFrequency: RecurrenceFrequency? = null,
    ): DomainResult<Liability> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        val today = timeProvider.todayIn(profile.financialZoneId)
        val liability = planRepo.getLiability(liabilityId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Liability", liabilityId))
        val allSnaps = planRepo.getSnapshotsForPlan(PlanType.LIABILITY, liabilityId)
        val currentSnap = allSnaps.firstOrNull { it.scheduleVersion == liability.currentScheduleVersion }
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("ScheduleVersionSnapshot", "${liabilityId}@${liability.currentScheduleVersion}"))
        val allOccs = planRepo.getAllOccurrencesForPlan(PlanType.LIABILITY, liabilityId)

        val confirmedOccIds = allOccs.filter { occ ->
            reconRepo.getLinksForOccurrence(occ.id).any { it.status == ReconciliationStatus.CONFIRMED }
        }.map { it.id }.toSet()

        val eligibleFuture = allOccs.filter {
            it.status == OccurrenceStatus.EXPECTED &&
                !it.dueDate.isBefore(today) &&
                it.id !in confirmedOccIds
        }.sortedByDescending { it.dueDate }

        val preservedUnsettled = allOccs.filter {
            it.status == OccurrenceStatus.PARTIAL ||
                it.status == OccurrenceStatus.SKIPPED ||
                (it.status == OccurrenceStatus.EXPECTED && (it.dueDate.isBefore(today) || it.id in confirmedOccIds))
        }
        val retainedAll = allOccs.filter { it.status != OccurrenceStatus.CANCELLED }

        val p = preservedUnsettled.size
        val e = eligibleFuture.size
        val c = p + e
        val t = targetUnsettledCount
        val freqChanged = newFrequency != null && newFrequency != currentSnap.frequency
        val effectiveFreq = newFrequency ?: currentSnap.frequency

        // Pre-mutation validations
        if (t < p) return@inTransactionResult DomainResult.Err(DomainError.TargetBelowPreservedFloor(t, p))
        if (newFrequency != null && newFrequency == currentSnap.frequency) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidParameterCombination("newFrequency equals current frequency"))
        }
        if (liability.linkedAccountId != null && effectiveFreq != RecurrenceFrequency.MONTHLY) {
            return@inTransactionResult DomainResult.Err(DomainError.CardEmiMustBeMonthly(effectiveFreq))
        }
        if (effectiveFreq == RecurrenceFrequency.ONCE && t != 1) {
            return@inTransactionResult DomainResult.Err(DomainError.OnceLiabilityMustHaveSingleInstallment(t))
        }
        if (c > 0 && t == 0 && freqChanged) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidFrequencyChangeToZero())
        }
        if (c == 0 && t == 0 && freqChanged) {
            return@inTransactionResult DomainResult.Err(DomainError.FrequencyChangeRequiresPositiveTarget())
        }
        if (currentSnap.frequency == RecurrenceFrequency.ONCE && c == 0 && effectiveFreq == RecurrenceFrequency.ONCE) {
            return@inTransactionResult DomainResult.Err(DomainError.SettledOnceLiabilityCannotExtend(liabilityId))
        }

        val now = timeProvider.now()
        val nextVersion = liability.currentScheduleVersion + 1
        var nextSeq = RecurrenceEngine.nextContractualSequence(allOccs)

        // Case 0: No-op
        if (t == c && !freqChanged) {
            if (newStartDate != null || newFrequency != null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidParameterCombination("No-op forbids newStartDate/newFrequency"))
            }
            return@inTransactionResult DomainResult.Ok(liability)
        }

        // Case 1: Pure reduce
        if (t < c && !freqChanged) {
            if (newStartDate != null || newFrequency != null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidParameterCombination("Case 1 forbids newStartDate/newFrequency"))
            }
            val toCancel = eligibleFuture.take(c - t)
            toCancel.forEach { occ -> cancelOccurrenceAndVoidPending(occ.id, now, planRepo, reconRepo) }
            val newSnap = currentSnap.copy(
                scheduleVersion = nextVersion,
                effectiveFromDate = today,
                generationEnabled = false,
                startLocalRecurrenceIndex = 0,
                authorizedNewCount = 0,
                createdAt = now,
            )
            val updated = liability.copy(currentScheduleVersion = nextVersion)
            planRepo.insertSnapshot(newSnap)
            planRepo.updateLiability(updated)
            return@inTransactionResult DomainResult.Ok(updated)
        }

        // Case 2: Pure increase (0 < C < T && !freqChanged)
        if (c > 0 && t > c && !freqChanged) {
            if (newStartDate != null || newFrequency != null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidParameterCombination("Case 2 forbids newStartDate/newFrequency"))
            }
            val lastOcc = retainedAll.maxByOrNull { it.contractualSequence ?: -1 }
                ?: return@inTransactionResult DomainResult.Err(DomainError.InvalidParameterCombination("Expected non-empty retained occurrences"))
            val addCount = t - c
            val startIdx = RecurrenceEngine.nextLocalIdx(
                currentSnapshot = currentSnap,
                allSnapshotsForPlan = allSnaps,
                allOccurrencesForPlan = allOccs,
                lastOccDueDate = lastOcc.dueDate,
                effectiveFromDate = today,
            )
            val newSnap = currentSnap.copy(
                scheduleVersion = nextVersion,
                effectiveFromDate = today,
                generationEnabled = true,
                startLocalRecurrenceIndex = startIdx,
                authorizedNewCount = addCount,
                createdAt = now,
            )
            val retainedDates = retainedAll.map { it.dueDate }.toSet()
            val derivedEnd = liability.effectiveEndDate
            val newOccs = mutableListOf<PlannedOccurrence>()
            for (offset in 0 until addCount) {
                val k = startIdx + offset
                val due = RecurrenceEngine.computedDueDate(newSnap, k)
                if (!RecurrenceEngine.isWithinInterval(due, newSnap.effectiveFromDate, derivedEnd)) {
                    return@inTransactionResult DomainResult.Err(DomainError.QuotaOutOfInterval(due, newSnap.effectiveFromDate, derivedEnd))
                }
                if (due in retainedDates) {
                    return@inTransactionResult DomainResult.Err(DomainError.OccurrenceDateCollision(due))
                }
                newOccs.add(
                    PlannedOccurrence(
                        id = UUID.randomUUID().toString(),
                        planType = PlanType.LIABILITY,
                        planId = liabilityId,
                        scheduleVersion = nextVersion,
                        contractualSequence = nextSeq++,
                        recurrenceIndex = k,
                        dueDate = due,
                        expectedAmountPaise = newSnap.amountPaise,
                        currencyCode = newSnap.currencyCode,
                        accountingRole = newSnap.accountingRole,
                        sourceAccountId = if (newSnap.accountingRole == AccountingRole.LIABILITY_DIRECT_PAYMENT) newSnap.paymentAccountId else null,
                        destinationAccountId = if (newSnap.accountingRole == AccountingRole.CARD_EMI_CHARGE) newSnap.linkedAccountId else null,
                        status = OccurrenceStatus.EXPECTED,
                    ),
                )
            }
            val updated = liability.copy(currentScheduleVersion = nextVersion)
            planRepo.insertSnapshot(newSnap)
            planRepo.insertOccurrences(newOccs)
            planRepo.updateLiability(updated)
            return@inTransactionResult DomainResult.Ok(updated)
        }

        // Case 3 (C == 0 && T > 0) and Cases 4a–4c (C > 0 && T > 0 && freqChanged)
        if (newStartDate == null) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidParameterCombination("newStartDate is REQUIRED for Cases 3 & 4a-4c"))
        }
        val boundary = retainedAll.maxOfOrNull { it.dueDate }
        if (boundary != null) {
            if (!newStartDate.isAfter(boundary)) {
                return@inTransactionResult DomainResult.Err(DomainError.StartDateBeforeLastOccurrence(newStartDate, boundary))
            }
        } else {
            if (newStartDate.isBefore(today)) {
                return@inTransactionResult DomainResult.Err(DomainError.StartDateBeforeLastOccurrence(newStartDate, today))
            }
        }

        val cancelList = if (c > 0) eligibleFuture else emptyList()
        val cancelIds = cancelList.map { it.id }.toSet()
        val survivingDates = retainedAll.filter { it.id !in cancelIds }.map { it.dueDate }.toSet()
        val newCount = if (c == 0) t else (t - p)

        val anchorDay = newStartDate.dayOfMonth
        val anchorMonth = if (effectiveFreq == RecurrenceFrequency.YEARLY) newStartDate.monthValue else null
        val newSnap = currentSnap.copy(
            scheduleVersion = nextVersion,
            frequency = effectiveFreq,
            anchorDate = newStartDate,
            anchorDay = anchorDay,
            anchorMonth = anchorMonth,
            effectiveFromDate = newStartDate,
            generationEnabled = true,
            startLocalRecurrenceIndex = 0,
            authorizedNewCount = newCount,
            createdAt = now,
        )
        val derivedEnd = liability.effectiveEndDate
        val newOccs = mutableListOf<PlannedOccurrence>()
        for (k in 0 until newCount) {
            val due = RecurrenceEngine.computedDueDate(newSnap, k)
            if (!RecurrenceEngine.isWithinInterval(due, newSnap.effectiveFromDate, derivedEnd)) {
                return@inTransactionResult DomainResult.Err(DomainError.QuotaOutOfInterval(due, newSnap.effectiveFromDate, derivedEnd))
            }
            if (due in survivingDates) {
                return@inTransactionResult DomainResult.Err(DomainError.OccurrenceDateCollision(due))
            }
            newOccs.add(
                PlannedOccurrence(
                    id = UUID.randomUUID().toString(),
                    planType = PlanType.LIABILITY,
                    planId = liabilityId,
                    scheduleVersion = nextVersion,
                    contractualSequence = nextSeq++,
                    recurrenceIndex = k,
                    dueDate = due,
                    expectedAmountPaise = newSnap.amountPaise,
                    currencyCode = newSnap.currencyCode,
                    accountingRole = newSnap.accountingRole,
                    sourceAccountId = if (newSnap.accountingRole == AccountingRole.LIABILITY_DIRECT_PAYMENT) newSnap.paymentAccountId else null,
                    destinationAccountId = if (newSnap.accountingRole == AccountingRole.CARD_EMI_CHARGE) newSnap.linkedAccountId else null,
                    status = OccurrenceStatus.EXPECTED,
                ),
            )
        }

        cancelList.forEach { cancelOccurrenceAndVoidPending(it.id, now, planRepo, reconRepo) }
        val updated = liability.copy(currentScheduleVersion = nextVersion)
        planRepo.insertSnapshot(newSnap)
        planRepo.insertOccurrences(newOccs)
        planRepo.updateLiability(updated)
        DomainResult.Ok(updated)
    }
}

/** #4 EditLiabilityOrdinaryFieldUseCase — Tx #4 (`DEF-DOM-162`, `DEF-DOM-170`, Section 5.3 Errata). */
class EditLiabilityOrdinaryFieldUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun editInstallmentOrPaymentAccount(
        liabilityId: String,
        newInstallmentPaise: Long? = null,
        newPaymentAccountId: String? = null,
    ): DomainResult<Liability> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        val today = timeProvider.todayIn(profile.financialZoneId)
        val liability = planRepo.getLiability(liabilityId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Liability", liabilityId))
        val currentSnap = planRepo.getSnapshot(PlanType.LIABILITY, liabilityId, liability.currentScheduleVersion)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("ScheduleVersionSnapshot", liabilityId))
        if (newInstallmentPaise != null) {
            DomainValidators.validatePositiveAmount(newInstallmentPaise, "installmentPaise").let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
        }
        if (liability.linkedAccountId != null && newPaymentAccountId != null) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiReference("Card EMI paymentAccountId must remain null"))
        }

        val allOccs = planRepo.getAllOccurrencesForPlan(PlanType.LIABILITY, liabilityId)
        val confirmedOccIds = allOccs.filter { occ ->
            reconRepo.getLinksForOccurrence(occ.id).any { it.status == ReconciliationStatus.CONFIRMED }
        }.map { it.id }.toSet()

        val eligibleFuture = allOccs.filter {
            it.status == OccurrenceStatus.EXPECTED &&
                !it.dueDate.isBefore(today) &&
                it.id !in confirmedOccIds
        }.sortedBy { it.dueDate }

        // Section 5.3 Errata 1: Widen interleaving guard from CONFIRMED-linked to ALL of R!
        if (eligibleFuture.isNotEmpty()) {
            val minReplacedDue = eligibleFuture.minOf { it.dueDate }
            val eligibleIds = eligibleFuture.map { it.id }.toSet()
            val interleaved = allOccs.firstOrNull {
                it.status != OccurrenceStatus.CANCELLED &&
                    it.id !in eligibleIds &&
                    it.dueDate.isAfter(minReplacedDue)
            }
            if (interleaved != null) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.InterleavedRetainedOccurrence(minReplacedDue, interleaved.dueDate),
                )
            }
        }

        val now = timeProvider.now()
        val nextVersion = liability.currentScheduleVersion + 1
        val amount = newInstallmentPaise ?: currentSnap.amountPaise
        val payAcc = if (liability.linkedAccountId == null) (newPaymentAccountId ?: currentSnap.paymentAccountId) else null

        // Section 5.3 Errata 2: generationEnabled = false, authorizedNewCount = 0 on eager in-place replacements
        val newSnap = currentSnap.copy(
            scheduleVersion = nextVersion,
            amountPaise = amount,
            paymentAccountId = payAcc,
            effectiveFromDate = today,
            generationEnabled = false,
            startLocalRecurrenceIndex = 0,
            authorizedNewCount = 0,
            createdAt = now,
        )
        var nextSeq = RecurrenceEngine.nextContractualSequence(allOccs)
        val replacements = eligibleFuture.mapIndexed { idx, old ->
            cancelOccurrenceAndVoidPending(old.id, now, planRepo, reconRepo)
            PlannedOccurrence(
                id = UUID.randomUUID().toString(),
                planType = PlanType.LIABILITY,
                planId = liabilityId,
                scheduleVersion = nextVersion,
                contractualSequence = nextSeq++,
                recurrenceIndex = idx,
                dueDate = old.dueDate, // Exact in-place date preservation (`DEF-DOM-170`)!
                expectedAmountPaise = amount,
                currencyCode = newSnap.currencyCode,
                accountingRole = newSnap.accountingRole,
                sourceAccountId = if (newSnap.accountingRole == AccountingRole.LIABILITY_DIRECT_PAYMENT) payAcc else null,
                destinationAccountId = if (newSnap.accountingRole == AccountingRole.CARD_EMI_CHARGE) newSnap.linkedAccountId else null,
                status = OccurrenceStatus.EXPECTED,
            )
        }

        val updated = liability.copy(currentScheduleVersion = nextVersion)
        planRepo.insertSnapshot(newSnap)
        planRepo.insertOccurrences(replacements)
        planRepo.updateLiability(updated)
        DomainResult.Ok(updated)
    }
}

/** #5 EditNonLiabilityPlanUseCase — Tx #13 (`DEF-DOM-111`, `DEF-DOM-118`, `DEF-DOM-126`, `DEF-DOM-130`). */
class EditNonLiabilityPlanUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun updateDisplayOnlyExpense(expenseId: String, name: String, notes: String?): DomainResult<PlannedExpense> =
        txRunner.inTransactionResult {
            val exp = planRepo.getExpense(expenseId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("PlannedExpense", expenseId))
            val updated = exp.copy(name = name.trim(), notes = notes)
            planRepo.updateExpense(updated)
            DomainResult.Ok(updated)
        }

    suspend fun editExpenseSchedule(
        expenseId: String,
        newAmountPaise: Long? = null,
        newCategory: String? = null,
        newAnchorDate: LocalDate? = null,
        newFrequency: RecurrenceFrequency? = null,
        newSourceAccountId: String? = null,
    ): DomainResult<PlannedExpense> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        val today = timeProvider.todayIn(profile.financialZoneId)
        val exp = planRepo.getExpense(expenseId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("PlannedExpense", expenseId))
        val curSnap = planRepo.getSnapshot(PlanType.EXPENSE, expenseId, exp.currentScheduleVersion)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("ScheduleVersionSnapshot", expenseId))
        val allOccs = planRepo.getAllOccurrencesForPlan(PlanType.EXPENSE, expenseId)

        // Overdue ONCE reschedule blocked (`DEF-DOM-130`)
        if (curSnap.frequency == RecurrenceFrequency.ONCE && newAnchorDate != null) {
            val overdueOnce = allOccs.firstOrNull { it.status == OccurrenceStatus.EXPECTED && it.dueDate.isBefore(today) }
            if (overdueOnce != null) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.OccurrenceNotReconcilable("Overdue ONCE occurrence on ${overdueOnce.dueDate} must be resolved first"),
                )
            }
        }

        val amount = newAmountPaise ?: curSnap.amountPaise
        DomainValidators.validatePositiveAmount(amount, "PlannedExpense.amountPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val freq = newFrequency ?: curSnap.frequency
        val anchor = newAnchorDate ?: curSnap.anchorDate
        val effectiveFrom = if (freq == RecurrenceFrequency.ONCE) anchor else today

        // Cross-version collision check against un-cancellable occurrences (`DEF-DOM-118`)
        if (freq == RecurrenceFrequency.ONCE) {
            val confirmedOccIds = allOccs.filter { occ ->
                reconRepo.getLinksForOccurrence(occ.id).any { it.status == ReconciliationStatus.CONFIRMED }
            }.map { it.id }.toSet()
            val collision = allOccs.firstOrNull {
                it.status != OccurrenceStatus.CANCELLED &&
                    it.dueDate == anchor &&
                    (it.status != OccurrenceStatus.EXPECTED || it.dueDate.isBefore(today) || it.id in confirmedOccIds)
            }
            if (collision != null) {
                return@inTransactionResult DomainResult.Err(DomainError.OccurrenceDateCollision(anchor))
            }
        }

        val now = timeProvider.now()
        val nextVersion = exp.currentScheduleVersion + 1
        val newSnap = curSnap.copy(
            scheduleVersion = nextVersion,
            amountPaise = amount,
            category = newCategory ?: curSnap.category,
            frequency = freq,
            anchorDate = anchor,
            anchorDay = anchor.dayOfMonth,
            anchorMonth = if (freq == RecurrenceFrequency.YEARLY) anchor.monthValue else null,
            effectiveFromDate = effectiveFrom,
            sourceAccountId = newSourceAccountId ?: curSnap.sourceAccountId,
            createdAt = now,
        )

        // Cancel ONLY eligible future EXPECTED (`dueDate >= today`, no CONFIRMED links)
        allOccs.filter { occ ->
            occ.status == OccurrenceStatus.EXPECTED &&
                !occ.dueDate.isBefore(today) &&
                reconRepo.getLinksForOccurrence(occ.id).none { it.status == ReconciliationStatus.CONFIRMED }
        }.forEach { cancelOccurrenceAndVoidPending(it.id, now, planRepo, reconRepo) }

        val updated = exp.copy(currentScheduleVersion = nextVersion)
        planRepo.insertSnapshot(newSnap)
        if (freq == RecurrenceFrequency.ONCE) {
            planRepo.insertOccurrences(listOf(buildNonLiabilityOccurrence(newSnap, 0, anchor)))
        }
        planRepo.updateExpense(updated)
        DomainResult.Ok(updated)
    }
}

/** #6 MaterializeRecurringPlansUseCase — Idempotent horizon generator (`DEF-DOM-094`, `DEF-DOM-095`, `DEF-DOM-124`). */
class MaterializeRecurringPlansUseCase(
    private val txRunner: TransactionRunner,
    private val planRepo: PlanRepository,
) {
    suspend operator fun invoke(
        planType: PlanType,
        planId: String,
        horizonEndInclusive: LocalDate,
    ): DomainResult<List<PlannedOccurrence>> = txRunner.inTransactionResult {
        if (planType == PlanType.LIABILITY) {
            return@inTransactionResult DomainResult.Ok(emptyList()) // Liabilities are eagerly materialized!
        }
        val parentEnd = when (planType) {
            PlanType.INCOME -> planRepo.getIncome(planId)?.effectiveEndDate
            PlanType.EXPENSE -> planRepo.getExpense(planId)?.effectiveEndDate
            PlanType.TRANSFER -> planRepo.getTransfer(planId)?.effectiveEndDate
            PlanType.LIABILITY -> null
        }
        val snaps = planRepo.getSnapshotsForPlan(planType, planId)
        val existing = planRepo.getAllOccurrencesForPlan(planType, planId)
        val occupiedDates = existing.filter { it.status != OccurrenceStatus.CANCELLED }.map { it.dueDate }.toMutableSet()
        val existingVersionKeys = existing.map { it.scheduleVersion to it.recurrenceIndex }.toMutableSet()
        val created = mutableListOf<PlannedOccurrence>()

        for (snap in snaps) {
            if (!snap.generationEnabled || snap.frequency == RecurrenceFrequency.ONCE) continue
            val derivedEnd = RecurrenceEngine.derivedEndDate(snap, snaps, parentEnd)
            var k = snap.startLocalRecurrenceIndex
            while (k < 10_000) {
                val due = RecurrenceEngine.computedDueDate(snap, k)
                if (due.isAfter(horizonEndInclusive)) break
                if (derivedEnd != null && !due.isBefore(derivedEnd)) break
                if (!due.isBefore(snap.effectiveFromDate) &&
                    (snap.scheduleVersion to k) !in existingVersionKeys &&
                    due !in occupiedDates
                ) {
                    created.add(buildNonLiabilityOccurrence(snap, k, due))
                    occupiedDates.add(due)
                    existingVersionKeys.add(snap.scheduleVersion to k)
                }
                k++
            }
        }
        if (created.isNotEmpty()) {
            planRepo.insertOccurrences(created)
        }
        DomainResult.Ok(created)
    }
}

/** #7 ArchivePlanUseCase — Tx #5 (`DEF-DOM-116`, `DEF-DOM-127`, `DEF-DOM-131`, `DEF-DOM-150`). */
class ArchivePlanUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun archiveLiability(liabilityId: String, archiveDate: LocalDate? = null): DomainResult<Liability> =
        txRunner.inTransactionResult {
            val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
            val date = archiveDate ?: timeProvider.todayIn(profile.financialZoneId)
            val liab = planRepo.getLiability(liabilityId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Liability", liabilityId))
            val occs = planRepo.getAllOccurrencesForPlan(PlanType.LIABILITY, liabilityId)
            val unsettled = occs.count { it.isUnsettled }
            if (unsettled > 0) {
                return@inTransactionResult DomainResult.Err(DomainError.LiabilityArchivalBlocked(liabilityId, unsettled))
            }
            val updated = liab.copy(status = EntityStatus.ARCHIVED, effectiveEndDate = date, archivedAt = timeProvider.now())
            planRepo.updateLiability(updated)
            DomainResult.Ok(updated)
        }

    suspend fun archiveNonLiability(
        planType: PlanType,
        planId: String,
        archiveDate: LocalDate? = null,
    ): DomainResult<Unit> = txRunner.inTransactionResult {
        if (planType == PlanType.LIABILITY) {
            return@inTransactionResult archiveLiability(planId, archiveDate).map { Unit }
        }
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        val date = archiveDate ?: timeProvider.todayIn(profile.financialZoneId)
        val snap = when (planType) {
            PlanType.INCOME -> planRepo.getIncome(planId)?.let { planRepo.getSnapshot(planType, planId, it.currentScheduleVersion) }
            PlanType.EXPENSE -> planRepo.getExpense(planId)?.let { planRepo.getSnapshot(planType, planId, it.currentScheduleVersion) }
            PlanType.TRANSFER -> planRepo.getTransfer(planId)?.let { planRepo.getSnapshot(planType, planId, it.currentScheduleVersion) }
            PlanType.LIABILITY -> null
        } ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound(planType.name, planId))

        val occs = planRepo.getAllOccurrencesForPlan(planType, planId)
        // Same-day archival guard (`DEF-DOM-127`, `DEF-DOM-131`, `DEF-DOM-137`)
        if (date == snap.effectiveFromDate) {
            val blocking = occs.any {
                it.status == OccurrenceStatus.MATCHED ||
                    it.status == OccurrenceStatus.PARTIAL ||
                    it.status == OccurrenceStatus.SKIPPED
            }
            if (blocking) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.InvalidEffectiveInterval(snap.effectiveFromDate, date),
                )
            }
        } else if (date.isBefore(snap.effectiveFromDate)) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidEffectiveInterval(snap.effectiveFromDate, date))
        }

        val now = timeProvider.now()
        occs.filter { occ ->
            occ.status == OccurrenceStatus.EXPECTED &&
                !occ.dueDate.isBefore(date) &&
                reconRepo.getLinksForOccurrence(occ.id).none { it.status == ReconciliationStatus.CONFIRMED }
        }.forEach { cancelOccurrenceAndVoidPending(it.id, now, planRepo, reconRepo) }

        // NO empty snapshot created (`DEF-DOM-116`)!
        when (planType) {
            PlanType.INCOME -> planRepo.getIncome(planId)?.let {
                planRepo.updateIncome(it.copy(status = EntityStatus.ARCHIVED, effectiveEndDate = date, archivedAt = now))
            }
            PlanType.EXPENSE -> planRepo.getExpense(planId)?.let {
                planRepo.updateExpense(it.copy(status = EntityStatus.ARCHIVED, effectiveEndDate = date, archivedAt = now))
            }
            PlanType.TRANSFER -> planRepo.getTransfer(planId)?.let {
                planRepo.updateTransfer(it.copy(status = EntityStatus.ARCHIVED, effectiveEndDate = date, archivedAt = now))
            }
            PlanType.LIABILITY -> Unit
        }
        DomainResult.Ok(Unit)
    }
}

internal suspend fun cancelOccurrenceAndVoidPending(
    occurrenceId: String,
    now: java.time.Instant,
    planRepo: PlanRepository,
    reconRepo: ReconciliationRepository,
) {
    reconRepo.getLinksForOccurrence(occurrenceId)
        .filter { it.status == ReconciliationStatus.PENDING_CONFIRMATION }
        .forEach { link ->
            reconRepo.updateLink(link.copy(status = ReconciliationStatus.VOIDED, confirmedAt = null, voidedAt = now))
        }
    planRepo.updateOccurrenceStatus(occurrenceId, OccurrenceStatus.CANCELLED)
}

