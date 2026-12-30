package com.paisapilot.domain

import java.time.Instant

/**
 * Pure deterministic integer paise math & balance calculations (`09-FINANCIAL-DOMAIN-MODEL` §4, §6.3, §6.4).
 * Overflow is always guarded by `Math.addExact` / `Math.subtractExact` (`INV-01`).
 */
object MoneyMath {

    fun safeAdd(a: Long, b: Long): DomainResult<Long> = try {
        DomainResult.Ok(Math.addExact(a, b))
    } catch (e: ArithmeticException) {
        DomainResult.Err(DomainError.ArithmeticOverflow("Addition overflow: $a + $b"))
    }

    fun safeSubtract(a: Long, b: Long): DomainResult<Long> = try {
        DomainResult.Ok(Math.subtractExact(a, b))
    } catch (e: ArithmeticException) {
        DomainResult.Err(DomainError.ArithmeticOverflow("Subtraction overflow: $a - $b"))
    }

    fun safeMultiply(a: Long, b: Long): DomainResult<Long> = try {
        DomainResult.Ok(Math.multiplyExact(a, b))
    } catch (e: ArithmeticException) {
        DomainResult.Err(DomainError.ArithmeticOverflow("Multiplication overflow: $a * $b"))
    }

    fun safeSum(values: Iterable<Long>): DomainResult<Long> {
        var acc = 0L
        for (v in values) {
            try {
                acc = Math.addExact(acc, v)
            } catch (e: ArithmeticException) {
                return DomainResult.Err(DomainError.ArithmeticOverflow("Sum overflow adding $v to $acc"))
            }
        }
        return DomainResult.Ok(acc)
    }

    /**
     * Formal `signedEffect(t)` (`09-FINANCIAL-DOMAIN-MODEL` §4.2):
     * Returns 0 if unassigned, soft-deleted, or cancelled transfer leg.
     * Otherwise +amountPaise for INFLOW, -amountPaise for OUTFLOW.
     */
    fun signedEffect(tx: Transaction): Long {
        if (tx.assignmentStatus == AssignmentStatus.UNASSIGNED_ACCOUNT) return 0L
        if (tx.status == TransactionStatus.DELETED_SOFT) return 0L
        if (tx.transferStatus == TransferStatus.CANCELLED) return 0L
        return when (tx.direction) {
            TransactionDirection.INFLOW -> tx.amountPaise
            TransactionDirection.OUTFLOW -> Math.negateExact(tx.amountPaise)
        }
    }

    /** Current calculated balance (`occurredAt > openingBalanceCutoffAt`). */
    fun calculatedBalance(account: Account, allTransactions: Iterable<Transaction>): DomainResult<Long> {
        var total = account.openingBalancePaise
        for (tx in allTransactions) {
            if (tx.accountId != account.id) continue
            if (!tx.occurredAt.isAfter(account.openingBalanceCutoffAt)) continue
            val eff = signedEffect(tx)
            try {
                total = Math.addExact(total, eff)
            } catch (e: ArithmeticException) {
                return DomainResult.Err(DomainError.ArithmeticOverflow("Balance overflow on account ${account.id}"))
            }
        }
        return DomainResult.Ok(total)
    }

    /**
     * Historical calculated balance at instant [at] (`DEF-DOM-145`).
     * Strictly fails with [DomainError.BalanceUnavailableBeforeCutoff] when `at < openingBalanceCutoffAt`.
     */
    fun calculatedBalanceAt(
        account: Account,
        at: Instant,
        allTransactions: Iterable<Transaction>,
    ): DomainResult<Long> {
        if (at.isBefore(account.openingBalanceCutoffAt)) {
            return DomainResult.Err(
                DomainError.BalanceUnavailableBeforeCutoff(at, account.openingBalanceCutoffAt),
            )
        }
        var total = account.openingBalancePaise
        for (tx in allTransactions) {
            if (tx.accountId != account.id) continue
            if (!tx.occurredAt.isAfter(account.openingBalanceCutoffAt)) continue
            if (tx.occurredAt.isAfter(at)) continue
            try {
                total = Math.addExact(total, signedEffect(tx))
            } catch (e: ArithmeticException) {
                return DomainResult.Err(DomainError.ArithmeticOverflow("Historical balance overflow on account ${account.id}"))
            }
        }
        return DomainResult.Ok(total)
    }

    /** Reconciliation drift = `confirmedBalancePaise - calculatedBalanceAt(a, confirmedAt)`. */
    fun reconciliationDrift(
        account: Account,
        allTransactions: Iterable<Transaction>,
    ): DomainResult<Long?> {
        val confirmed = account.confirmedBalancePaise ?: return DomainResult.Ok(null)
        val confirmedAt = account.confirmedAt ?: return DomainResult.Ok(null)
        return calculatedBalanceAt(account, confirmedAt, allTransactions).flatMap { calcAt ->
            safeSubtract(confirmed, calcAt)
        }
    }

    /** Signed sum of active BANK, CASH, WALLET balances. Negative BANK overdraft nets downward. */
    fun totalLiquidCash(accounts: Iterable<Account>, allTransactions: Iterable<Transaction>): DomainResult<Long> {
        var total = 0L
        for (account in accounts) {
            if (account.status != EntityStatus.ACTIVE || !account.isLiquid) continue
            val bal = calculatedBalance(account, allTransactions)
            if (bal is DomainResult.Err) return bal
            try {
                total = Math.addExact(total, (bal as DomainResult.Ok).value)
            } catch (e: ArithmeticException) {
                return DomainResult.Err(DomainError.ArithmeticOverflow("Total Liquid Cash overflow"))
            }
        }
        return DomainResult.Ok(total)
    }

    /** Sum of `|calculatedBalance(a)|` for active BANK accounts with `balance < 0`. */
    fun totalOverdraft(accounts: Iterable<Account>, allTransactions: Iterable<Transaction>): DomainResult<Long> {
        var total = 0L
        for (account in accounts) {
            if (account.status != EntityStatus.ACTIVE || account.type != AccountType.BANK) continue
            val bal = calculatedBalance(account, allTransactions)
            if (bal is DomainResult.Err) return bal
            val v = (bal as DomainResult.Ok).value
            if (v < 0L) {
                total = try {
                    Math.addExact(total, Math.abs(v))
                } catch (e: ArithmeticException) {
                    return DomainResult.Err(DomainError.ArithmeticOverflow("Total Overdraft overflow"))
                }
            }
        }
        return DomainResult.Ok(total)
    }

    /** Sum of `|calculatedBalance(a)|` for active CREDIT_CARD accounts with `balance < 0`. */
    fun creditCardDebtOwed(accounts: Iterable<Account>, allTransactions: Iterable<Transaction>): DomainResult<Long> {
        var total = 0L
        for (account in accounts) {
            if (account.status != EntityStatus.ACTIVE || account.type != AccountType.CREDIT_CARD) continue
            val bal = calculatedBalance(account, allTransactions)
            if (bal is DomainResult.Err) return bal
            val v = (bal as DomainResult.Ok).value
            if (v < 0L) {
                total = try {
                    Math.addExact(total, Math.abs(v))
                } catch (e: ArithmeticException) {
                    return DomainResult.Err(DomainError.ArithmeticOverflow("Credit card debt overflow"))
                }
            }
        }
        return DomainResult.Ok(total)
    }

    /** `(creditLimitPaise) + calculatedBalance(a)` when `creditLimitPaise != null`. Never counted as cash! */
    fun calculatedAvailableCredit(account: Account, balancePaise: Long): Long? {
        if (account.type != AccountType.CREDIT_CARD) return null
        val limit = account.creditLimitPaise ?: return null
        return Math.addExact(limit, balancePaise)
    }

    /** Sum of `ACCOUNT_LINKED` allocations across ALL active goals (`GENERAL` + `EMERGENCY_FUND`). */
    fun totalActiveAccountLinkedAllocations(
        goals: Iterable<FinancialGoal>,
        allocations: Iterable<GoalAllocation>,
    ): Long {
        val activeGoalIds = goals.filter { it.status == GoalStatus.ACTIVE }.map { it.id }.toSet()
        var total = 0L
        for (alloc in allocations) {
            if (alloc.goalId in activeGoalIds && alloc.allocationMode == AllocationMode.ACCOUNT_LINKED) {
                total = Math.addExact(total, alloc.allocatedPaise)
            }
        }
        return total
    }

    /** Goal-progress metric: ACCOUNT_LINKED + EXTERNAL_TRACKED on the active EMERGENCY_FUND goal. */
    fun emergencyFundAllocated(
        goals: Iterable<FinancialGoal>,
        allocations: Iterable<GoalAllocation>,
    ): Long {
        val efGoalId = goals.firstOrNull {
            it.status == GoalStatus.ACTIVE && it.goalType == GoalType.EMERGENCY_FUND
        }?.id ?: return 0L
        return allocations
            .filter { it.goalId == efGoalId }
            .fold(0L) { acc, a -> Math.addExact(acc, a.allocatedPaise) }
    }

    /** Protected reserve: ACCOUNT_LINKED subset on the active EMERGENCY_FUND goal. */
    fun protectedReserve(
        goals: Iterable<FinancialGoal>,
        allocations: Iterable<GoalAllocation>,
    ): Long {
        val efGoalId = goals.firstOrNull {
            it.status == GoalStatus.ACTIVE && it.goalType == GoalType.EMERGENCY_FUND
        }?.id ?: return 0L
        return allocations
            .filter { it.goalId == efGoalId && it.allocationMode == AllocationMode.ACCOUNT_LINKED }
            .fold(0L) { acc, a -> Math.addExact(acc, a.allocatedPaise) }
    }

    fun freeSpendableCash(totalLiquidCashPaise: Long, totalActiveAccountLinkedPaise: Long): DomainResult<Long> =
        safeSubtract(totalLiquidCashPaise, totalActiveAccountLinkedPaise)

    /**
     * `NetAdjustment(e)` for an original EXPENSE (`DEF-DOM-141`, POSTED only):
     * sum(REFUND(e)) + sum(direct REVERSAL(e)) - sum(REVERSAL(refund of e)).
     */
    fun netAdjustment(expenseId: String, allTransactions: Iterable<Transaction>): Long {
        val posted = allTransactions.filter { it.status == TransactionStatus.POSTED }
        val refunds = posted.filter { it.type == TransactionType.REFUND && it.originalTransactionId == expenseId }
        val refundIds = refunds.map { it.id }.toSet()
        val directReversals = posted.filter {
            it.type == TransactionType.REVERSAL && it.originalTransactionId == expenseId
        }
        val reversalsOfRefunds = posted.filter {
            it.type == TransactionType.REVERSAL && it.originalTransactionId in refundIds
        }
        val rSum = refunds.fold(0L) { acc, t -> Math.addExact(acc, t.amountPaise) }
        val vSum = directReversals.fold(0L) { acc, t -> Math.addExact(acc, t.amountPaise) }
        val rvSum = reversalsOfRefunds.fold(0L) { acc, t -> Math.addExact(acc, t.amountPaise) }
        return Math.subtractExact(Math.addExact(rSum, vSum), rvSum)
    }

    /**
     * `effectiveAmount(t)` for reconciliation allocation caps (`DEF-DOM-051`, `DEF-DOM-057`, `DEF-DOM-141`).
     * Uses `POSTED` reversals only (and refunds for `EXPENSE` via netAdjustment).
     */
    fun effectiveAmount(tx: Transaction, allTransactions: Iterable<Transaction>): Long {
        if (tx.status != TransactionStatus.POSTED) return 0L
        return if (tx.type == TransactionType.EXPENSE) {
            Math.subtractExact(tx.amountPaise, netAdjustment(tx.id, allTransactions))
        } else {
            val reversed = allTransactions
                .filter {
                    it.status == TransactionStatus.POSTED &&
                        it.type == TransactionType.REVERSAL &&
                        it.originalTransactionId == tx.id
                }
                .fold(0L) { acc, r -> Math.addExact(acc, r.amountPaise) }
            Math.subtractExact(tx.amountPaise, reversed)
        }
    }

    /**
     * `effectiveGroupAmount(g)` counts each distinct `TransferCorrectionGroup` ONCE (`DEF-DOM-064`).
     */
    fun effectiveGroupAmount(
        group: TransferGroup,
        correctionGroups: Iterable<TransferCorrectionGroup>,
    ): Long {
        if (group.status != TransferStatus.PAIRED) return 0L
        val reversed = correctionGroups
            .filter { it.reversesTransferGroupId == group.id }
            .distinctBy { it.id }
            .fold(0L) { acc, cg -> Math.addExact(acc, cg.sharedAmountPaise) }
        return Math.subtractExact(group.amountPaise, reversed)
    }
}

