package com.paisapilot.domain

import java.time.LocalDate
import java.time.YearMonth

/**
 * Pure deterministic forecast projection (`09-FINANCIAL-DOMAIN-MODEL` §5.1, §5.3, §7, `INV-09`).
 *
 * - Excludes `MATCHED`, `SKIPPED`, and `CANCELLED` occurrences (incl. `SKIPPED` liabilities until reopened).
 * - Reduces `PARTIAL` occurrences by their confirmed allocations.
 * - Separates `CARD_EMI_CHARGE` (increases card debt owed) from liquid-cash outflows!
 */
data class MonthlyForecastBucket(
    val month: YearMonth,
    val projectedIncomePaise: Long,
    val projectedExpensePaise: Long,
    val projectedDirectLiabilityPaise: Long,
    val projectedCardEmiChargePaise: Long,
    val projectedNetLiquidDeltaPaise: Long,
    val endingLiquidCashPaise: Long,
)

object ForecastEngine {
    fun project(
        openingLiquidCashPaise: Long,
        today: LocalDate,
        months: Int,
        accounts: List<Account>,
        occurrences: List<PlannedOccurrence>,
        confirmedLinks: List<ReconciliationLink>,
    ): List<MonthlyForecastBucket> {
        val accountTypes = accounts.associate { it.id to it.type }
        val confirmedByOcc = confirmedLinks
            .filter { it.status == ReconciliationStatus.CONFIRMED }
            .groupBy { it.occurrenceId }
            .mapValues { (_, links) -> links.fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) } }

        val startMonth = YearMonth.from(today)
        var runningLiquid = openingLiquidCashPaise
        val buckets = mutableListOf<MonthlyForecastBucket>()

        for (i in 0 until months) {
            val ym = startMonth.plusMonths(i.toLong())
            var income = 0L
            var expense = 0L
            var directLiability = 0L
            var cardEmi = 0L
            var liquidDelta = 0L

            for (occ in occurrences) {
                if (occ.status != OccurrenceStatus.EXPECTED && occ.status != OccurrenceStatus.PARTIAL) continue
                if (YearMonth.from(occ.dueDate) != ym) continue
                val alreadyConfirmed = if (occ.status == OccurrenceStatus.PARTIAL) {
                    confirmedByOcc[occ.id] ?: 0L
                } else {
                    0L
                }
                val remaining = Math.subtractExact(occ.expectedAmountPaise, alreadyConfirmed)
                if (remaining <= 0L) continue

                when (occ.accountingRole) {
                    AccountingRole.INCOME_INFLOW -> {
                        income = Math.addExact(income, remaining)
                        liquidDelta = Math.addExact(liquidDelta, remaining)
                    }
                    AccountingRole.EXPENSE_OUTFLOW -> {
                        expense = Math.addExact(expense, remaining)
                        val srcType = occ.sourceAccountId?.let { accountTypes[it] }
                        if (srcType != AccountType.CREDIT_CARD) {
                            liquidDelta = Math.subtractExact(liquidDelta, remaining)
                        }
                    }
                    AccountingRole.LIABILITY_DIRECT_PAYMENT -> {
                        directLiability = Math.addExact(directLiability, remaining)
                        liquidDelta = Math.subtractExact(liquidDelta, remaining)
                    }
                    AccountingRole.CARD_EMI_CHARGE -> {
                        // Increases card debt owed; never projected as direct liquid cash outflow!
                        cardEmi = Math.addExact(cardEmi, remaining)
                    }
                    AccountingRole.PLANNED_TRANSFER -> {
                        val srcLiquid = occ.sourceAccountId?.let { accountTypes[it] }?.let {
                            it == AccountType.BANK || it == AccountType.CASH || it == AccountType.WALLET
                        } ?: false
                        val dstLiquid = occ.destinationAccountId?.let { accountTypes[it] }?.let {
                            it == AccountType.BANK || it == AccountType.CASH || it == AccountType.WALLET
                        } ?: false
                        if (srcLiquid && !dstLiquid) {
                            liquidDelta = Math.subtractExact(liquidDelta, remaining)
                        } else if (!srcLiquid && dstLiquid) {
                            liquidDelta = Math.addExact(liquidDelta, remaining)
                        }
                    }
                }
            }

            runningLiquid = Math.addExact(runningLiquid, liquidDelta)
            buckets.add(
                MonthlyForecastBucket(
                    month = ym,
                    projectedIncomePaise = income,
                    projectedExpensePaise = expense,
                    projectedDirectLiabilityPaise = directLiability,
                    projectedCardEmiChargePaise = cardEmi,
                    projectedNetLiquidDeltaPaise = liquidDelta,
                    endingLiquidCashPaise = runningLiquid,
                ),
            )
        }
        return buckets
    }
}

/**
 * Immutable derived read-model snapshot computed cleanly on every invalidation / `dayTick`
 * (`10-SYSTEM-ARCHITECTURE.md` §5, `ADR-009`).
 */
data class FinancialSnapshot(
    val asOfDate: LocalDate,
    val accountBalancesPaise: Map<String, Long>,
    val totalLiquidCashPaise: Long,
    val totalOverdraftPaise: Long,
    val creditCardDebtOwedPaise: Long,
    val totalActiveAccountLinkedAllocationsPaise: Long,
    val freeSpendableCashPaise: Long,
    val emergencyFundAllocatedPaise: Long,
    val protectedReservePaise: Long,
    val periodIncomePaise: Long,
    val periodSpendingPaise: Long,
    val debtToIncomeBps: Int?,
    val derivedLiabilities: Map<String, DerivedLiabilitySummary>,
    val warnings: List<DomainWarning>,
)

object FinancialIntelligenceEngine {
    /**
     * Pure computation of KPIs, derived liability summaries, and all live `DomainWarning`s.
     * Supports `dayTick` rollover past midnight in `userProfile.financialZoneId` without DB writes.
     */
    fun computeSnapshot(
        profile: UserProfile,
        today: LocalDate,
        accounts: List<Account>,
        transactions: List<Transaction>,
        transferGroups: List<TransferGroup>,
        liabilities: List<Liability>,
        snapshots: List<ScheduleVersionSnapshot>,
        occurrences: List<PlannedOccurrence>,
        goals: List<FinancialGoal>,
        allocations: List<GoalAllocation>,
    ): DomainResult<FinancialSnapshot> {
        val balances = mutableMapOf<String, Long>()
        val warnings = mutableListOf<DomainWarning>()

        for (account in accounts) {
            val balRes = MoneyMath.calculatedBalance(account, transactions)
            if (balRes is DomainResult.Err) return balRes
            val bal = (balRes as DomainResult.Ok).value
            balances[account.id] = bal

            // Reconciliation drift warning
            val driftRes = MoneyMath.reconciliationDrift(account, transactions)
            if (driftRes is DomainResult.Ok && driftRes.value != null && driftRes.value != 0L && account.confirmedAt != null) {
                warnings.add(
                    DomainWarning.ReconciliationDriftWarning(
                        accountId = account.id,
                        driftPaise = driftRes.value,
                        confirmedAt = account.confirmedAt,
                    ),
                )
            }
        }

        // Reserve-breach warnings on active liquid accounts (`DEF-DOM-063`)
        val activeGoalIds = goals.filter { it.status == GoalStatus.ACTIVE }.map { it.id }.toSet()
        val allocByAccount = allocations
            .filter { it.goalId in activeGoalIds && it.allocationMode == AllocationMode.ACCOUNT_LINKED && it.accountId != null }
            .groupBy { it.accountId!! }
            .mapValues { (_, list) -> list.fold(0L) { acc, a -> Math.addExact(acc, a.allocatedPaise) } }
        for ((accId, allocPaise) in allocByAccount) {
            val bal = balances[accId] ?: 0L
            if (allocPaise > bal) {
                warnings.add(
                    DomainWarning.ReserveBreachedWarning(
                        accountId = accId,
                        balancePaise = bal,
                        allocatedPaise = allocPaise,
                    ),
                )
            }
        }

        // Transfer pending/review warnings
        for (tg in transferGroups) {
            if (tg.status == TransferStatus.PENDING_PAIR || tg.status == TransferStatus.REVIEW_REQUIRED) {
                warnings.add(DomainWarning.TransferPendingReviewWarning(tg.id, tg.status))
            }
        }

        // Unassigned account completeness notice
        val unassignedCount = transactions.count {
            it.status == TransactionStatus.POSTED && it.assignmentStatus == AssignmentStatus.UNASSIGNED_ACCOUNT
        }
        if (unassignedCount > 0) {
            warnings.add(DomainWarning.UnassignedAccountCompletenessNotice(unassignedCount))
        }

        val liquidRes = MoneyMath.totalLiquidCash(accounts, transactions)
        if (liquidRes is DomainResult.Err) return liquidRes
        val totalLiquid = (liquidRes as DomainResult.Ok).value

        val overdraftRes = MoneyMath.totalOverdraft(accounts, transactions)
        if (overdraftRes is DomainResult.Err) return overdraftRes
        val totalOverdraft = (overdraftRes as DomainResult.Ok).value

        val cardDebtRes = MoneyMath.creditCardDebtOwed(accounts, transactions)
        if (cardDebtRes is DomainResult.Err) return cardDebtRes
        val totalCardDebt = (cardDebtRes as DomainResult.Ok).value

        val totalLinkedAlloc = MoneyMath.totalActiveAccountLinkedAllocations(goals, allocations)
        val freeRes = MoneyMath.freeSpendableCash(totalLiquid, totalLinkedAlloc)
        if (freeRes is DomainResult.Err) return freeRes
        val freeCash = (freeRes as DomainResult.Ok).value

        val efAlloc = MoneyMath.emergencyFundAllocated(goals, allocations)
        val protReserve = MoneyMath.protectedReserve(goals, allocations)

        // Period Income & Spending KPIs for current month in financialZoneId
        val currentYm = YearMonth.from(today)
        var periodIncome = 0L
        var periodSpending = 0L
        val posted = transactions.filter { it.status == TransactionStatus.POSTED }
        val txById = posted.associateBy { it.id }

        for (tx in posted) {
            val txYm = YearMonth.from(tx.occurredAt.atZone(profile.financialZoneId).toLocalDate())
            if (txYm != currentYm) continue
            when (tx.type) {
                TransactionType.INCOME -> periodIncome = Math.addExact(periodIncome, tx.amountPaise)
                TransactionType.EXPENSE -> {
                    if (!tx.excludedFromSpending) {
                        periodSpending = Math.addExact(periodSpending, tx.amountPaise)
                    }
                }
                TransactionType.REFUND -> {
                    periodSpending = Math.subtractExact(periodSpending, tx.amountPaise)
                }
                TransactionType.REVERSAL -> {
                    if (tx.correctionGroupId != null) continue // paired transfer reversal: zero KPI
                    val orig = tx.originalTransactionId?.let { txById[it] } ?: continue
                    when (orig.type) {
                        TransactionType.INCOME -> periodIncome = Math.subtractExact(periodIncome, tx.amountPaise)
                        TransactionType.EXPENSE -> {
                            if (!orig.excludedFromSpending) {
                                periodSpending = Math.subtractExact(periodSpending, tx.amountPaise)
                            }
                        }
                        TransactionType.REFUND -> periodSpending = Math.addExact(periodSpending, tx.amountPaise)
                        else -> Unit
                    }
                }
                TransactionType.LIABILITY_PAYMENT,
                TransactionType.TRANSFER,
                TransactionType.ADJUSTMENT,
                -> Unit
            }
        }

        val derivedLiabilities = liabilities.associate { liab ->
            val currentSnap = snapshots.firstOrNull {
                it.planType == PlanType.LIABILITY &&
                    it.planId == liab.id &&
                    it.scheduleVersion == liab.currentScheduleVersion
            }
            liab.id to RecurrenceEngine.deriveLiabilitySummary(
                liabilityId = liab.id,
                occurrences = occurrences,
                currentInstallmentPaise = currentSnap?.amountPaise ?: 0L,
            )
        }

        val monthlyDebtOutflow = liabilities
            .filter { it.status == EntityStatus.ACTIVE }
            .fold(0L) { acc, l ->
                val snap = snapshots.firstOrNull {
                    it.planType == PlanType.LIABILITY &&
                        it.planId == l.id &&
                        it.scheduleVersion == l.currentScheduleVersion
                }
                if (snap?.frequency == RecurrenceFrequency.MONTHLY) {
                    Math.addExact(acc, snap.amountPaise)
                } else {
                    acc
                }
            }
        val dtiBps = if (periodIncome > 0L) {
            ((monthlyDebtOutflow * 10_000L) / periodIncome).toInt()
        } else {
            null
        }

        return DomainResult.Ok(
            FinancialSnapshot(
                asOfDate = today,
                accountBalancesPaise = balances,
                totalLiquidCashPaise = totalLiquid,
                totalOverdraftPaise = totalOverdraft,
                creditCardDebtOwedPaise = totalCardDebt,
                totalActiveAccountLinkedAllocationsPaise = totalLinkedAlloc,
                freeSpendableCashPaise = freeCash,
                emergencyFundAllocatedPaise = efAlloc,
                protectedReservePaise = protReserve,
                periodIncomePaise = periodIncome,
                periodSpendingPaise = periodSpending,
                debtToIncomeBps = dtiBps,
                derivedLiabilities = derivedLiabilities,
                warnings = warnings,
            ),
        )
    }
}

