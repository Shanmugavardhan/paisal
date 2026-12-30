package com.paisapilot.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.paisapilot.di.AppContainer
import com.paisapilot.domain.*
import com.paisapilot.ui.format.UiFormatters.toUserMessage
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Immutable reactive UI state exposed by [MainUiViewModel]. */
data class PaisaPilotUiState(
    val isLoading: Boolean = true,
    val profile: UserProfile? = null,
    val snapshot: FinancialSnapshot? = null,
    val accounts: List<Account> = emptyList(),
    val incomes: List<PlannedIncome> = emptyList(),
    val liabilities: List<Liability> = emptyList(),
    val expenses: List<PlannedExpense> = emptyList(),
    val transfers: List<PlannedTransfer> = emptyList(),
    val occurrences: List<PlannedOccurrence> = emptyList(),
    val goals: List<FinancialGoal> = emptyList(),
    val allocations: List<GoalAllocation> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val transferGroups: List<TransferGroup> = emptyList(),
    val confirmedLinks: List<ReconciliationLink> = emptyList(),
    val forecastHorizonMonths: Int = 6,
    val inlineError: String? = null,
    val inlineNotice: String? = null,
) {
    val needsOnboarding: Boolean get() = !isLoading && profile == null
}

/**
 * Single UDF coordinator wired to [AppContainer] (`10-SYSTEM-ARCHITECTURE.md` §5):
 * - Consumes anti-tearing `DashboardStateAssembler` snapshot reads.
 * - Uses `WhileSubscribed(5_000)`.
 * - Fires `dayTick` on `onResume` / `ACTION_DATE_CHANGED` against `UserProfile.financialZoneId`.
 * - Invokes `MaterializeRecurringPlansUseCase` outside read-only `Flow` collectors.
 */
class MainUiViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val dayTick = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val _inlineError = MutableStateFlow<String?>(null)
    private val _inlineNotice = MutableStateFlow<String?>(null)
    private val _forecastMonths = MutableStateFlow(6)

    val uiState: StateFlow<PaisaPilotUiState> = combine(
        container.profileRepo.observeProfile(),
        container.dashboardAssembler.observeSnapshot(dayTick),
        container.accountRepo.observeAllAccounts(),
        container.planRepo.observeIncomes(),
        container.planRepo.observeLiabilities(),
    ) { profile, snapRes, accounts, incomes, liabilities ->
        PaisaPilotUiState(
            isLoading = false,
            profile = profile,
            snapshot = snapRes.getOrNull(),
            accounts = accounts,
            incomes = incomes,
            liabilities = liabilities,
        )
    }.combine(
        combine(
            container.planRepo.observeExpenses(),
            container.planRepo.observeTransfers(),
            container.planRepo.observeOccurrences(),
            container.goalRepo.observeGoals(),
            container.goalRepo.observeAllocations(),
        ) { exps, trs, occs, goals, allocs ->
            PlanBundle(exps, trs, occs, goals, allocs)
        },
    ) { base, bundle ->
        base.copy(
            expenses = bundle.expenses,
            transfers = bundle.transfers,
            occurrences = bundle.occurrences,
            goals = bundle.goals,
            allocations = bundle.allocations,
        )
    }.combine(
        combine(
            container.ledgerRepo.observePostedTransactions(),
            container.ledgerRepo.observeTransferGroups(),
            container.reconRepo.observeConfirmedLinks(),
            _forecastMonths,
            combine(_inlineError, _inlineNotice) { e, n -> e to n },
        ) { txs, tgs, links, months, feedback ->
            LedgerBundle(txs, tgs, links, months, feedback.first, feedback.second)
        },
    ) { base, ledger ->
        base.copy(
            transactions = ledger.transactions,
            transferGroups = ledger.transferGroups,
            confirmedLinks = ledger.confirmedLinks,
            forecastHorizonMonths = ledger.forecastMonths,
            inlineError = ledger.error,
            inlineNotice = ledger.notice,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PaisaPilotUiState(isLoading = true),
    )

    private data class PlanBundle(
        val expenses: List<PlannedExpense>,
        val transfers: List<PlannedTransfer>,
        val occurrences: List<PlannedOccurrence>,
        val goals: List<FinancialGoal>,
        val allocations: List<GoalAllocation>,
    )

    private data class LedgerBundle(
        val transactions: List<Transaction>,
        val transferGroups: List<TransferGroup>,
        val confirmedLinks: List<ReconciliationLink>,
        val forecastMonths: Int,
        val error: String?,
        val notice: String?,
    )

    init {
        onDayTick()
        materializeAllPlans(_forecastMonths.value)
    }

    fun onDayTick() {
        dayTick.tryEmit(Unit)
    }

    fun clearFeedback() {
        _inlineError.value = null
        _inlineNotice.value = null
    }

    fun setForecastHorizonMonths(months: Int) {
        _forecastMonths.value = months
        materializeAllPlans(months)
    }

    fun materializeAllPlans(months: Int = _forecastMonths.value) {
        viewModelScope.launch {
            val profile = container.profileRepo.getProfile() ?: return@launch
            val horizonEnd = container.timeProvider.todayIn(profile.financialZoneId).plusMonths(months.toLong())
            container.planRepo.getAllIncomes().forEach {
                container.materializeRecurringPlans(PlanType.INCOME, it.id, horizonEnd)
            }
            container.planRepo.getAllExpenses().forEach {
                container.materializeRecurringPlans(PlanType.EXPENSE, it.id, horizonEnd)
            }
            container.planRepo.getAllTransfers().forEach {
                container.materializeRecurringPlans(PlanType.TRANSFER, it.id, horizonEnd)
            }
        }
    }

    fun completeOnboarding(
        displayName: String,
        financialZoneId: ZoneId,
        firstAccountName: String,
        firstAccountType: AccountType,
        openingBalancePaise: Long,
        cutoffAt: Instant,
    ) {
        viewModelScope.launch {
            if (displayName.isBlank()) {
                _inlineError.value = "Display name is required."
                return@launch
            }
            val now = container.timeProvider.now()
            container.profileRepo.saveProfile(
                UserProfile(
                    id = 1L,
                    displayName = displayName.trim(),
                    defaultCurrency = "INR",
                    financialZoneId = financialZoneId,
                    createdAt = now,
                ),
            )
            val res = container.createAccount(
                name = firstAccountName.ifBlank { "Primary Account" },
                type = firstAccountType,
                openingBalancePaise = openingBalancePaise,
                openingBalanceCutoffAt = cutoffAt,
                openingBalanceZoneId = financialZoneId,
            )
            handleResult(res, "Profile and primary account created.")
            onDayTick()
        }
    }

    fun updateFinancialZoneId(zoneId: ZoneId) {
        viewModelScope.launch {
            container.profileRepo.updateFinancialZoneId(zoneId)
            _inlineNotice.value = "Financial timezone updated to ${zoneId.id}."
            onDayTick()
        }
    }

    fun createAccount(
        name: String,
        type: AccountType,
        openingBalancePaise: Long,
        creditLimitPaise: Long? = null,
        accountHint: String? = null,
    ) {
        viewModelScope.launch {
            val res = container.createAccount(
                name = name,
                type = type,
                openingBalancePaise = openingBalancePaise,
                openingBalanceCutoffAt = container.timeProvider.now(),
                creditLimitPaise = creditLimitPaise,
                accountHint = accountHint,
            )
            handleResult(res, "Account added.")
        }
    }

    fun confirmAccountBalance(accountId: String, confirmedPaise: Long) {
        viewModelScope.launch {
            val res = container.confirmAccountBalance(
                accountId = accountId,
                confirmedBalancePaise = confirmedPaise,
                confirmedAt = container.timeProvider.now(),
            )
            handleResult(res, "Confirmed balance updated.")
        }
    }

    fun archiveAccount(accountId: String) {
        viewModelScope.launch {
            val res = container.archiveAccount(accountId)
            handleResult(res, "Account archived.")
        }
    }

    fun createLiability(
        name: String,
        type: LiabilityType,
        frequency: RecurrenceFrequency,
        count: Int,
        installmentPaise: Long,
        firstDueDate: LocalDate,
        linkedAccountId: String?,
        paymentAccountId: String?,
    ) {
        viewModelScope.launch {
            val res = container.createLiabilityWithSchedule(
                name = name,
                type = type,
                frequency = frequency,
                initialInstallmentCount = count,
                installmentPaise = installmentPaise,
                firstDueDate = firstDueDate,
                linkedAccountId = linkedAccountId,
                paymentAccountId = paymentAccountId,
            )
            handleResult(res, "Liability created with $count scheduled installment(s).")
        }
    }

    fun adjustLiabilitySchedule(
        liabilityId: String,
        targetCount: Int,
        newStartDate: LocalDate? = null,
        newFrequency: RecurrenceFrequency? = null,
    ) {
        viewModelScope.launch {
            val res = container.adjustLiabilitySchedule(
                liabilityId = liabilityId,
                targetUnsettledCount = targetCount,
                newStartDate = newStartDate,
                newFrequency = newFrequency,
            )
            handleResult(res, "Installment schedule updated.")
        }
    }

    fun createNonLiabilityExpense(
        name: String,
        category: String,
        amountPaise: Long,
        frequency: RecurrenceFrequency,
        anchorDate: LocalDate,
        sourceAccountId: String?,
    ) {
        viewModelScope.launch {
            val res = container.createNonLiabilityPlan.createExpense(
                name = name,
                category = category,
                amountPaise = amountPaise,
                frequency = frequency,
                anchorDate = anchorDate,
                sourceAccountId = sourceAccountId,
            )
            handleResult(res, "Planned expense created.")
            materializeAllPlans()
        }
    }

    fun createGoal(name: String, goalType: GoalType, targetPaise: Long) {
        viewModelScope.launch {
            val res = container.goalAllocation.createGoal(name = name, goalType = goalType, targetPaise = targetPaise)
            handleResult(res, "Goal created.")
        }
    }

    fun postManualTransaction(
        accountId: String?,
        type: TransactionType,
        direction: TransactionDirection,
        amountPaise: Long,
        category: String,
        merchant: String?,
    ) {
        viewModelScope.launch {
            val profile = container.profileRepo.getProfile() ?: run {
                _inlineError.value = DomainError.ProfileNotInitialized.toUserMessage()
                return@launch
            }
            val tx = Transaction(
                id = java.util.UUID.randomUUID().toString(),
                accountId = accountId,
                assignmentStatus = if (accountId != null) AssignmentStatus.ASSIGNED else AssignmentStatus.UNASSIGNED_ACCOUNT,
                type = type,
                direction = direction,
                amountPaise = amountPaise,
                category = category,
                merchant = merchant?.takeIf { it.isNotBlank() },
                occurredAt = container.timeProvider.now(),
                occurredZoneId = profile.financialZoneId,
                source = TransactionSource.MANUAL,
            )
            handleResult(container.ledgerMutation.post(tx), "Transaction recorded.")
        }
    }

    fun assignAccount(txId: String, accountId: String) {
        viewModelScope.launch {
            handleResult(container.ledgerMutation.assignAccountToTransaction(txId, accountId), "Account assigned.")
        }
    }

    fun postPairedTransfer(srcId: String, dstId: String, amountPaise: Long) {
        viewModelScope.launch {
            val profile = container.profileRepo.getProfile() ?: return@launch
            val res = container.transferLifecycle.postPaired(
                sourceAccountId = srcId,
                destinationAccountId = dstId,
                amountPaise = amountPaise,
                occurredZoneId = profile.financialZoneId,
            )
            handleResult(res, "Paired transfer recorded.")
        }
    }

    fun skipOccurrence(occurrenceId: String) {
        viewModelScope.launch {
            handleResult(container.reconciliation.skipOccurrence(occurrenceId), "Occurrence skipped.")
        }
    }

    fun reopenSkippedOccurrence(occurrenceId: String) {
        viewModelScope.launch {
            handleResult(container.reconciliation.reopenSkippedOccurrence(occurrenceId), "Occurrence reopened.")
        }
    }

    private fun <T> handleResult(res: DomainResult<T>, successMessage: String) {
        when (res) {
            is DomainResult.Ok -> {
                _inlineError.value = null
                _inlineNotice.value = successMessage
            }
            is DomainResult.Err -> {
                _inlineNotice.value = null
                _inlineError.value = res.error.toUserMessage()
            }
        }
    }
}

