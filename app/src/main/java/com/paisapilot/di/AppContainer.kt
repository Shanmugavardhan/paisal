package com.paisapilot.di

import android.content.Context
import com.paisapilot.application.*
import com.paisapilot.data.*
import com.paisapilot.data.security.SqlCipherKeyManager
import com.paisapilot.domain.SystemTimeProvider
import com.paisapilot.domain.TimeProvider
import com.paisapilot.domain.ports.DirectInboxSmsPort

/**
 * Lightweight manual DI container (`10-SYSTEM-ARCHITECTURE.md` §6, `ADR-008`).
 * Wires DB, `RoomTransactionRunner`, 6 repositories, `DashboardStateAssembler`,
 * `DirectInboxSmsPort`, `TimeProvider`, and all 16 use cases.
 */
class AppContainer(
    val db: PaisaPilotDatabase,
    val directInboxSmsPort: DirectInboxSmsPort,
    val timeProvider: TimeProvider = SystemTimeProvider(),
) {
    val txRunner = RoomTransactionRunner(db)

    val profileRepo = RoomProfileRepository(db.profileDao())
    val accountRepo = RoomAccountRepository(db.accountDao())
    val planRepo = RoomPlanRepository(db.planDao(), timeProvider)
    val ledgerRepo = RoomLedgerRepository(db.ledgerDao(), timeProvider)
    val reconRepo = RoomReconciliationRepository(db.reconciliationDao(), timeProvider)
    val goalRepo = RoomGoalRepository(db.goalDao(), timeProvider)
    val v2Dao = db.v2UxDao()

    val dashboardAssembler = DashboardStateAssembler(db, timeProvider)

    // All 16 Use Cases (`10-SYSTEM-ARCHITECTURE.md` §3.3)
    val createLiabilityWithSchedule = CreateLiabilityWithScheduleUseCase(txRunner, profileRepo, accountRepo, planRepo, timeProvider)
    val createNonLiabilityPlan = CreateNonLiabilityPlanUseCase(txRunner, profileRepo, planRepo, timeProvider)
    val adjustLiabilitySchedule = AdjustLiabilityScheduleUseCase(txRunner, profileRepo, planRepo, reconRepo, timeProvider)
    val editLiabilityOrdinaryField = EditLiabilityOrdinaryFieldUseCase(txRunner, profileRepo, planRepo, reconRepo, timeProvider)
    val editNonLiabilityPlan = EditNonLiabilityPlanUseCase(txRunner, profileRepo, planRepo, reconRepo, timeProvider)
    val materializeRecurringPlans = MaterializeRecurringPlansUseCase(txRunner, planRepo)
    val archivePlan = ArchivePlanUseCase(txRunner, profileRepo, planRepo, reconRepo, timeProvider)
    val transferLifecycle = TransferLifecycleUseCase(txRunner, accountRepo, ledgerRepo, planRepo, reconRepo, timeProvider)
    val cardEmiConversion = CardEmiConversionUseCase(txRunner, accountRepo, ledgerRepo, planRepo, reconRepo, timeProvider)
    val reconciliation = ReconciliationUseCase(txRunner, ledgerRepo, planRepo, reconRepo, timeProvider)
    val ledgerMutation = LedgerMutationUseCase(txRunner, accountRepo, ledgerRepo, planRepo, reconRepo, timeProvider)
    val importBankSms = ImportBankSmsUseCase(txRunner, accountRepo, ledgerRepo)
    val goalAllocation = GoalAllocationUseCase(txRunner, goalRepo, accountRepo, ledgerRepo, timeProvider)
    val createAccount = CreateAccountUseCase(txRunner, profileRepo, accountRepo, timeProvider)
    val updateAccountMetadata = UpdateAccountMetadataUseCase(txRunner, accountRepo)
    val archiveAccount = ArchiveAccountUseCase(txRunner, accountRepo, ledgerRepo, goalRepo, planRepo, timeProvider)
    val confirmAccountBalance = ConfirmAccountBalanceUseCase(txRunner, accountRepo, ledgerRepo)

    companion object {
        fun keyManager(context: Context): SqlCipherKeyManager = SqlCipherKeyManager(context.applicationContext)
    }
}

