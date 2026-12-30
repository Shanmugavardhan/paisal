package com.paisapilot.application

import com.paisapilot.domain.*
import com.paisapilot.domain.ports.*
import java.util.UUID

/**
 * #11 LedgerMutationUseCase — Tx #9 (`09-FINANCIAL-DOMAIN-MODEL` §6.1, §6.3, §6.4, `INV-14`, `INV-15`, `INV-18`, `INV-22`, `INV-26`).
 */
class LedgerMutationUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun post(tx: Transaction): DomainResult<Transaction> = txRunner.inTransactionResult {
        DomainValidators.validateTransactionMatrix(tx).let { if (it is DomainResult.Err) return@inTransactionResult it }
        val warnings = mutableListOf<DomainWarning>()

        if (tx.sourceMessageId != null) {
            if (ledgerRepo.getBySourceMessageId(tx.source, tx.sourceMessageId) != null) {
                return@inTransactionResult DomainResult.Err(DomainError.DuplicateSourceMessageId(tx.source, tx.sourceMessageId))
            }
        }

        if (tx.type == TransactionType.REVERSAL) {
            return@inTransactionResult postReversalInternal(tx)
        }

        if (tx.accountId != null) {
            val account = accountRepo.getAccountById(tx.accountId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", tx.accountId))
            DomainValidators.validateCurrency(tx.currencyCode, account.currencyCode).let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
            if (account.status == EntityStatus.ARCHIVED) {
                return@inTransactionResult DomainResult.Err(DomainError.AccountArchived(account.id))
            }
            if (tx.type == TransactionType.LIABILITY_PAYMENT && !account.isLiquid) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidTypeDirection("LIABILITY_PAYMENT requires a liquid account"))
            }
            // Manual CASH/WALLET negative outflow rejected (`INV-23`)
            if ((account.type == AccountType.CASH || account.type == AccountType.WALLET) &&
                tx.direction == TransactionDirection.OUTFLOW &&
                tx.source == TransactionSource.MANUAL
            ) {
                val curBalRes = MoneyMath.calculatedBalance(account, ledgerRepo.getAllTransactions())
                if (curBalRes is DomainResult.Err) return@inTransactionResult curBalRes
                val projected = Math.subtractExact((curBalRes as DomainResult.Ok).value, tx.amountPaise)
                if (projected < 0L) {
                    return@inTransactionResult DomainResult.Err(DomainError.NegativeCashWalletBalance(account.id, projected))
                }
            }
        }

        // Refund linked to EXPENSE cap check (`INV-05`, `INV-18`)
        if (tx.type == TransactionType.REFUND && tx.originalTransactionId != null) {
            val orig = ledgerRepo.getTransactionById(tx.originalTransactionId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", tx.originalTransactionId))
            if (orig.status != TransactionStatus.POSTED || orig.type != TransactionType.EXPENSE) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidTypeDirection("Linked REFUND must target a POSTED EXPENSE"))
            }
            DomainValidators.validateCurrency(tx.currencyCode, orig.currencyCode).let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
            val projectedAll = ledgerRepo.getAllTransactions() + tx
            val netAdj = MoneyMath.netAdjustment(orig.id, projectedAll)
            if (netAdj < 0L || netAdj > orig.amountPaise) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.RefundReversalCapExceeded("NetAdjustment ($netAdj) exceeds expense (${orig.amountPaise})"),
                )
            }
        }

        // Card EMI charge validation (`INV-26`, `DEF-DOM-085`, `DEF-DOM-090`, `DEF-DOM-112`)
        if (tx.emiChargeLiabilityId != null) {
            if (tx.type != TransactionType.EXPENSE || tx.accountId == null) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiReference("emiChargeLiabilityId allowed only on assigned card EXPENSE"))
            }
            val liab = planRepo.getLiability(tx.emiChargeLiabilityId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Liability", tx.emiChargeLiabilityId))
            if (liab.type != LiabilityType.EMI || liab.linkedAccountId != tx.accountId) {
                return@inTransactionResult DomainResult.Err(DomainError.EmiAccountMismatch("Card EMI liability does not match transaction account"))
            }
            DomainValidators.validateCurrency(tx.currencyCode, liab.currencyCode).let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
            // Temporal authority: `tx.occurredAt` must fall inside `[createdAt, archivedAt)`
            if (tx.occurredAt.isBefore(liab.createdAt) || (liab.archivedAt != null && !tx.occurredAt.isBefore(liab.archivedAt))) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiReference("Liability ${liab.id} was not ACTIVE at occurredAt ${tx.occurredAt}"))
            }
            val snap = planRepo.getSnapshot(PlanType.LIABILITY, liab.id, liab.currentScheduleVersion)
            if (snap != null && tx.amountPaise != snap.amountPaise) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiAmountMismatch(tx.amountPaise, snap.amountPaise))
            }
        }

        // Case B duplicate offset guard
        if (tx.type == TransactionType.ADJUSTMENT && tx.conversionSourceTransactionId != null) {
            if (ledgerRepo.getConversionOffsetFor(tx.conversionSourceTransactionId) != null) {
                return@inTransactionResult DomainResult.Err(DomainError.DuplicateConversionOffset(tx.conversionSourceTransactionId))
            }
        }

        ledgerRepo.insertTransaction(tx)
        DomainResult.Ok(tx, warnings)
    }

    suspend fun postReversal(
        reversal: Transaction,
        selectedLinkIdsToReduce: Map<String, Long>? = null,
    ): DomainResult<Transaction> = txRunner.inTransactionResult {
        DomainValidators.validateTransactionMatrix(reversal).let { if (it is DomainResult.Err) return@inTransactionResult it }
        postReversalInternal(reversal, selectedLinkIdsToReduce)
    }

    private suspend fun postReversalInternal(
        reversal: Transaction,
        selectedLinkIdsToReduce: Map<String, Long>? = null,
    ): DomainResult<Transaction> {
        if (reversal.correctionGroupId != null) {
            return DomainResult.Err(
                DomainError.InvalidCorrectionGroup("Paired transfer reversals must use TransferLifecycleUseCase.postCorrection"),
            )
        }
        val origId = reversal.originalTransactionId
            ?: return DomainResult.Err(DomainError.InvalidTypeDirection("REVERSAL requires originalTransactionId"))
        val orig = ledgerRepo.getTransactionById(origId)
            ?: return DomainResult.Err(DomainError.EntityNotFound("Transaction", origId))
        if (orig.status != TransactionStatus.POSTED) {
            return DomainResult.Err(DomainError.InvalidTypeDirection("Cannot reverse non-POSTED transaction $origId"))
        }
        when (orig.type) {
            TransactionType.ADJUSTMENT -> return DomainResult.Err(DomainError.AdjustmentReversalProhibited(origId))
            TransactionType.TRANSFER -> return DomainResult.Err(
                DomainError.TransferReversalRequiresPairedCorrection(orig.transferGroupId ?: origId),
            )
            TransactionType.REVERSAL -> return DomainResult.Err(DomainError.InvalidTypeDirection("Cannot reverse a REVERSAL"))
            else -> Unit
        }
        if (reversal.accountId != orig.accountId || reversal.currencyCode != orig.currencyCode) {
            return DomainResult.Err(DomainError.InvalidTypeDirection("REVERSAL must inherit original accountId and currencyCode"))
        }
        val expectedDir = if (orig.direction == TransactionDirection.INFLOW) TransactionDirection.OUTFLOW else TransactionDirection.INFLOW
        if (reversal.direction != expectedDir) {
            return DomainResult.Err(DomainError.InvalidTypeDirection("REVERSAL direction must oppose original ($expectedDir)"))
        }

        val allTx = ledgerRepo.getAllTransactions() + reversal
        if (orig.type == TransactionType.EXPENSE) {
            val netAdj = MoneyMath.netAdjustment(orig.id, allTx)
            if (netAdj < 0L || netAdj > orig.amountPaise) {
                return DomainResult.Err(DomainError.RefundReversalCapExceeded("NetAdjustment ($netAdj) out of [0, ${orig.amountPaise}]"))
            }
        } else {
            val revSum = allTx
                .filter { it.status == TransactionStatus.POSTED && it.type == TransactionType.REVERSAL && it.originalTransactionId == orig.id }
                .fold(0L) { acc, t -> Math.addExact(acc, t.amountPaise) }
            if (revSum > orig.amountPaise) {
                return DomainResult.Err(DomainError.RefundReversalCapExceeded("Cumulative reversals ($revSum) exceed original (${orig.amountPaise})"))
            }
            if (orig.type == TransactionType.REFUND && orig.originalTransactionId != null) {
                val parentExp = ledgerRepo.getTransactionById(orig.originalTransactionId)
                if (parentExp != null) {
                    val parentNet = MoneyMath.netAdjustment(parentExp.id, allTx)
                    if (parentNet < 0L || parentNet > parentExp.amountPaise) {
                        return DomainResult.Err(DomainError.RefundReversalCapExceeded("Reversal of refund violates parent expense NetAdjustment"))
                    }
                }
            }
        }

        ledgerRepo.insertTransaction(reversal)

        // Unified Reconciliation-Impact Policy (`DEF-DOM-051`, `DEF-DOM-057`)
        val newEff = MoneyMath.effectiveAmount(orig, allTx)
        val confirmedLinks = reconRepo.getLinksForTransaction(orig.id)
            .filter { it.status == ReconciliationStatus.CONFIRMED }
        val confirmedSum = confirmedLinks.fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) }
        if (newEff == 0L) {
            val now = timeProvider.now()
            confirmedLinks.forEach { link ->
                reconRepo.updateLink(link.copy(status = ReconciliationStatus.VOIDED, voidedAt = now))
                recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
            }
        } else if (confirmedSum > newEff) {
            val excess = Math.subtractExact(confirmedSum, newEff)
            if (confirmedLinks.size == 1) {
                val link = confirmedLinks.single()
                val now = timeProvider.now()
                reconRepo.updateLink(link.copy(allocatedAmountPaise = newEff))
                recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
            } else if (selectedLinkIdsToReduce != null) {
                val now = timeProvider.now()
                var reduced = 0L
                for ((linkId, newAlloc) in selectedLinkIdsToReduce) {
                    val link = confirmedLinks.firstOrNull { it.id == linkId } ?: continue
                    val delta = Math.subtractExact(link.allocatedAmountPaise, newAlloc)
                    reduced = Math.addExact(reduced, delta)
                    if (newAlloc <= 0L) {
                        reconRepo.updateLink(link.copy(status = ReconciliationStatus.VOIDED, voidedAt = now))
                    } else {
                        reconRepo.updateLink(link.copy(allocatedAmountPaise = newAlloc))
                    }
                    recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
                }
                if (reduced < excess) {
                    return DomainResult.Err(DomainError.AllocationSelectionRequired(orig.id, excess, confirmedLinks.map { it.id }))
                }
            } else {
                return DomainResult.Err(DomainError.AllocationSelectionRequired(orig.id, excess, confirmedLinks.map { it.id }))
            }
        }

        return DomainResult.Ok(reversal)
    }

    /** Soft-delete with full Section 6.4 deletion guards (`DEF-DOM-074`, `DEF-DOM-075`, `DEF-DOM-107`, `INV-22`). */
    suspend fun softDelete(txId: String): DomainResult<Transaction> = txRunner.inTransactionResult {
        val tx = ledgerRepo.getTransactionById(txId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", txId))
        if (tx.status == TransactionStatus.DELETED_SOFT) {
            return@inTransactionResult DomainResult.Err(DomainError.DeletionBlockedByReferences(txId, "Already soft-deleted"))
        }
        // Guard 1: Referenced by posted REFUND / REVERSAL
        if (ledgerRepo.getRefundsAndReversalsFor(txId).isNotEmpty()) {
            return@inTransactionResult DomainResult.Err(
                DomainError.DeletionBlockedByReferences(txId, "Referenced by posted REFUND or REVERSAL"),
            )
        }
        // Guard 2: Case B offsetting ADJUSTMENT while parent conversion active
        if (tx.conversionSourceTransactionId != null) {
            val parent = ledgerRepo.getTransactionById(tx.conversionSourceTransactionId)
            if (parent?.emiConversionMode == EmiConversionMode.MANUAL_RECLASSIFICATION) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.DeletionBlockedByReferences(txId, "Cannot delete active Case B EMI offsetting ADJUSTMENT"),
                )
            }
        }
        // Guard 3: Case A issuer REVERSAL referenced by emiConversionReversalTransactionId
        if (ledgerRepo.getPurchasesReferencingReversal(txId).isNotEmpty()) {
            return@inTransactionResult DomainResult.Err(
                DomainError.DeletionBlockedByReferences(txId, "Cannot delete REVERSAL referenced by Case A EMI conversion"),
            )
        }
        // Guard 4: Paired transfer leg or correction group leg
        if (tx.transferStatus == TransferStatus.PAIRED || tx.correctionGroupId != null) {
            return@inTransactionResult DomainResult.Err(
                DomainError.DeletionBlockedByReferences(txId, "Cannot independently delete PAIRED transfer or correction leg"),
            )
        }
        // Guard 5: Child deletion preserves NetAdjustment(original) in [0, original.amountPaise]
        val remaining = ledgerRepo.getAllTransactions().filter { it.id != txId }
        if (tx.type == TransactionType.REFUND && tx.originalTransactionId != null) {
            val parent = ledgerRepo.getTransactionById(tx.originalTransactionId)
            if (parent != null) {
                val net = MoneyMath.netAdjustment(parent.id, remaining)
                if (net < 0L || net > parent.amountPaise) {
                    return@inTransactionResult DomainResult.Err(
                        DomainError.RefundReversalCapExceeded("Deleting refund breaks parent NetAdjustment ($net)"),
                    )
                }
            }
        }

        val now = timeProvider.now()
        ledgerRepo.softDeleteTransaction(txId)
        reconRepo.getLinksForTransaction(txId)
            .filter { it.status == ReconciliationStatus.CONFIRMED }
            .forEach { link ->
                reconRepo.updateLink(link.copy(status = ReconciliationStatus.VOIDED, voidedAt = now))
                recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
            }
        DomainResult.Ok(tx.copy(status = TransactionStatus.DELETED_SOFT))
    }

    suspend fun assignAccountToTransaction(txId: String, accountId: String): DomainResult<Transaction> =
        txRunner.inTransactionResult {
            val tx = ledgerRepo.getTransactionById(txId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", txId))
            val account = accountRepo.getAccountById(accountId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", accountId))
            if (account.status == EntityStatus.ARCHIVED) {
                return@inTransactionResult DomainResult.Err(DomainError.AccountArchived(accountId))
            }
            val updated = tx.copy(accountId = accountId, assignmentStatus = AssignmentStatus.ASSIGNED)
            ledgerRepo.updateTransaction(updated)
            DomainResult.Ok(updated)
        }

    suspend fun updateTransactionMetadata(
        txId: String,
        category: String? = null,
        merchant: String? = null,
        reviewed: Boolean? = null,
    ): DomainResult<Transaction> = txRunner.inTransactionResult {
        val tx = ledgerRepo.getTransactionById(txId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", txId))
        val updated = tx.copy(
            category = category ?: tx.category,
            merchant = merchant ?: tx.merchant,
            reviewed = reviewed ?: tx.reviewed,
        )
        ledgerRepo.updateTransaction(updated)
        DomainResult.Ok(updated)
    }
}

/**
 * #12 ImportBankSmsUseCase — Per-message transactions (`DEF-DOM-140`, `DEF-DOM-155`, `INV-15`).
 * 1 duplicate never rolls back 19 valid imports!
 */
class ImportBankSmsUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
) {
    suspend fun importBatch(messages: List<ParsedBankSms>): List<DomainResult<Transaction>> =
        messages.map { importSingle(it) }

    suspend fun importSingle(sms: ParsedBankSms): DomainResult<Transaction> = txRunner.inTransactionResult {
        val warnings = mutableListOf<DomainWarning>()
        if (sms.sourceMessageId.isBlank()) {
            return@inTransactionResult DomainResult.Err(
                DomainError.InvalidTypeDirection("BANK_SMS requires non-null sourceMessageId"),
            )
        }
        if (ledgerRepo.getBySourceMessageId(TransactionSource.BANK_SMS, sms.sourceMessageId) != null) {
            return@inTransactionResult DomainResult.Err(
                DomainError.DuplicateSourceMessageId(TransactionSource.BANK_SMS, sms.sourceMessageId),
            )
        }

        val txId = UUID.randomUUID().toString()
        var matchedAccount: Account? = null
        if (!sms.accountHint.isNullOrBlank()) {
            val candidates = accountRepo.findAccountsByHint(sms.accountHint)
            val active = candidates.firstOrNull { it.status == EntityStatus.ACTIVE }
            val archived = candidates.firstOrNull { it.status == EntityStatus.ARCHIVED }
            when {
                active != null -> matchedAccount = active
                archived != null -> {
                    // DEF-DOM-140: delayed SMS matching archived account MUST stay UNASSIGNED_ACCOUNT
                    warnings.add(DomainWarning.ArchivedAccountSmsFallbackWarning(txId, archived.id))
                }
            }
        }

        val tx = Transaction(
            id = txId,
            accountId = matchedAccount?.id,
            assignmentStatus = if (matchedAccount != null) AssignmentStatus.ASSIGNED else AssignmentStatus.UNASSIGNED_ACCOUNT,
            type = sms.type,
            direction = sms.direction,
            amountPaise = sms.amountPaise,
            currencyCode = sms.currencyCode,
            category = sms.category,
            merchant = sms.merchant,
            paymentRail = sms.paymentRail,
            accountHint = sms.accountHint,
            occurredAt = sms.occurredAt,
            occurredZoneId = sms.occurredZoneId,
            source = TransactionSource.BANK_SMS,
            sourceMessageId = sms.sourceMessageId,
            confidence = sms.confidence,
            reviewed = false,
        )
        DomainValidators.validateTransactionMatrix(tx).let { if (it is DomainResult.Err) return@inTransactionResult it }
        ledgerRepo.insertTransaction(tx)

        // Check if imported SMS pushed a CASH/WALLET negative (accepted with warning per §4.1!)
        if (matchedAccount != null &&
            (matchedAccount.type == AccountType.CASH || matchedAccount.type == AccountType.WALLET)
        ) {
            val balRes = MoneyMath.calculatedBalance(matchedAccount, ledgerRepo.getAllTransactions())
            if (balRes is DomainResult.Ok && balRes.value < 0L) {
                warnings.add(DomainWarning.NegativeCashWalletImportWarning(matchedAccount.id, tx.id, balRes.value))
            }
        }
        DomainResult.Ok(tx, warnings)
    }
}

/**
 * #8 TransferLifecycleUseCase — Tx #6 (`INV-04a`, `INV-04b`, `INV-20`, `DEF-DOM-058`, `DEF-DOM-064`).
 */
class TransferLifecycleUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun postPaired(
        groupId: String = UUID.randomUUID().toString(),
        sourceAccountId: String,
        destinationAccountId: String,
        amountPaise: Long,
        currencyCode: String = DomainValidators.CORE_V1_CURRENCY,
        occurredAt: java.time.Instant = timeProvider.now(),
        occurredZoneId: java.time.ZoneId,
    ): DomainResult<TransferGroup> = txRunner.inTransactionResult {
        DomainValidators.validatePositiveAmount(amountPaise, "Transfer.amountPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        if (sourceAccountId == destinationAccountId) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidTransferGroup("Source and destination accounts must differ"))
        }
        val src = accountRepo.getAccountById(sourceAccountId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", sourceAccountId))
        val dst = accountRepo.getAccountById(destinationAccountId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Account", destinationAccountId))
        if (src.status == EntityStatus.ARCHIVED || dst.status == EntityStatus.ARCHIVED) {
            return@inTransactionResult DomainResult.Err(DomainError.AccountArchived(if (src.status == EntityStatus.ARCHIVED) src.id else dst.id))
        }
        DomainValidators.validateCurrency(currencyCode, src.currencyCode).let { if (it is DomainResult.Err) return@inTransactionResult it }
        DomainValidators.validateCurrency(currencyCode, dst.currencyCode).let { if (it is DomainResult.Err) return@inTransactionResult it }

        val group = TransferGroup(groupId, sourceAccountId, destinationAccountId, amountPaise, currencyCode, TransferStatus.PAIRED, timeProvider.now())
        val outLeg = Transaction(
            id = UUID.randomUUID().toString(),
            accountId = sourceAccountId,
            type = TransactionType.TRANSFER,
            direction = TransactionDirection.OUTFLOW,
            amountPaise = amountPaise,
            currencyCode = currencyCode,
            occurredAt = occurredAt,
            occurredZoneId = occurredZoneId,
            transferGroupId = groupId,
            transferStatus = TransferStatus.PAIRED,
        )
        val inLeg = outLeg.copy(
            id = UUID.randomUUID().toString(),
            accountId = destinationAccountId,
            direction = TransactionDirection.INFLOW,
        )
        ledgerRepo.upsertTransferGroup(group)
        ledgerRepo.insertTransaction(outLeg)
        ledgerRepo.insertTransaction(inLeg)
        DomainResult.Ok(group)
    }

    suspend fun cancelPendingOrReviewGroup(groupId: String): DomainResult<TransferGroup> = txRunner.inTransactionResult {
        val group = ledgerRepo.getTransferGroup(groupId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("TransferGroup", groupId))
        if (group.status == TransferStatus.PAIRED || group.status == TransferStatus.CANCELLED) {
            return@inTransactionResult DomainResult.Err(
                DomainError.InvalidTransferGroup("Cannot cancel group $groupId in status ${group.status}"),
            )
        }
        val cancelled = group.copy(status = TransferStatus.CANCELLED)
        ledgerRepo.upsertTransferGroup(cancelled)
        ledgerRepo.getTransactionsInTransferGroup(groupId).forEach { leg ->
            ledgerRepo.updateTransaction(leg.copy(transferStatus = TransferStatus.CANCELLED))
        }
        DomainResult.Ok(cancelled)
    }

    /** 7-rule paired transfer correction (`INV-20`, `DEF-DOM-058`, `DEF-DOM-064`). */
    suspend fun postCorrection(
        correctionGroupId: String = UUID.randomUUID().toString(),
        reversesTransferGroupId: String,
        sharedAmountPaise: Long,
        occurredAt: java.time.Instant = timeProvider.now(),
        occurredZoneId: java.time.ZoneId,
        selectedLinkIdsToReduce: Map<String, Long>? = null,
    ): DomainResult<TransferCorrectionGroup> = txRunner.inTransactionResult {
        DomainValidators.validatePositiveAmount(sharedAmountPaise, "CorrectionGroup.sharedAmountPaise").let {
            if (it is DomainResult.Err) return@inTransactionResult it
        }
        val origGroup = ledgerRepo.getTransferGroup(reversesTransferGroupId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("TransferGroup", reversesTransferGroupId))
        if (origGroup.status != TransferStatus.PAIRED) {
            return@inTransactionResult DomainResult.Err(
                DomainError.InvalidCorrectionGroup("Can only reverse a posted PAIRED transfer (got ${origGroup.status})"),
            )
        }
        val legs = ledgerRepo.getTransactionsInTransferGroup(reversesTransferGroupId)
            .filter { it.status == TransactionStatus.POSTED }
        if (legs.size != 2) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidCorrectionGroup("PAIRED group must have exactly 2 posted legs"))
        }
        val existingCorrections = ledgerRepo.getCorrectionGroupsFor(reversesTransferGroupId)
        val curEff = MoneyMath.effectiveGroupAmount(origGroup, existingCorrections)
        if (sharedAmountPaise > curEff) {
            return@inTransactionResult DomainResult.Err(
                DomainError.RefundReversalCapExceeded("Correction ($sharedAmountPaise) exceeds effectiveGroupAmount ($curEff)"),
            )
        }

        val cg = TransferCorrectionGroup(
            id = correctionGroupId,
            reversesTransferGroupId = reversesTransferGroupId,
            sharedAmountPaise = sharedAmountPaise,
            currencyCode = origGroup.currencyCode,
            createdAt = timeProvider.now(),
        )
        ledgerRepo.insertCorrectionGroup(cg)
        legs.forEach { origLeg ->
            val revDir = if (origLeg.direction == TransactionDirection.INFLOW) TransactionDirection.OUTFLOW else TransactionDirection.INFLOW
            ledgerRepo.insertTransaction(
                Transaction(
                    id = UUID.randomUUID().toString(),
                    accountId = origLeg.accountId,
                    type = TransactionType.REVERSAL,
                    direction = revDir,
                    amountPaise = sharedAmountPaise,
                    currencyCode = origLeg.currencyCode,
                    occurredAt = occurredAt,
                    occurredZoneId = occurredZoneId,
                    originalTransactionId = origLeg.id,
                    correctionGroupId = correctionGroupId,
                    reversesTransferGroupId = reversesTransferGroupId,
                ),
            )
        }

        // Unified Reconciliation-Impact Policy on transfer group
        val newEff = Math.subtractExact(curEff, sharedAmountPaise)
        val links = reconRepo.getLinksForTransferGroup(reversesTransferGroupId)
            .filter { it.status == ReconciliationStatus.CONFIRMED }
        val confirmedSum = links.fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) }
        val now = timeProvider.now()
        if (newEff == 0L) {
            links.forEach {
                reconRepo.updateLink(it.copy(status = ReconciliationStatus.VOIDED, voidedAt = now))
                recomputeOccurrenceStatus(it.occurrenceId, planRepo, reconRepo)
            }
        } else if (confirmedSum > newEff) {
            val excess = Math.subtractExact(confirmedSum, newEff)
            if (links.size == 1) {
                val link = links.single()
                reconRepo.updateLink(link.copy(allocatedAmountPaise = newEff))
                recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
            } else if (selectedLinkIdsToReduce != null) {
                for ((linkId, newAlloc) in selectedLinkIdsToReduce) {
                    val link = links.firstOrNull { it.id == linkId } ?: continue
                    reconRepo.updateLink(
                        if (newAlloc <= 0L) link.copy(status = ReconciliationStatus.VOIDED, voidedAt = now)
                        else link.copy(allocatedAmountPaise = newAlloc),
                    )
                    recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
                }
            } else {
                return@inTransactionResult DomainResult.Err(DomainError.AllocationSelectionRequired(reversesTransferGroupId, excess, links.map { it.id }))
            }
        }
        DomainResult.Ok(cg)
    }
}

/**
 * #9 CardEmiConversionUseCase — Tx #7 (`DEF-DOM-062`, `DEF-DOM-069`, `DEF-DOM-074`, `DEF-DOM-084`, `DEF-DOM-105`, `INV-25`).
 */
class CardEmiConversionUseCase(
    private val txRunner: TransactionRunner,
    private val accountRepo: AccountRepository,
    private val ledgerRepo: LedgerRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun convertCaseA(
        purchaseId: String,
        reversalId: String,
        liabilityId: String,
        conversionAmountPaise: Long,
    ): DomainResult<Transaction> = txRunner.inTransactionResult {
        val validated = validateCommon7Points(purchaseId, liabilityId, conversionAmountPaise)
        if (validated is DomainResult.Err) return@inTransactionResult validated
        val (purchase, liab) = (validated as DomainResult.Ok).value

        val reversal = ledgerRepo.getTransactionById(reversalId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", reversalId))
        if (reversal.status != TransactionStatus.POSTED ||
            reversal.type != TransactionType.REVERSAL ||
            reversal.originalTransactionId != purchase.id ||
            reversal.amountPaise != purchase.amountPaise ||
            reversal.accountId != purchase.accountId ||
            reversal.currencyCode != purchase.currencyCode
        ) {
            return@inTransactionResult DomainResult.Err(
                DomainError.InvalidEmiReference("Case A requires exact full-amount REVERSAL of purchase $purchaseId"),
            )
        }
        val updated = purchase.copy(
            emiConversionLiabilityId = liab.id,
            emiConversionMode = EmiConversionMode.ISSUER_REVERSAL,
            emiConversionReversalTransactionId = reversal.id,
            excludedFromSpending = false,
        )
        ledgerRepo.updateTransaction(updated)
        DomainResult.Ok(updated)
    }

    suspend fun convertCaseB(
        purchaseId: String,
        liabilityId: String,
        conversionAmountPaise: Long,
    ): DomainResult<Transaction> = txRunner.inTransactionResult {
        val validated = validateCommon7Points(purchaseId, liabilityId, conversionAmountPaise)
        if (validated is DomainResult.Err) return@inTransactionResult validated
        val (purchase, liab) = (validated as DomainResult.Ok).value

        if (ledgerRepo.getConversionOffsetFor(purchase.id) != null) {
            return@inTransactionResult DomainResult.Err(DomainError.DuplicateConversionOffset(purchase.id))
        }
        val now = timeProvider.now()
        // Void any existing CONFIRMED links on purchase
        reconRepo.getLinksForTransaction(purchase.id)
            .filter { it.status == ReconciliationStatus.CONFIRMED }
            .forEach { link ->
                reconRepo.updateLink(link.copy(status = ReconciliationStatus.VOIDED, voidedAt = now))
                recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
            }
        val updated = purchase.copy(
            emiConversionLiabilityId = liab.id,
            emiConversionMode = EmiConversionMode.MANUAL_RECLASSIFICATION,
            emiConversionReversalTransactionId = null,
            excludedFromSpending = true,
        )
        ledgerRepo.updateTransaction(updated)

        val offset = Transaction(
            id = UUID.randomUUID().toString(),
            accountId = purchase.accountId,
            type = TransactionType.ADJUSTMENT,
            direction = TransactionDirection.INFLOW,
            amountPaise = purchase.amountPaise,
            currencyCode = purchase.currencyCode,
            category = "EMI_CONVERSION_OFFSET",
            occurredAt = purchase.occurredAt,
            occurredZoneId = purchase.occurredZoneId,
            conversionSourceTransactionId = purchase.id,
        )
        ledgerRepo.insertTransaction(offset)
        DomainResult.Ok(updated)
    }

    /** Explicit Conversion Undo (`DEF-DOM-084`, `DEF-DOM-105`) — keeps VOIDED links terminal! */
    suspend fun undoConversion(purchaseId: String): DomainResult<Transaction> = txRunner.inTransactionResult {
        val purchase = ledgerRepo.getTransactionById(purchaseId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", purchaseId))
        val mode = purchase.emiConversionMode
            ?: return@inTransactionResult DomainResult.Err(DomainError.InvalidEmiReference("Purchase $purchaseId is not converted to EMI"))
        val warnings = mutableListOf<DomainWarning>()
        if (mode == EmiConversionMode.MANUAL_RECLASSIFICATION) {
            val offset = ledgerRepo.getConversionOffsetFor(purchase.id)
            if (offset != null) {
                ledgerRepo.softDeleteTransaction(offset.id)
            }
            val voidedCount = reconRepo.getLinksForTransaction(purchase.id)
                .count { it.status == ReconciliationStatus.VOIDED }
            if (voidedCount > 0) {
                warnings.add(DomainWarning.VoidedLinksAfterEmiUndoNotice(purchase.id, voidedCount))
            }
        }
        val restored = purchase.copy(
            emiConversionLiabilityId = null,
            emiConversionMode = null,
            emiConversionReversalTransactionId = null,
            excludedFromSpending = false,
        )
        ledgerRepo.updateTransaction(restored)
        DomainResult.Ok(restored, warnings)
    }

    private suspend fun validateCommon7Points(
        purchaseId: String,
        liabilityId: String,
        conversionAmountPaise: Long,
    ): DomainResult<Pair<Transaction, Liability>> {
        val purchase = ledgerRepo.getTransactionById(purchaseId)
            ?: return DomainResult.Err(DomainError.EntityNotFound("Transaction", purchaseId))
        if (purchase.status != TransactionStatus.POSTED || purchase.type != TransactionType.EXPENSE) {
            return DomainResult.Err(DomainError.InvalidEmiReference("EMI conversion requires a POSTED EXPENSE"))
        }
        if (purchase.emiConversionLiabilityId != null || purchase.emiConversionMode != null) {
            return DomainResult.Err(DomainError.AlreadyConvertedToEmi(purchaseId))
        }
        if (conversionAmountPaise != purchase.amountPaise) {
            return DomainResult.Err(DomainError.PartialEmiConversionNotSupported(purchase.amountPaise, conversionAmountPaise))
        }
        val cardAccount = purchase.accountId?.let { accountRepo.getAccountById(it) }
            ?: return DomainResult.Err(DomainError.EmiAccountMismatch("Purchase must belong to an active CREDIT_CARD"))
        if (cardAccount.type != AccountType.CREDIT_CARD || cardAccount.status != EntityStatus.ACTIVE) {
            return DomainResult.Err(DomainError.EmiAccountMismatch("Purchase account must be an active CREDIT_CARD"))
        }
        val liab = planRepo.getLiability(liabilityId)
            ?: return DomainResult.Err(DomainError.EntityNotFound("Liability", liabilityId))
        if (liab.linkedAccountId != purchase.accountId) {
            return DomainResult.Err(DomainError.EmiAccountMismatch("Liability linkedAccountId must equal purchase accountId"))
        }
        DomainValidators.validateCurrency(purchase.currencyCode, liab.currencyCode).let {
            if (it is DomainResult.Err) return it
        }
        return DomainResult.Ok(purchase to liab)
    }
}

