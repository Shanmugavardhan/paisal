package com.paisapilot.application

import com.paisapilot.domain.*
import com.paisapilot.domain.ports.*
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** #14 CreateAccountUseCase & UpdateAccountMetadataUseCase */
class CreateAccountUseCase(
    private val txRunner: TransactionRunner,
    private val profileRepo: ProfileRepository,
    private val accountRepo: AccountRepository,
    private val timeProvider: TimeProvider,
) {
    suspend operator fun invoke(
        id: String = UUID.randomUUID().toString(),
        name: String,
        type: AccountType,
        providerName: String? = null,
        currencyCode: String = DomainValidators.CORE_V1_CURRENCY,
        openingBalancePaise: Long,
        openingBalanceCutoffAt: Instant,
        openingBalanceZoneId: ZoneId? = null,
        creditLimitPaise: Long? = null,
        reportedAvailableCreditPaise: Long? = null,
        reportedAvailableCreditAt: Instant? = null,
        accountHint: String? = null,
    ): DomainResult<Account> = txRunner.inTransactionResult {
        val profile = profileRepo.getProfile() ?: return@inTransactionResult DomainResult.Err(DomainError.ProfileNotInitialized)
        if (name.isBlank()) return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("Account name must not be blank"))
        DomainValidators.validateCurrency(currencyCode).let { if (it is DomainResult.Err) return@inTransactionResult it }
        if ((type == AccountType.CASH || type == AccountType.WALLET) && openingBalancePaise < 0L) {
            return@inTransactionResult DomainResult.Err(DomainError.NegativeCashWalletBalance(id, openingBalancePaise))
        }
        if (type != AccountType.CREDIT_CARD && (creditLimitPaise != null || reportedAvailableCreditPaise != null)) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("Credit limit fields allowed only for CREDIT_CARD"))
        }
        if (creditLimitPaise != null && creditLimitPaise < 0L) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("creditLimitPaise must be >= 0"))
        }
        if ((reportedAvailableCreditPaise != null) != (reportedAvailableCreditAt != null)) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("reportedAvailableCreditPaise and At must both be null or non-null"))
        }
        val account = Account(
            id = id,
            profileId = profile.id,
            name = name.trim(),
            type = type,
            providerName = providerName?.trim(),
            currencyCode = currencyCode,
            openingBalancePaise = openingBalancePaise,
            openingBalanceCutoffAt = openingBalanceCutoffAt,
            openingBalanceZoneId = openingBalanceZoneId ?: profile.financialZoneId,
            creditLimitPaise = creditLimitPaise,
            reportedAvailableCreditPaise = reportedAvailableCreditPaise,
            reportedAvailableCreditAt = reportedAvailableCreditAt,
            accountHint = accountHint?.trim()?.uppercase()?.ifBlank { null },
            status = EntityStatus.ACTIVE,
            createdAt = timeProvider.now(),
        )
        accountRepo.insertAccount(account)
        DomainResult.Ok(account)
    }
}

class UpdateAccountMetadataUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
) {
    suspend operator fun invoke(
        accountId: String,
        name: String? = null,
        providerName: String? = null,
        creditLimitPaise: Long? = null,
        reportedAvailableCreditPaise: Long? = null,
        reportedAvailableCreditAt: Instant? = null,
        accountHint: String? = null,
    ): DomainResult<Account> = txRunner.inTransactionResult {
        val existing = accountRepo.getAccountById(accountId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", accountId))
        val updated = existing.copy(
            name = name?.trim()?.ifBlank { existing.name } ?: existing.name,
            providerName = providerName ?: existing.providerName,
            creditLimitPaise = if (existing.type == AccountType.CREDIT_CARD) creditLimitPaise ?: existing.creditLimitPaise else null,
            reportedAvailableCreditPaise = if (existing.type == AccountType.CREDIT_CARD) reportedAvailableCreditPaise ?: existing.reportedAvailableCreditPaise else null,
            reportedAvailableCreditAt = if (existing.type == AccountType.CREDIT_CARD) reportedAvailableCreditAt ?: existing.reportedAvailableCreditAt else null,
            accountHint = accountHint?.trim()?.uppercase()?.ifBlank { null } ?: existing.accountHint,
        )
        if (updated.creditLimitPaise != null && updated.creditLimitPaise < 0L) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("creditLimitPaise must be >= 0"))
        }
        if ((updated.reportedAvailableCreditPaise != null) != (updated.reportedAvailableCreditAt != null)) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("reportedAvailableCreditPaise and At must both be null or non-null"))
        }
        accountRepo.updateMetadata(updated)
        DomainResult.Ok(updated)
    }
}

/** #15 ArchiveAccountUseCase — Tx #11 (`D-13`, `DEF-DOM-092`, `DEF-DOM-100`). */
class ArchiveAccountUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
    private val goalRepo: GoalRepository,
    private val planRepo: PlanRepository,
    private val timeProvider: TimeProvider,
) {
    suspend operator fun invoke(accountId: String): DomainResult<Account> = txRunner.inTransactionResult {
        val account = accountRepo.getAccountById(accountId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", accountId))
        if (account.status == EntityStatus.ARCHIVED) {
            return@inTransactionResult DomainResult.Err(DomainError.AccountArchived(accountId))
        }
        val allTx = ledgerRepo.getAllTransactions()
        val balRes = MoneyMath.calculatedBalance(account, allTx)
        if (balRes is DomainResult.Err) return@inTransactionResult balRes
        val bal = (balRes as DomainResult.Ok).value

        val reasons = mutableListOf<String>()
        if (bal != 0L) reasons.add("calculatedBalance must be 0L (got $bal)")
        if (goalRepo.getActiveAccountLinkedAllocationsForAccount(accountId).isNotEmpty()) {
            reasons.add("active ACCOUNT_LINKED goal allocations exist")
        }
        if (planRepo.hasActivePlanOrUnsettledOccurrenceForAccount(accountId)) {
            reasons.add("active plan or unsettled occurrence references this account")
        }
        if (reasons.isNotEmpty()) {
            return@inTransactionResult DomainResult.Err(DomainError.AccountArchivalBlocked(accountId, reasons))
        }

        val now = timeProvider.now()
        accountRepo.archiveAccount(accountId, now)
        DomainResult.Ok(account.copy(status = EntityStatus.ARCHIVED, archivedAt = now))
    }
}

/** #16 ConfirmAccountBalanceUseCase — Tx #12 (`D-06`, `DEF-DOM-088`, `INV-12`). */
class ConfirmAccountBalanceUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
) {
    suspend operator fun invoke(
        accountId: String,
        confirmedBalancePaise: Long?,
        confirmedAt: Instant?,
    ): DomainResult<Account> = txRunner.inTransactionResult {
        val account = accountRepo.getAccountById(accountId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", accountId))
        if ((confirmedBalancePaise != null) != (confirmedAt != null)) {
            return@inTransactionResult DomainResult.Err(
                DomainError.InvalidAmount("confirmedBalancePaise and confirmedAt must both be null or both non-null"),
            )
        }
        val warnings = mutableListOf<DomainWarning>()
        if (confirmedAt != null && confirmedBalancePaise != null) {
            if (confirmedAt.isBefore(account.openingBalanceCutoffAt)) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.ConfirmationBeforeCutoff(confirmedAt, account.openingBalanceCutoffAt),
                )
            }
            val driftRes = MoneyMath.calculatedBalanceAt(account, confirmedAt, ledgerRepo.getAllTransactions())
            if (driftRes is DomainResult.Err) return@inTransactionResult driftRes
            val drift = Math.subtractExact(confirmedBalancePaise, (driftRes as DomainResult.Ok).value)
            if (drift != 0L) {
                warnings.add(DomainWarning.ReconciliationDriftWarning(accountId, drift, confirmedAt))
            }
        }
        accountRepo.updateAccountConfirmation(accountId, confirmedBalancePaise, confirmedAt)
        DomainResult.Ok(
            account.copy(confirmedBalancePaise = confirmedBalancePaise, confirmedAt = confirmedAt),
            warnings = warnings,
        )
    }
}

/** #13 GoalAllocationUseCase — Tx #10 (`D-02`, `D-10`, `DEF-DOM-063`, `INV-11`, `INV-21`). */
class GoalAllocationUseCase(
    private val txRunner: TransactionRunner,
    private val goalRepo: GoalRepository,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun createGoal(
        id: String = UUID.randomUUID().toString(),
        name: String,
        goalType: GoalType = GoalType.GENERAL,
        targetPaise: Long,
        currencyCode: String = DomainValidators.CORE_V1_CURRENCY,
        targetDate: java.time.LocalDate? = null,
        priority: Int = 0,
    ): DomainResult<FinancialGoal> = txRunner.inTransactionResult {
        DomainValidators.validatePositiveAmount(targetPaise, "FinancialGoal.targetPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        DomainValidators.validateCurrency(currencyCode).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        if (goalType == GoalType.EMERGENCY_FUND && goalRepo.getActiveEmergencyFundGoal() != null) {
            return@inTransactionResult DomainResult.Err(DomainError.DuplicateActiveEmergencyFund())
        }
        val goal = FinancialGoal(
            id = id,
            name = name.trim(),
            goalType = goalType,
            targetPaise = targetPaise,
            currencyCode = currencyCode,
            targetDate = targetDate,
            priority = priority,
            status = GoalStatus.ACTIVE,
        )
        goalRepo.insertGoal(goal)
        DomainResult.Ok(goal)
    }

    suspend fun archiveGoal(goalId: String, status: GoalStatus = GoalStatus.ARCHIVED): DomainResult<FinancialGoal> =
        txRunner.inTransactionResult {
            val goal = goalRepo.getGoalById(goalId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("FinancialGoal", goalId))
            goalRepo.updateGoalStatus(goalId, status)
            DomainResult.Ok(goal.copy(status = status))
        }

    suspend fun upsertAllocation(
        id: String = UUID.randomUUID().toString(),
        goalId: String,
        allocationMode: AllocationMode,
        accountId: String?,
        allocatedPaise: Long,
        currencyCode: String = DomainValidators.CORE_V1_CURRENCY,
        externalLabel: String? = null,
        externalAttestedAt: Instant? = null,
    ): DomainResult<GoalAllocation> = txRunner.inTransactionResult {
        val goal = goalRepo.getGoalById(goalId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("FinancialGoal", goalId))
        DomainValidators.validateNonNegativeAmount(allocatedPaise, "GoalAllocation.allocatedPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        DomainValidators.validateCurrency(currencyCode, goal.currencyCode).let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }

        val existing = goalRepo.getAllAllocations().firstOrNull { it.id == id }
        if (allocationMode == AllocationMode.EXTERNAL_TRACKED) {
            if (accountId != null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("EXTERNAL_TRACKED allocation must have accountId = null"))
            }
            if (externalAttestedAt == null) {
                return@inTransactionResult DomainResult.Err(DomainError.MissingExternalAttestation(goalId))
            }
        } else {
            if (accountId == null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidAmount("ACCOUNT_LINKED allocation requires accountId"))
            }
            val account = accountRepo.getAccountById(accountId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", accountId))
            DomainValidators.validateCurrency(account.currencyCode, goal.currencyCode).let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
            if (goal.status == GoalStatus.ACTIVE) {
                val balRes = MoneyMath.calculatedBalance(account, ledgerRepo.getAllTransactions())
                if (balRes is DomainResult.Err) return@inTransactionResult balRes
                val bal = (balRes as DomainResult.Ok).value
                val otherAllocSum = goalRepo.getActiveAccountLinkedAllocationsForAccount(accountId)
                    .filter { it.id != id }
                    .fold(0L) { acc, a -> Math.addExact(acc, a.allocatedPaise) }
                val prevOnSame = if (existing?.accountId == accountId) existing.allocatedPaise else 0L
                val delta = allocatedPaise - prevOnSame
                // Only enforce admission when increasing or creating allocation on this account
                val checkDelta = if (existing?.accountId == accountId) delta else allocatedPaise
                DomainValidators.validateGoalAllocationAdmission(
                    account = account,
                    currentActiveAllocationsOnAccountPaise = if (existing?.accountId == accountId) {
                        Math.addExact(otherAllocSum, prevOnSame)
                    } else {
                        otherAllocSum
                    },
                    deltaPaise = checkDelta,
                    calculatedBalancePaise = bal,
                ).let { if (it is DomainResult.Err) return@inTransactionResult it }
            }
        }

        val alloc = GoalAllocation(
            id = id,
            goalId = goalId,
            allocationMode = allocationMode,
            accountId = accountId,
            allocatedPaise = allocatedPaise,
            currencyCode = currencyCode,
            externalLabel = externalLabel,
            externalAttestedAt = externalAttestedAt,
            updatedAt = timeProvider.now(),
        )
        goalRepo.upsertAllocation(alloc)
        DomainResult.Ok(alloc)
    }

    suspend fun releaseAllocation(allocationId: String): DomainResult<Unit> = txRunner.inTransactionResult {
        goalRepo.deleteAllocation(allocationId)
        DomainResult.Ok(Unit)
    }
}

