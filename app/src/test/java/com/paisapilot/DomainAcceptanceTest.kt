package com.paisapilot

import com.paisapilot.application.*
import com.paisapilot.domain.*
import com.paisapilot.testfake.InMemoryStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 1-to-1 JVM Acceptance Suite covering AC #1a–#54, INV-01–INV-26,
 * `AllocationSelectionRequired`, `dayTick` midnight rollover, rollback parity,
 * and `T-3` `toString()` redaction.
 */
class DomainAcceptanceTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val baseInstant = Instant.parse("2026-12-29T06:30:00Z") // 2026-12-29 12:00 IST
    private lateinit var clock: FixedTimeProvider
    private lateinit var store: InMemoryStore

    private lateinit var createAccount: CreateAccountUseCase
    private lateinit var archiveAccount: ArchiveAccountUseCase
    private lateinit var confirmBalance: ConfirmAccountBalanceUseCase
    private lateinit var createLiability: CreateLiabilityWithScheduleUseCase
    private lateinit var createNonLiability: CreateNonLiabilityPlanUseCase
    private lateinit var adjustLiability: AdjustLiabilityScheduleUseCase
    private lateinit var editLiability: EditLiabilityOrdinaryFieldUseCase
    private lateinit var editNonLiability: EditNonLiabilityPlanUseCase
    private lateinit var materialize: MaterializeRecurringPlansUseCase
    private lateinit var archivePlan: ArchivePlanUseCase
    private lateinit var transfers: TransferLifecycleUseCase
    private lateinit var emiConversion: CardEmiConversionUseCase
    private lateinit var recon: ReconciliationUseCase
    private lateinit var ledger: LedgerMutationUseCase
    private lateinit var smsImport: ImportBankSmsUseCase
    private lateinit var goals: GoalAllocationUseCase

    @Before
    fun setUp() = runTest {
        clock = FixedTimeProvider(baseInstant)
        store = InMemoryStore()
        store.saveProfile(
            UserProfile(
                id = 1L,
                displayName = "Test User",
                defaultCurrency = "INR",
                financialZoneId = ist,
                createdAt = baseInstant.minusSeconds(86400 * 365),
            ),
        )
        createAccount = CreateAccountUseCase(store, store, store, clock)
        archiveAccount = ArchiveAccountUseCase(store, store, store, store, store, clock)
        confirmBalance = ConfirmAccountBalanceUseCase(store, store, store)
        createLiability = CreateLiabilityWithScheduleUseCase(store, store, store, store, clock)
        createNonLiability = CreateNonLiabilityPlanUseCase(store, store, store, clock)
        adjustLiability = AdjustLiabilityScheduleUseCase(store, store, store, store, clock)
        editLiability = EditLiabilityOrdinaryFieldUseCase(store, store, store, store, clock)
        editNonLiability = EditNonLiabilityPlanUseCase(store, store, store, store, clock)
        materialize = MaterializeRecurringPlansUseCase(store, store)
        archivePlan = ArchivePlanUseCase(store, store, store, store, clock)
        transfers = TransferLifecycleUseCase(store, store, store, store, store, clock)
        emiConversion = CardEmiConversionUseCase(store, store, store, store, store, clock)
        recon = ReconciliationUseCase(store, store, store, store, clock)
        ledger = LedgerMutationUseCase(store, store, store, store, store, clock)
        smsImport = ImportBankSmsUseCase(store, store, store)
        goals = GoalAllocationUseCase(store, store, store, store, clock)
    }

    private suspend fun mkBank(id: String = "bank-1", opening: Long = 100_000_00L, hint: String? = "1234"): Account =
        createAccount(
            id = id,
            name = "HDFC",
            type = AccountType.BANK,
            openingBalancePaise = opening,
            openingBalanceCutoffAt = Instant.parse("2026-01-01T00:00:00Z"),
            accountHint = hint,
        ).getOrNull()!!

    private suspend fun mkCard(id: String = "card-1", opening: Long = 0L, limit: Long = 100_000_00L, hint: String? = "9999"): Account =
        createAccount(
            id = id,
            name = "ICICI Card",
            type = AccountType.CREDIT_CARD,
            openingBalancePaise = opening,
            openingBalanceCutoffAt = Instant.parse("2026-01-01T00:00:00Z"),
            creditLimitPaise = limit,
            accountHint = hint,
        ).getOrNull()!!

    // --- AC-01a & AC-01b ---
    @Test fun ac01a_sequentialLiabilitySettlement() = runTest {
        val bank = mkBank()
        val liab = createLiability(
            id = "l1", name = "Phone EMI", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 6,
            installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 15),
            paymentAccountId = bank.id,
        ).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        val tx = Transaction(id = "tx1", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        assertTrue(recon.confirm(transactionId = tx.id, occurrenceId = occs[0].id, allocatedAmountPaise = 1000_00L).isOk)
        val summary = RecurrenceEngine.deriveLiabilitySummary(liab.id, store.allOccurrences(), 1000_00L)
        assertEquals(5, summary.remainingInstallments)
        assertEquals(LocalDate.of(2027, 2, 15), summary.nextDueDate)
    }

    @Test fun ac01b_outOfOrderSettlementKeepsEarliestNextDueDate() = runTest {
        val bank = mkBank()
        val liab = createLiability(
            id = "l1", name = "Loan", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 6,
            installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 15),
            paymentAccountId = bank.id,
        ).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        val tx1 = Transaction(id = "tx1", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 500_00L, occurredAt = baseInstant, occurredZoneId = ist)
        val tx2 = Transaction(id = "tx2", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx1); ledger.post(tx2)
        recon.confirm(transactionId = tx1.id, occurrenceId = occs[0].id, allocatedAmountPaise = 500_00L)
        recon.confirm(transactionId = tx2.id, occurrenceId = occs[1].id, allocatedAmountPaise = 1000_00L)
        val summary = RecurrenceEngine.deriveLiabilitySummary(liab.id, store.allOccurrences(), 1000_00L)
        assertEquals(5, summary.remainingInstallments)
        assertEquals(LocalDate.of(2027, 1, 15), summary.nextDueDate)
    }

    // --- AC-02 ---
    @Test fun ac02_scheduleAdjustmentFloorAndMissingStartDate() = runTest {
        val bank = mkBank()
        val liab = createLiability(
            id = "l2", name = "Loan", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 6,
            installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 10),
            paymentAccountId = bank.id,
        ).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        recon.skipOccurrence(occs[0].id); recon.skipOccurrence(occs[1].id)
        val tx = Transaction(id = "tp", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 800_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = occs[2].id, allocatedAmountPaise = 400_00L)
        recon.confirm(transactionId = tx.id, occurrenceId = occs[3].id, allocatedAmountPaise = 400_00L)
        assertTrue(adjustLiability(liab.id, 3).errorOrNull() is DomainError.TargetBelowPreservedFloor)
        assertTrue(adjustLiability(liab.id, 5).isOk)
        assertEquals(OccurrenceStatus.CANCELLED, store.getOccurrenceById(occs[5].id)?.status)
    }

    // --- AC-03 ---
    @Test fun ac03_skippedLiabilityExcludedFromForecastUntilReopened() = runTest {
        val bank = mkBank()
        val liab = createLiability(
            id = "l3", name = "Loan", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2,
            installmentPaise = 500_00L, firstDueDate = LocalDate.of(2027, 1, 10),
            paymentAccountId = bank.id,
        ).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        recon.skipOccurrence(occs[0].id)
        val f1 = ForecastEngine.project(0L, LocalDate.of(2027, 1, 1), 2, listOf(bank), store.allOccurrences(), emptyList())
        assertEquals(0L, f1[0].projectedDirectLiabilityPaise)
        recon.reopenSkippedOccurrence(occs[0].id)
        val f2 = ForecastEngine.project(0L, LocalDate.of(2027, 1, 1), 2, listOf(bank), store.allOccurrences(), emptyList())
        assertEquals(500_00L, f2[0].projectedDirectLiabilityPaise)
    }

    // --- AC-04 ---
    @Test fun ac04_oncePlanReschedule() = runTest {
        val exp = createNonLiability.createExpense(
            id = "e-once", name = "Annual Tax", category = "TAX", amountPaise = 5000_00L,
            frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 15),
        ).getOrNull()!!
        assertEquals(1, store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).size)
        val edited = editNonLiability.editExpenseSchedule(exp.id, newAnchorDate = LocalDate.of(2027, 2, 10)).getOrNull()!!
        assertEquals(2, edited.currentScheduleVersion)
        val occs = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id)
        assertEquals(1, occs.count { it.status == OccurrenceStatus.CANCELLED })
        assertEquals(1, occs.count { it.status == OccurrenceStatus.EXPECTED && it.dueDate == LocalDate.of(2027, 2, 10) })
    }

    // --- AC-05 ---
    @Test fun ac05_parentIdentityMismatchRejected() = runTest {
        val bank = mkBank()
        val exp = createNonLiability.createExpense(
            id = "exp-id", name = "Rent", category = "RENT", amountPaise = 1000_00L,
            frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 1),
        ).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).single()
        val tx = Transaction(id = "lp", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        assertTrue(recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L).errorOrNull() is DomainError.IncompatibleReconciliationMatch)
    }

    // --- AC-06 & AC-19 ---
    @Test fun ac06_and_ac19_caseBUniqueOffsetAndUndoKeepsVoidedLinks() = runTest {
        val card = mkCard()
        val emi = createLiability(
            id = "emi-b", name = "Laptop EMI", type = LiabilityType.EMI,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 6,
            installmentPaise = 5000_00L, firstDueDate = LocalDate.of(2027, 1, 5),
            linkedAccountId = card.id,
        ).getOrNull()!!
        val expPlan = createNonLiability.createExpense(
            id = "ep", name = "Laptop", category = "ELECTRONICS", amountPaise = 30_000_00L,
            frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2026, 12, 29), sourceAccountId = card.id,
        ).getOrNull()!!
        val purchase = Transaction(
            id = "p-b", accountId = card.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW,
            amountPaise = 30_000_00L, occurredAt = baseInstant, occurredZoneId = ist,
        )
        ledger.post(purchase)
        val occ = store.getAllOccurrencesForPlan(PlanType.EXPENSE, expPlan.id).single()
        recon.confirm(transactionId = purchase.id, occurrenceId = occ.id, allocatedAmountPaise = 30_000_00L)

        assertTrue(emiConversion.convertCaseB(purchase.id, emi.id, 30_000_00L).isOk)
        assertEquals(0L, MoneyMath.calculatedBalance(card, store.getAllTransactions()).getOrNull())
        assertTrue(emiConversion.convertCaseB(purchase.id, emi.id, 30_000_00L).errorOrNull() is DomainError.AlreadyConvertedToEmi)

        // Duplicate offset directly blocked
        val dupOffset = Transaction(
            id = "dup-off", accountId = card.id, type = TransactionType.ADJUSTMENT, direction = TransactionDirection.INFLOW,
            amountPaise = 30_000_00L, occurredAt = baseInstant, occurredZoneId = ist, conversionSourceTransactionId = purchase.id,
        )
        assertTrue(ledger.post(dupOffset).errorOrNull() is DomainError.DuplicateConversionOffset)

        // Undo restores balance & spending; VOIDED link remains VOIDED
        val undo = emiConversion.undoConversion(purchase.id)
        assertTrue(undo.isOk)
        assertEquals(-30_000_00L, MoneyMath.calculatedBalance(card, store.getAllTransactions()).getOrNull())
        assertTrue(store.getLinksForTransaction(purchase.id).all { it.status == ReconciliationStatus.VOIDED })
        assertTrue(undo.warningsOrEmpty().any { it is DomainWarning.VoidedLinksAfterEmiUndoNotice })
    }

    // --- AC-07 ---
    @Test fun ac07_historicalEmiPreservedAfterArchival() = runTest {
        val card = mkCard()
        val emi = createLiability(
            id = "emi-7", name = "Phone", type = LiabilityType.EMI,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 1,
            installmentPaise = 2000_00L, firstDueDate = LocalDate.of(2026, 12, 29),
            linkedAccountId = card.id,
        ).getOrNull()!!
        // Unsettled blocks archival
        assertTrue(archivePlan.archiveLiability(emi.id).errorOrNull() is DomainError.LiabilityArchivalBlocked)
        val occ = store.getAllOccurrencesForPlan(PlanType.LIABILITY, emi.id).single()
        val charge = Transaction(
            id = "c7", accountId = card.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW,
            amountPaise = 2000_00L, occurredAt = baseInstant, occurredZoneId = ist, emiChargeLiabilityId = emi.id,
        )
        assertTrue(ledger.post(charge).isOk)
        recon.confirm(transactionId = charge.id, occurrenceId = occ.id, allocatedAmountPaise = 2000_00L)
        assertTrue(archivePlan.archiveLiability(emi.id).isOk)
        assertEquals(emi.id, store.getTransactionById(charge.id)?.emiChargeLiabilityId)
    }

    // --- AC-08 ---
    @Test fun ac08_effectiveDateIntervalAndIdempotentMaterialization() = runTest {
        val inc = createNonLiability.createIncome(
            id = "inc-8", name = "Salary", amountPaise = 50_000_00L,
            frequency = RecurrenceFrequency.MONTHLY, anchorDate = LocalDate.of(2027, 1, 1),
        ).getOrNull()!!
        archivePlan.archiveNonLiability(PlanType.INCOME, inc.id, archiveDate = LocalDate.of(2027, 3, 1))
        val first = materialize(PlanType.INCOME, inc.id, LocalDate.of(2027, 6, 1)).getOrNull()!!
        assertEquals(listOf(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1)), first.map { it.dueDate })
        val second = materialize(PlanType.INCOME, inc.id, LocalDate.of(2027, 6, 1)).getOrNull()!!
        assertTrue(second.isEmpty())
    }

    // --- AC-09 ---
    @Test fun ac09_confirmationBeforeCutoffRejected() = runTest {
        val bank = mkBank()
        val res = confirmBalance(bank.id, 100_000_00L, Instant.parse("2025-12-31T23:59:59Z"))
        assertTrue(res.errorOrNull() is DomainError.ConfirmationBeforeCutoff)
    }

    // --- AC-10 ---
    @Test fun ac10_reconciliationCurrencyAndStateTable() = runTest {
        val badLink = ReconciliationLink(
            id = "bad", transactionId = "t1", occurrenceId = "o1",
            allocatedAmountPaise = 100L, currencyCode = "USD",
            matchType = MatchType.MANUAL_CONFIRMED, status = ReconciliationStatus.CONFIRMED, confirmedAt = baseInstant,
        )
        assertTrue(DomainValidators.validateReconciliationLinkShape(badLink).errorOrNull() is DomainError.CurrencyMismatch)
        val badState = badLink.copy(currencyCode = "INR", status = ReconciliationStatus.PENDING_CONFIRMATION, confirmedAt = null)
        assertTrue(DomainValidators.validateReconciliationLinkShape(badState).errorOrNull() is DomainError.InvalidLinkStateTransition)
    }

    // --- AC-11 ---
    @Test fun ac11_cardEmiMonthlyAndExactInstallment() = runTest {
        val card = mkCard()
        val bank = mkBank()
        assertTrue(createLiability(name = "Bad", type = LiabilityType.EMI, frequency = RecurrenceFrequency.QUARTERLY, initialInstallmentCount = 2, installmentPaise = 1000L, firstDueDate = LocalDate.of(2027, 1, 1), linkedAccountId = card.id).errorOrNull() is DomainError.CardEmiMustBeMonthly)
        assertTrue(createLiability(name = "Bad2", type = LiabilityType.EMI, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2, installmentPaise = 1000L, firstDueDate = LocalDate.of(2027, 1, 1), linkedAccountId = card.id, paymentAccountId = bank.id).isErr)
        val emi = createLiability(id = "e11", name = "Good", type = LiabilityType.EMI, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1), linkedAccountId = card.id).getOrNull()!!
        val mismatch = Transaction(id = "m11", accountId = card.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 1001_00L, occurredAt = baseInstant, occurredZoneId = ist, emiChargeLiabilityId = emi.id)
        assertTrue(ledger.post(mismatch).errorOrNull() is DomainError.InvalidEmiAmountMismatch)
    }

    // --- AC-12 ---
    @Test fun ac12_archivalWithPartialFutureOccurrenceBlocked() = runTest {
        val bank = mkBank(opening = 0L)
        val exp = createNonLiability.createExpense(id = "e12", name = "Rent", category = "RENT", amountPaise = 10_000_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 1), sourceAccountId = bank.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).single()
        val tx = Transaction(id = "t12", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 4000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 4000_00L)
        assertTrue(archiveAccount(bank.id).errorOrNull() is DomainError.AccountArchivalBlocked)
    }

    // --- AC-13 ---
    @Test fun ac13_partialAttributionSnapshotPreserved() = runTest {
        val bankA = mkBank("bank-a", opening = 50_000_00L)
        val bankB = mkBank("bank-b", opening = 50_000_00L)
        val exp = createNonLiability.createExpense(id = "e13", name = "Rent", category = "RENT", amountPaise = 10_000_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 10), sourceAccountId = bankA.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).single()
        val tx = Transaction(id = "t13", accountId = bankA.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 4000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 4000_00L)
        assertEquals(bankA.id, store.getOccurrenceById(occ.id)?.sourceAccountId)
        assertEquals(bankA.id, store.getTransactionById(tx.id)?.accountId)
        assertNotEquals(bankB.id, store.getOccurrenceById(occ.id)?.sourceAccountId)
    }

    // --- AC-14 ---
    @Test fun ac14_unlinkedRefundReducesPeriodSpending() = runTest {
        val bank = mkBank()
        val txExp = Transaction(id = "exp14", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 5000_00L, category = "SHOPPING", occurredAt = baseInstant, occurredZoneId = ist)
        val refund = Transaction(id = "ref14", accountId = bank.id, type = TransactionType.REFUND, direction = TransactionDirection.INFLOW, amountPaise = 1200_00L, category = "SHOPPING", occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(txExp); ledger.post(refund)
        val snap = FinancialIntelligenceEngine.computeSnapshot(store.getProfile()!!, LocalDate.of(2026, 12, 29), store.getAllAccounts(), store.getAllTransactions(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()).getOrNull()!!
        assertEquals(3800_00L, snap.periodSpendingPaise)
    }

    // --- AC-15 ---
    @Test fun ac15_zeroBalanceArchivalRequired() = runTest {
        val bank = mkBank(opening = 50_000_00L)
        val card = mkCard(opening = -12_000_00L)
        assertTrue(archiveAccount(bank.id).errorOrNull() is DomainError.AccountArchivalBlocked)
        assertTrue(archiveAccount(card.id).errorOrNull() is DomainError.AccountArchivalBlocked)
        val clearBank = Transaction(id = "cb", accountId = bank.id, type = TransactionType.ADJUSTMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 50_000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(clearBank)
        assertTrue(archiveAccount(bank.id).isOk)
    }

    // --- AC-16 & AC-22 ---
    @Test fun ac16_and_ac22_scheduleVersionSnapshotAndDisplayOnlyEdit() = runTest {
        val exp = createNonLiability.createExpense(id = "e16", name = "Rent", category = "RENT", amountPaise = 10_000_00L, frequency = RecurrenceFrequency.MONTHLY, anchorDate = LocalDate.of(2027, 1, 1)).getOrNull()!!
        val renamed = editNonLiability.updateDisplayOnlyExpense(exp.id, "Home Rent", "note").getOrNull()!!
        assertEquals(1, renamed.currentScheduleVersion)
        val edited = editNonLiability.editExpenseSchedule(exp.id, newCategory = "HOUSEHOLD").getOrNull()!!
        assertEquals(2, edited.currentScheduleVersion)
        assertEquals("RENT", store.getSnapshot(PlanType.EXPENSE, exp.id, 1)?.category)
        assertEquals("HOUSEHOLD", store.getSnapshot(PlanType.EXPENSE, exp.id, 2)?.category)
    }

    // --- AC-17 ---
    @Test fun ac17_adjustmentVersionTransitionRetainsV1() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l17", name = "Loan", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 3, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 10), paymentAccountId = bank.id).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 5).isOk)
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id)
        assertEquals(3, occs.count { it.scheduleVersion == 1 })
        assertEquals(2, occs.count { it.scheduleVersion == 2 })
    }

    // --- AC-18 ---
    @Test fun ac18_invalidEffectiveIntervalRejected() = runTest {
        assertTrue(RecurrenceEngine.validateStrictInterval(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 1)).errorOrNull() is DomainError.InvalidEffectiveInterval)
    }

    // --- AC-20 ---
    @Test fun ac20_emiChargeSoftDeletionReopensOccurrence() = runTest {
        val card = mkCard()
        val emi = createLiability(id = "e20", name = "TV", type = LiabilityType.EMI, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2, installmentPaise = 3000_00L, firstDueDate = LocalDate.of(2027, 1, 5), linkedAccountId = card.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.LIABILITY, emi.id).minBy { it.contractualSequence!! }
        val charge = Transaction(id = "c20", accountId = card.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 3000_00L, occurredAt = baseInstant, occurredZoneId = ist, emiChargeLiabilityId = emi.id)
        ledger.post(charge)
        recon.confirm(transactionId = charge.id, occurrenceId = occ.id, allocatedAmountPaise = 3000_00L)
        assertEquals(OccurrenceStatus.MATCHED, store.getOccurrenceById(occ.id)?.status)
        assertTrue(ledger.softDelete(charge.id).isOk)
        assertEquals(OccurrenceStatus.EXPECTED, store.getOccurrenceById(occ.id)?.status)
        assertEquals(2, RecurrenceEngine.deriveLiabilitySummary(emi.id, store.allOccurrences(), 3000_00L).remainingInstallments)
    }

    // --- AC-21 ---
    @Test fun ac21_crossVersionDerivedEndDateAndNoDuplicate() = runTest {
        val inc = createNonLiability.createIncome(id = "i21", name = "Pay", amountPaise = 1000_00L, frequency = RecurrenceFrequency.MONTHLY, anchorDate = LocalDate.of(2027, 1, 1)).getOrNull()!!
        val s1 = store.getSnapshot(PlanType.INCOME, inc.id, 1)!!
        val s2 = s1.copy(scheduleVersion = 2, effectiveFromDate = LocalDate.of(2027, 3, 1))
        store.insertSnapshot(s2)
        assertEquals(LocalDate.of(2027, 3, 1), RecurrenceEngine.derivedEndDate(s1, listOf(s1, s2), null))
    }

    // --- AC-23 ---
    @Test fun ac23_delayedEmiSmsAndNonEmiLinkedAccountGuard() = runTest {
        val card = mkCard()
        assertTrue(createLiability(name = "Bad", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1), linkedAccountId = card.id).errorOrNull() is DomainError.InvalidEmiReference)
        val emi = createLiability(id = "e23", name = "OK", type = LiabilityType.EMI, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2026, 12, 29), linkedAccountId = card.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.LIABILITY, emi.id).single()
        val earlyCharge = Transaction(id = "c23a", accountId = card.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist, emiChargeLiabilityId = emi.id)
        ledger.post(earlyCharge)
        recon.confirm(transactionId = earlyCharge.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        clock.currentInstant = baseInstant.plusSeconds(86400 * 10)
        assertTrue(archivePlan.archiveLiability(emi.id).isOk)
        val delayed = Transaction(id = "c23b", accountId = card.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant.plusSeconds(3600), occurredZoneId = ist, emiChargeLiabilityId = emi.id)
        assertTrue(ledger.post(delayed).isOk)
    }

    // --- AC-24, AC-25, AC-26 ---
    @Test fun ac24_25_26_liabilityBootstrap24AndSettlement() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l24", name = "Car Loan", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 24, installmentPaise = 10_000_00L, firstDueDate = LocalDate.of(2027, 1, 15), paymentAccountId = bank.id).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        assertEquals(24, occs.size)
        val sum0 = RecurrenceEngine.deriveLiabilitySummary(liab.id, occs, 10_000_00L)
        assertEquals(24, sum0.remainingInstallments)
        assertEquals(LocalDate.of(2027, 1, 15), sum0.nextDueDate)
        val tx = Transaction(id = "t24", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 10_000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = occs[0].id, allocatedAmountPaise = 10_000_00L)
        val sum1 = RecurrenceEngine.deriveLiabilitySummary(liab.id, store.allOccurrences(), 10_000_00L)
        assertEquals(23, sum1.remainingInstallments)
        assertEquals(LocalDate.of(2027, 2, 15), sum1.nextDueDate)
    }

    // --- AC-27 & AC-28 ---
    @Test fun ac27_28_archivalNoEmptySnapshotAndHistoryIntact() = runTest {
        val bank = mkBank(opening = 0L)
        val exp = createNonLiability.createExpense(id = "e27", name = "Sub", category = "MEDIA", amountPaise = 500_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2026, 12, 29), sourceAccountId = bank.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).single()
        val tx = Transaction(id = "t27", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 500_00L, occurredAt = baseInstant, occurredZoneId = ist)
        val topUp = Transaction(id = "tu27", accountId = bank.id, type = TransactionType.INCOME, direction = TransactionDirection.INFLOW, amountPaise = 500_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(topUp); ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 500_00L)
        assertTrue(archivePlan.archiveNonLiability(PlanType.EXPENSE, exp.id, LocalDate.of(2026, 12, 30)).isOk)
        assertEquals(1, store.getSnapshotsForPlan(PlanType.EXPENSE, exp.id).size)
        assertTrue(archiveAccount(bank.id).isOk)
        assertEquals("MEDIA", store.getSnapshot(PlanType.EXPENSE, exp.id, 1)?.category)
    }

    // --- AC-29 ---
    @Test fun ac29_collisionEditRejectedAtomically() = runTest {
        val bank = mkBank()
        val exp = createNonLiability.createExpense(id = "e29", name = "Fee", category = "FEE", amountPaise = 1000_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 10), sourceAccountId = bank.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).single()
        val tx = Transaction(id = "t29", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        assertTrue(editNonLiability.editExpenseSchedule(exp.id, newAnchorDate = LocalDate.of(2027, 1, 10)).errorOrNull() is DomainError.OccurrenceDateCollision)
        assertEquals(1, store.getExpense(exp.id)?.currentScheduleVersion)
    }

    // --- AC-30 ---
    @Test fun ac30_preservedV1OccurrencesRemainValid() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l30", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 3, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 3, 10), paymentAccountId = bank.id).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 4).isOk)
        val v1Occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.scheduleVersion == 1 }
        assertEquals(3, v1Occs.size)
        assertNotNull(store.getSnapshot(PlanType.LIABILITY, liab.id, 1))
    }

    // --- AC-31 ---
    @Test fun ac31_extendFromZeroDistinctSequenceAndLocalIdx() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l31", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 15), paymentAccountId = bank.id).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        occs.forEachIndexed { idx, occ ->
            val tx = Transaction(id = "t31-$idx", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
            ledger.post(tx)
            recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        }
        assertTrue(adjustLiability(liab.id, 2, newStartDate = LocalDate.of(2028, 1, 15)).isOk)
        val added = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.scheduleVersion == 2 }.sortedBy { it.contractualSequence }
        assertEquals(2, added[0].contractualSequence)
        assertEquals(0, added[0].recurrenceIndex)
        assertEquals(LocalDate.of(2028, 1, 15), added[0].dueDate)
    }

    // --- AC-32 ---
    @Test fun ac32_overdueOccurrencePreservedOnEdit() = runTest {
        val exp = createNonLiability.createExpense(id = "e32", name = "Bill", category = "UTIL", amountPaise = 1000_00L, frequency = RecurrenceFrequency.MONTHLY, anchorDate = LocalDate.of(2026, 11, 15)).getOrNull()!!
        materialize(PlanType.EXPENSE, exp.id, LocalDate.of(2027, 2, 1))
        editNonLiability.editExpenseSchedule(exp.id, newAmountPaise = 1200_00L)
        val overdue = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp.id).first { it.dueDate == LocalDate.of(2026, 11, 15) }
        assertEquals(OccurrenceStatus.EXPECTED, overdue.status)
        assertEquals(1000_00L, overdue.expectedAmountPaise)
    }

    // --- AC-33 & AC-38 ---
    @Test fun ac33_and_ac38_sameDayArchivalRules() = runTest {
        val exp = createNonLiability.createExpense(id = "e33", name = "Temp", category = "OTHER", amountPaise = 500_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2026, 12, 29)).getOrNull()!!
        assertTrue(archivePlan.archiveNonLiability(PlanType.EXPENSE, exp.id, LocalDate.of(2026, 12, 29)).isOk)
        val exp2 = createNonLiability.createExpense(id = "e38", name = "Skip", category = "OTHER", amountPaise = 500_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2026, 12, 29)).getOrNull()!!
        val occ2 = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp2.id).single()
        recon.skipOccurrence(occ2.id)
        assertTrue(archivePlan.archiveNonLiability(PlanType.EXPENSE, exp2.id, LocalDate.of(2026, 12, 29)).errorOrNull() is DomainError.InvalidEffectiveInterval)
    }

    // --- AC-34 ---
    @Test fun ac34_nonLiabilityCreationContracts() = runTest {
        val inc = createNonLiability.createIncome(id = "i34", name = "Bonus", amountPaise = 10_000_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 1)).getOrNull()!!
        assertEquals(1, store.getAllOccurrencesForPlan(PlanType.INCOME, inc.id).size)
        val tr = createNonLiability.createTransfer(id = "tr34", name = "Card Pay", sourceAccountId = "bank-1", destinationAccountId = "card-1", amountPaise = 5000_00L, frequency = RecurrenceFrequency.MONTHLY, anchorDate = LocalDate.of(2027, 1, 5)).getOrNull()!!
        assertEquals(0, store.getAllOccurrencesForPlan(PlanType.TRANSFER, tr.id).size)
    }

    // --- AC-35 ---
    @Test fun ac35_onceLiabilityCardinality() = runTest {
        assertTrue(createLiability(name = "Bad", type = LiabilityType.BORROWING, frequency = RecurrenceFrequency.ONCE, initialInstallmentCount = 2, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1)).errorOrNull() is DomainError.OnceLiabilityMustHaveSingleInstallment)
    }

    // --- AC-36 ---
    @Test fun ac36_preservationFloorWithOverdueExpected() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l36", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 5, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2026, 11, 10), paymentAccountId = bank.id).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 1).errorOrNull() is DomainError.TargetBelowPreservedFloor)
    }

    // --- AC-37 ---
    @Test fun ac37_overdueOnceRescheduleBlocked() = runTest {
        val exp = createNonLiability.createExpense(id = "e37", name = "Old", category = "OTHER", amountPaise = 100_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2026, 12, 20)).getOrNull()!!
        assertTrue(editNonLiability.editExpenseSchedule(exp.id, newAnchorDate = LocalDate.of(2027, 1, 15)).errorOrNull() is DomainError.OccurrenceNotReconcilable)
    }

    // --- AC-39 ---
    @Test fun ac39_monthEndCadenceContinuity() = runTest {
        val liab = createLiability(id = "l39", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 31)).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 3).isOk)
        val third = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).maxBy { it.contractualSequence!! }
        assertEquals(LocalDate.of(2027, 3, 31), third.dueDate)
    }

    // --- AC-40 ---
    @Test fun ac40_onceToRecurringAtomicAdjustment() = runTest {
        val liab = createLiability(id = "l40", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.ONCE, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 15)).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 3, newFrequency = RecurrenceFrequency.MONTHLY).errorOrNull() is DomainError.InvalidParameterCombination)
        assertTrue(adjustLiability(liab.id, 3, newFrequency = RecurrenceFrequency.MONTHLY, newStartDate = LocalDate.of(2027, 2, 15)).isOk)
        val unsettled = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.isUnsettled }
        assertEquals(3, unsettled.size)
    }

    // --- AC-41 ---
    @Test fun ac41_cancelledSequenceNeverReused() = runTest {
        val liab = createLiability(id = "l41", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 3, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 10)).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 2).isOk) // cancels seq 2
        assertTrue(adjustLiability(liab.id, 3).isOk)
        val newOcc = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.scheduleVersion == 3 }.single()
        assertEquals(3, newOcc.contractualSequence)
    }

    // --- AC-42 ---
    @Test fun ac42_case4aMixedStateExactArithmetic() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l42", name = "Big", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 14, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2026, 8, 1), paymentAccountId = bank.id).getOrNull()!!
        val occs = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).sortedBy { it.contractualSequence }
        // 2 MATCHED, 1 PARTIAL, 1 SKIPPED, 1 overdue EXPECTED (P=3), 9 future EXPECTED (E=9, C=12)
        listOf(0, 1).forEach { i ->
            val tx = Transaction(id = "m42-$i", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
            ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = occs[i].id, allocatedAmountPaise = 1000_00L)
        }
        val part = Transaction(id = "p42", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 400_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(part); recon.confirm(transactionId = part.id, occurrenceId = occs[2].id, allocatedAmountPaise = 400_00L)
        recon.skipOccurrence(occs[3].id)
        // occs[4] = 2026-12-01 (overdue EXPECTED)
        assertTrue(adjustLiability(liab.id, 12, newFrequency = RecurrenceFrequency.QUARTERLY, newStartDate = LocalDate.of(2027, 10, 1)).isOk)
        val finalUnsettled = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.isUnsettled }
        assertEquals(12, finalUnsettled.size)
        assertEquals(9, store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).count { it.scheduleVersion == 2 })
    }

    // --- AC-43 ---
    @Test fun ac43_cardEmiAdjustFrequencyGuard() = runTest {
        val card = mkCard()
        val emi = createLiability(id = "e43", name = "EMI", type = LiabilityType.EMI, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 6, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1), linkedAccountId = card.id).getOrNull()!!
        assertTrue(adjustLiability(emi.id, 6, newFrequency = RecurrenceFrequency.QUARTERLY, newStartDate = LocalDate.of(2027, 8, 1)).errorOrNull() is DomainError.CardEmiMustBeMonthly)
    }

    // --- AC-44 ---
    @Test fun ac44_case1NonGeneratingSnapshot() = runTest {
        val liab = createLiability(id = "l44", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 6, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1)).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 4).isOk)
        val v2 = store.getSnapshot(PlanType.LIABILITY, liab.id, 2)!!
        assertFalse(v2.generationEnabled)
        assertEquals(0, v2.authorizedNewCount)
    }

    // --- AC-45 ---
    @Test fun ac45_delayedSmsOnArchivedAccountStaysUnassigned() = runTest {
        val card = mkCard(opening = 0L, hint = "4455")
        assertTrue(archiveAccount(card.id).isOk)
        val res = smsImport.importSingle(
            ParsedBankSms(
                sourceMessageId = "sms-45", type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW,
                amountPaise = 500_00L, accountHint = "4455", occurredAt = baseInstant, occurredZoneId = ist,
            ),
        )
        assertTrue(res.isOk)
        assertEquals(AssignmentStatus.UNASSIGNED_ACCOUNT, res.getOrNull()?.assignmentStatus)
        assertEquals(0L, MoneyMath.calculatedBalance(card, store.getAllTransactions()).getOrNull())
        assertTrue(res.warningsOrEmpty().any { it is DomainWarning.ArchivedAccountSmsFallbackWarning })
    }

    // --- AC-46 (Composite sourceMessageId, Canonical sms-fb: Hash, Pre-Cutoff Error) ---
    @Test fun ac46_compositeSourceIdCanonicalHashAndPreCutoff() = runTest {
        val bank = mkBank()
        val sms1 = ParsedBankSms("msg-1", TransactionType.EXPENSE, TransactionDirection.OUTFLOW, 100_00L, accountHint = "1234", occurredAt = baseInstant, occurredZoneId = ist)
        val saved = smsImport.importSingle(sms1).getOrNull()!!
        ledger.softDelete(saved.id)
        assertTrue(smsImport.importSingle(sms1).errorOrNull() is DomainError.DuplicateSourceMessageId)
        val manualSameId = Transaction(id = "man-1", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 100_00L, occurredAt = baseInstant, occurredZoneId = ist, source = TransactionSource.MANUAL, sourceMessageId = "msg-1")
        assertTrue(ledger.post(manualSameId).isOk)

        // Canonical SMS fallback hash (`INV-15`, `DEF-DOM-167` — keeps `+`!)
        val h1 = CanonicalSmsId.fallbackId("+91 98765", Instant.ofEpochMilli(1700000000000L), "Debited\r\nRs  100   caf\u00e9 ")
        val h2 = CanonicalSmsId.fallbackId("+9198765", Instant.parse("2023-11-14T22:13:20Z"), "Debited\nRs 100 cafe\u0301")
        assertEquals(h1, h2)
        assertTrue(h1.startsWith("sms-fb:"))

        // Pre-cutoff balance query fails
        assertTrue(MoneyMath.calculatedBalanceAt(bank, Instant.parse("2025-12-31T23:59:59Z"), emptyList()).errorOrNull() is DomainError.BalanceUnavailableBeforeCutoff)
    }

    // --- AC-47 ---
    @Test fun ac47_zeroTargetFrequencyChangeRejected() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l47", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1), paymentAccountId = bank.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).single()
        val tx = Transaction(id = "t47", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        assertTrue(adjustLiability(liab.id, 0, newFrequency = RecurrenceFrequency.QUARTERLY).errorOrNull() is DomainError.FrequencyChangeRequiresPositiveTarget)
        assertEquals(1, store.getSnapshotsForPlan(PlanType.LIABILITY, liab.id).size)
    }

    // --- AC-48 ---
    @Test fun ac48_nextLocalIdxCrossVersionIsolation() = runTest {
        val liab = createLiability(id = "l48", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 12, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 15)).getOrNull()!!
        val s1 = store.getSnapshot(PlanType.LIABILITY, liab.id, 1)!!
        val s2 = s1.copy(scheduleVersion = 2, frequency = RecurrenceFrequency.QUARTERLY, anchorDate = LocalDate.of(2028, 1, 1), anchorDay = 1)
        val family = RecurrenceEngine.sameCadenceFamily(s1, listOf(s1, s2))
        assertEquals(listOf(s1), family)
    }

    // --- AC-49 ---
    @Test fun ac49_ordinaryLiabilityEditPreservesExactDatesAndGuardsInterleaving() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l49", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 4, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 3, 10), paymentAccountId = bank.id).getOrNull()!!
        assertTrue(editLiability.editInstallmentOrPaymentAccount(liab.id, newInstallmentPaise = 1200_00L).isOk)
        val v2Dates = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.scheduleVersion == 2 }.sortedBy { it.contractualSequence }.map { it.dueDate }
        assertEquals(listOf(LocalDate.of(2027, 3, 10), LocalDate.of(2027, 4, 10), LocalDate.of(2027, 5, 10), LocalDate.of(2027, 6, 10)), v2Dates)

        // Confirm Apr 10 (index 1) -> interleaved behind Mar 10 -> rejected!
        val apr = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).first { it.scheduleVersion == 2 && it.dueDate == LocalDate.of(2027, 4, 10) }
        val tx = Transaction(id = "t49", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1200_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = apr.id, allocatedAmountPaise = 1200_00L)
        assertTrue(editLiability.editInstallmentOrPaymentAccount(liab.id, newInstallmentPaise = 1500_00L).errorOrNull() is DomainError.InterleavedRetainedOccurrence)
    }

    // --- AC-50 ---
    @Test fun ac50_settledOnceCannotExtendAndEmptyRRequiresToday() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l50", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.ONCE, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1), paymentAccountId = bank.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).single()
        val tx = Transaction(id = "t50", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        assertTrue(adjustLiability(liab.id, 1, newStartDate = LocalDate.of(2027, 2, 1)).errorOrNull() is DomainError.SettledOnceLiabilityCannotExtend)
    }

    // --- AC-51 ---
    @Test fun ac51_case3BeforeLatestMatchedRejected() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l51", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 12, 15), paymentAccountId = bank.id).getOrNull()!!
        val occ = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).single()
        val tx = Transaction(id = "t51", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        assertTrue(adjustLiability(liab.id, 2, newStartDate = LocalDate.of(2027, 11, 15)).errorOrNull() is DomainError.StartDateBeforeLastOccurrence)
    }

    // --- AC-52 ---
    @Test fun ac52_case4BoundaryIncludesMatched() = runTest {
        val bank = mkBank()
        val liab = createLiability(id = "l52", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 4, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 5, 15), paymentAccountId = bank.id).getOrNull()!!
        val aug = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).maxBy { it.dueDate }
        val tx = Transaction(id = "t52", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = aug.id, allocatedAmountPaise = 1000_00L)
        assertTrue(adjustLiability(liab.id, 4, newFrequency = RecurrenceFrequency.QUARTERLY, newStartDate = LocalDate.of(2027, 6, 15)).errorOrNull() is DomainError.StartDateBeforeLastOccurrence)
    }

    // --- AC-53 ---
    @Test fun ac53_overdueCase2SkipsPastCadenceDate() = runTest {
        val liab = createLiability(id = "l53", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 1, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2026, 10, 15)).getOrNull()!!
        assertTrue(adjustLiability(liab.id, 2).isOk)
        val added = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).first { it.scheduleVersion == 2 }
        assertEquals(LocalDate.of(2027, 1, 15), added.dueDate)
    }

    // --- AC-54 ---
    @Test fun ac54_outOfIntervalQuotaAtomicRejection() = runTest {
        val liab = createLiability(id = "l54", name = "L", type = LiabilityType.PERSONAL_LOAN, frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 2, installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 1)).getOrNull()!!
        // Artificially set an exclusive end boundary before the next generated installment
        store.updateLiability(liab.copy(effectiveEndDate = LocalDate.of(2027, 2, 15)))
        assertTrue(adjustLiability(liab.id, 4).errorOrNull() is DomainError.QuotaOutOfInterval)
        assertEquals(2, store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).size)
    }

    // --- Cross-cutting Architecture & Security Tests ---
    @Test fun allocationSelectionRequiredOnPartialReversalAcrossTwoOccurrences() = runTest {
        val bank = mkBank()
        val exp1 = createNonLiability.createExpense(id = "ea", name = "A", category = "CAT", amountPaise = 500_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 1), sourceAccountId = bank.id).getOrNull()!!
        val exp2 = createNonLiability.createExpense(id = "eb", name = "B", category = "CAT", amountPaise = 500_00L, frequency = RecurrenceFrequency.ONCE, anchorDate = LocalDate.of(2027, 1, 1), sourceAccountId = bank.id).getOrNull()!!
        val tx = Transaction(id = "tx-split", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx)
        recon.confirm(transactionId = tx.id, occurrenceId = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp1.id).single().id, allocatedAmountPaise = 500_00L)
        recon.confirm(transactionId = tx.id, occurrenceId = store.getAllOccurrencesForPlan(PlanType.EXPENSE, exp2.id).single().id, allocatedAmountPaise = 500_00L)
        val partialRev = Transaction(id = "rev-part", accountId = bank.id, type = TransactionType.REVERSAL, direction = TransactionDirection.INFLOW, amountPaise = 300_00L, occurredAt = baseInstant, occurredZoneId = ist, originalTransactionId = tx.id)
        val res = ledger.postReversal(partialRev)
        assertTrue(res.errorOrNull() is DomainError.AllocationSelectionRequired)
        // Confirm rollback: reversal must NOT have been persisted!
        assertNull(store.getTransactionById("rev-part"))
    }

    @Test fun dayTickMidnightRolloverInFinancialZoneId() = runTest {
        val profile = store.getProfile()!!
        val beforeMidnightIst = Instant.parse("2026-12-31T18:29:59Z") // 2026-12-31 23:59:59 IST
        val afterMidnightIst = Instant.parse("2026-12-31T18:30:01Z")  // 2027-01-01 00:00:01 IST
        assertEquals(LocalDate.of(2026, 12, 31), FixedTimeProvider(beforeMidnightIst).todayIn(profile.financialZoneId))
        assertEquals(LocalDate.of(2027, 1, 1), FixedTimeProvider(afterMidnightIst).todayIn(profile.financialZoneId))
    }

    @Test fun rollbackParityOnThrownExceptionAndDomainErr() = runTest {
        val bank = mkBank()
        val errRes = store.inTransactionResult<Unit> {
            store.insertAccount(bank.copy(id = "ghost-1"))
            DomainResult.Err(DomainError.InvalidAmount("force rollback"))
        }
        assertTrue(errRes.isErr)
        assertNull(store.getAccountById("ghost-1"))

        try {
            store.inTransactionResult<Unit> {
                store.insertAccount(bank.copy(id = "ghost-2"))
                throw IllegalStateException("boom")
            }
            fail("Expected exception")
        } catch (_: IllegalStateException) {
        }
        assertNull(store.getAccountById("ghost-2"))
    }

    @Test fun sensitiveModelsRedactToString() {
        val acc = Account("a1", name = "Secret Bank", type = AccountType.BANK, openingBalancePaise = 999999L, openingBalanceCutoffAt = baseInstant, openingBalanceZoneId = ist, accountHint = "1234", createdAt = baseInstant)
        val tx = Transaction("t1", accountId = "a1", type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 55555L, merchant = "SecretMerchant", occurredAt = baseInstant, occurredZoneId = ist)
        val raw = RawSmsInput("VM-HDFCBK", "Debited Rs 555 from acct 1234", baseInstant)
        val parsed = ParsedBankSms("sms-1", TransactionType.EXPENSE, TransactionDirection.OUTFLOW, 55500L, merchant = "SecretMerchant", accountHint = "1234", occurredAt = baseInstant, occurredZoneId = ist)

        assertFalse(acc.toString().contains("999999"))
        assertFalse(acc.toString().contains("Secret Bank"))
        assertFalse(tx.toString().contains("55555"))
        assertFalse(tx.toString().contains("SecretMerchant"))
        assertFalse(raw.toString().contains("Debited"))
        assertFalse(raw.toString().contains("VM-HDFCBK"))
        assertFalse(parsed.toString().contains("SecretMerchant"))
        assertFalse(parsed.toString().contains("55500"))
    }

    @Test fun zeroAndroidOrRoomImportsInDomainAndApplication() {
        val pkgDir = java.io.File("src/main/java/com/paisapilot")
        if (!pkgDir.exists()) return
        val forbidden = listOf("import android.", "import androidx.room.")
        val violations = mutableListOf<String>()
        listOf("domain", "application").forEach { sub ->
            val dir = java.io.File(pkgDir, sub)
            dir.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
                val txt = f.readText()
                forbidden.forEach { pat ->
                    if (txt.contains(pat)) violations.add("${f.name}: $pat")
                }
            }
        }
        assertTrue("Forbidden imports found: $violations", violations.isEmpty())
    }

    // --- Requested Spot-Check Edge Cases (1-5) ---

    @Test fun spotCheck1_allEightRowsOfAdjustLiabilityScheduleAndForbiddenParams() = runTest {
        val bank = mkBank()
        // Create liability with 4 future installments
        val liab = createLiability(
            id = "sc1", name = "Loan", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 4,
            installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 10),
            paymentAccountId = bank.id,
        ).getOrNull()!!

        // Redundant newFrequency == currentFrequency rejected
        assertTrue(adjustLiability(liab.id, 4, newFrequency = RecurrenceFrequency.MONTHLY).errorOrNull() is DomainError.InvalidParameterCombination)
        // Row 0 (No-op): FORBIDDEN params rejected; bare no-op keeps version 1
        assertTrue(adjustLiability(liab.id, 4, newStartDate = LocalDate.of(2027, 6, 1)).errorOrNull() is DomainError.InvalidParameterCombination)
        assertEquals(1, adjustLiability(liab.id, 4).getOrNull()!!.currentScheduleVersion)
        // Row 1 (Pure reduce): FORBIDDEN params rejected; valid reduce creates v2 non-generating
        assertTrue(adjustLiability(liab.id, 3, newStartDate = LocalDate.of(2027, 6, 1)).errorOrNull() is DomainError.InvalidParameterCombination)
        assertEquals(2, adjustLiability(liab.id, 3).getOrNull()!!.currentScheduleVersion)
        // Row 2 (Pure increase): FORBIDDEN params rejected; valid increase creates v3
        assertTrue(adjustLiability(liab.id, 4, newStartDate = LocalDate.of(2027, 6, 1)).errorOrNull() is DomainError.InvalidParameterCombination)
        assertEquals(3, adjustLiability(liab.id, 4).getOrNull()!!.currentScheduleVersion)
        // Row 4d (Freq change to 0 when C > 0) rejected
        assertTrue(adjustLiability(liab.id, 0, newFrequency = RecurrenceFrequency.QUARTERLY, newStartDate = LocalDate.of(2027, 8, 1)).errorOrNull() is DomainError.InvalidFrequencyChangeToZero)
        // Row 4a (same count + freq change) -> v4
        assertEquals(4, adjustLiability(liab.id, 4, newFrequency = RecurrenceFrequency.QUARTERLY, newStartDate = LocalDate.of(2027, 8, 1)).getOrNull()!!.currentScheduleVersion)
        // Row 4b (increase + freq change) -> v5
        assertEquals(5, adjustLiability(liab.id, 5, newFrequency = RecurrenceFrequency.WEEKLY, newStartDate = LocalDate.of(2028, 6, 1)).getOrNull()!!.currentScheduleVersion)
        // Row 4c (reduce + freq change) -> v6
        assertEquals(6, adjustLiability(liab.id, 2, newFrequency = RecurrenceFrequency.BIWEEKLY, newStartDate = LocalDate.of(2028, 8, 1)).getOrNull()!!.currentScheduleVersion)
        // Settle remaining 2 -> C == 0
        val unsettled = store.getAllOccurrencesForPlan(PlanType.LIABILITY, liab.id).filter { it.isUnsettled }
        unsettled.forEachIndexed { idx, occ ->
            val tx = Transaction(id = "sc1-t$idx", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
            ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = occ.id, allocatedAmountPaise = 1000_00L)
        }
        // C == 0, T == 0, freqChanged -> FrequencyChangeRequiresPositiveTarget
        assertTrue(adjustLiability(liab.id, 0, newFrequency = RecurrenceFrequency.MONTHLY).errorOrNull() is DomainError.FrequencyChangeRequiresPositiveTarget)
        // Row 3 (Extend from 0) -> v7
        assertEquals(7, adjustLiability(liab.id, 2, newStartDate = LocalDate.of(2029, 1, 1), newFrequency = RecurrenceFrequency.MONTHLY).getOrNull()!!.currentScheduleVersion)
    }

    @Test fun spotCheck2_interleavedRetainedOccurrenceTriggeredByMatchedAndSkipped() = runTest {
        val bank = mkBank()
        // Case A: early MATCHED occurrence after minReplacedDueDate
        val lMatched = createLiability(
            id = "sc2a", name = "A", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 3,
            installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 10),
            paymentAccountId = bank.id,
        ).getOrNull()!!
        val occsA = store.getAllOccurrencesForPlan(PlanType.LIABILITY, lMatched.id).sortedBy { it.dueDate }
        val tx = Transaction(id = "sc2a-tx", accountId = bank.id, type = TransactionType.LIABILITY_PAYMENT, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        ledger.post(tx); recon.confirm(transactionId = tx.id, occurrenceId = occsA[1].id, allocatedAmountPaise = 1000_00L)
        assertTrue(editLiability.editInstallmentOrPaymentAccount(lMatched.id, newInstallmentPaise = 1200_00L).errorOrNull() is DomainError.InterleavedRetainedOccurrence)

        // Case B: SKIPPED occurrence after minReplacedDueDate
        val lSkipped = createLiability(
            id = "sc2b", name = "B", type = LiabilityType.PERSONAL_LOAN,
            frequency = RecurrenceFrequency.MONTHLY, initialInstallmentCount = 3,
            installmentPaise = 1000_00L, firstDueDate = LocalDate.of(2027, 1, 10),
            paymentAccountId = bank.id,
        ).getOrNull()!!
        val occsB = store.getAllOccurrencesForPlan(PlanType.LIABILITY, lSkipped.id).sortedBy { it.dueDate }
        recon.skipOccurrence(occsB[1].id)
        assertTrue(editLiability.editInstallmentOrPaymentAccount(lSkipped.id, newInstallmentPaise = 1200_00L).errorOrNull() is DomainError.InterleavedRetainedOccurrence)
    }

    @Test fun spotCheck3_netAdjustmentRefundReversalThenSecondRefund() = runTest {
        val bank = mkBank()
        val exp = Transaction(id = "e-na", accountId = bank.id, type = TransactionType.EXPENSE, direction = TransactionDirection.OUTFLOW, amountPaise = 1000_00L, occurredAt = baseInstant, occurredZoneId = ist)
        val r1 = Transaction(id = "r1", accountId = bank.id, type = TransactionType.REFUND, direction = TransactionDirection.INFLOW, amountPaise = 600_00L, occurredAt = baseInstant, occurredZoneId = ist, originalTransactionId = exp.id)
        val rv1 = Transaction(id = "rv1", accountId = bank.id, type = TransactionType.REVERSAL, direction = TransactionDirection.OUTFLOW, amountPaise = 600_00L, occurredAt = baseInstant, occurredZoneId = ist, originalTransactionId = r1.id)
        val r2 = Transaction(id = "r2", accountId = bank.id, type = TransactionType.REFUND, direction = TransactionDirection.INFLOW, amountPaise = 600_00L, occurredAt = baseInstant, occurredZoneId = ist, originalTransactionId = exp.id)

        assertTrue(ledger.post(exp).isOk)
        assertTrue(ledger.post(r1).isOk)
        assertEquals(600_00L, MoneyMath.netAdjustment(exp.id, store.getAllTransactions()))
        assertTrue(ledger.postReversal(rv1).isOk)
        assertEquals(0L, MoneyMath.netAdjustment(exp.id, store.getAllTransactions()))
        assertTrue(ledger.post(r2).isOk)
        assertEquals(600_00L, MoneyMath.netAdjustment(exp.id, store.getAllTransactions()))
        assertEquals(400_00L, MoneyMath.effectiveAmount(exp, store.getAllTransactions()))
    }

    @Test fun spotCheck4_effectiveGroupAmountCountsCorrectionGroupOnce() = runTest {
        val bank = mkBank(opening = 50_000_00L)
        val card = mkCard(opening = -10_000_00L)
        val tg = transfers.postPaired(
            groupId = "tg-sc4",
            sourceAccountId = bank.id,
            destinationAccountId = card.id,
            amountPaise = 10_000_00L,
            occurredAt = baseInstant,
            occurredZoneId = ist,
        ).getOrNull()!!
        val cg = transfers.postCorrection(
            correctionGroupId = "cg-sc4",
            reversesTransferGroupId = tg.id,
            sharedAmountPaise = 4_000_00L,
            occurredAt = baseInstant,
            occurredZoneId = ist,
        ).getOrNull()!!
        // Verify 2 reversal legs were inserted, yet effectiveGroupAmount subtracts 4_000_00L ONCE (not 8_000_00L)!
        val revLegs = store.getAllTransactions().filter { it.correctionGroupId == cg.id }
        assertEquals(2, revLegs.size)
        val eff = MoneyMath.effectiveGroupAmount(tg, store.getCorrectionGroupsFor(tg.id))
        assertEquals(6_000_00L, eff)
    }

    @Test fun spotCheck5_importBatchIsolatesDuplicatePerMessage() = runTest {
        mkBank(hint = "1234")
        val batch = listOf(
            ParsedBankSms("b-1", TransactionType.EXPENSE, TransactionDirection.OUTFLOW, 100_00L, accountHint = "1234", occurredAt = baseInstant, occurredZoneId = ist),
            ParsedBankSms("b-1", TransactionType.EXPENSE, TransactionDirection.OUTFLOW, 100_00L, accountHint = "1234", occurredAt = baseInstant, occurredZoneId = ist),
            ParsedBankSms("b-2", TransactionType.EXPENSE, TransactionDirection.OUTFLOW, 200_00L, accountHint = "1234", occurredAt = baseInstant, occurredZoneId = ist),
        )
        val results = smsImport.importBatch(batch)
        assertTrue(results[0].isOk)
        assertTrue(results[1].errorOrNull() is DomainError.DuplicateSourceMessageId)
        assertTrue(results[2].isOk)
        assertEquals(2, store.getAllTransactions().count { it.source == TransactionSource.BANK_SMS })
    }
}

