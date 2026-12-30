package com.paisapilot.application

import com.paisapilot.domain.*
import com.paisapilot.domain.ports.*
import java.util.UUID

/**
 * #10 ReconciliationUseCase — Tx #8 (`09-FINANCIAL-DOMAIN-MODEL` §5.2, §9, `DEF-DOM-050`,
 * `DEF-DOM-064`, `DEF-DOM-065`, `DEF-DOM-068`, `DEF-DOM-071`, `DEF-DOM-089`, `DEF-DOM-099`, `DEF-DOM-154`).
 */
class ReconciliationUseCase(
    private val txRunner: TransactionRunner,
    private val ledgerRepo: LedgerRepository,
    private val planRepo: PlanRepository,
    private val reconRepo: ReconciliationRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun suggest(
        id: String = UUID.randomUUID().toString(),
        transactionId: String? = null,
        transferGroupId: String? = null,
        occurrenceId: String,
        allocatedAmountPaise: Long,
        notes: String? = null,
    ): DomainResult<ReconciliationLink> = txRunner.inTransactionResult {
        val occ = planRepo.getOccurrenceById(occurrenceId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("PlannedOccurrence", occurrenceId))
        val link = ReconciliationLink(
            id = id,
            transactionId = transactionId,
            transferGroupId = transferGroupId,
            occurrenceId = occurrenceId,
            allocatedAmountPaise = allocatedAmountPaise,
            currencyCode = occ.currencyCode,
            matchType = MatchType.AUTO_SUGGESTED,
            status = ReconciliationStatus.PENDING_CONFIRMATION,
            confirmedAt = null,
            notes = notes,
        )
        DomainValidators.validateReconciliationLinkShape(link).let { if (it is DomainResult.Err) return@inTransactionResult it }
        reconRepo.insertLink(link)
        DomainResult.Ok(link)
    }

    suspend fun confirm(
        id: String = UUID.randomUUID().toString(),
        transactionId: String? = null,
        transferGroupId: String? = null,
        occurrenceId: String,
        allocatedAmountPaise: Long,
        matchType: MatchType = MatchType.MANUAL_CONFIRMED,
        notes: String? = null,
    ): DomainResult<ReconciliationLink> = txRunner.inTransactionResult {
        val occ = planRepo.getOccurrenceById(occurrenceId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("PlannedOccurrence", occurrenceId))
        if (occ.status == OccurrenceStatus.SKIPPED || occ.status == OccurrenceStatus.CANCELLED) {
            return@inTransactionResult DomainResult.Err(
                DomainError.OccurrenceNotReconcilable("Occurrence $occurrenceId is ${occ.status} and cannot receive CONFIRMED links"),
            )
        }
        val now = timeProvider.now()
        val link = ReconciliationLink(
            id = id,
            transactionId = transactionId,
            transferGroupId = transferGroupId,
            occurrenceId = occurrenceId,
            allocatedAmountPaise = allocatedAmountPaise,
            currencyCode = occ.currencyCode,
            matchType = matchType,
            status = ReconciliationStatus.CONFIRMED,
            confirmedAt = now,
            notes = notes,
        )
        DomainValidators.validateReconciliationLinkShape(link).let { if (it is DomainResult.Err) return@inTransactionResult it }

        // Compatibility & source-cap checks
        val allTx = ledgerRepo.getAllTransactions()
        if (transactionId != null) {
            val tx = ledgerRepo.getTransactionById(transactionId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("Transaction", transactionId))
            if (tx.status != TransactionStatus.POSTED) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidReconciliationSource("Transaction $transactionId is not POSTED"))
            }
            DomainValidators.validateCurrency(tx.currencyCode, occ.currencyCode).let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
            validateTxOccurrenceCompatibility(tx, occ).let { if (it is DomainResult.Err) return@inTransactionResult it }

            val eff = MoneyMath.effectiveAmount(tx, allTx)
            val alreadyAlloc = reconRepo.getLinksForTransaction(transactionId)
                .filter { it.status == ReconciliationStatus.CONFIRMED && it.id != id }
                .fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) }
            if (Math.addExact(alreadyAlloc, allocatedAmountPaise) > eff) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.AllocationCapExceeded("Transaction $transactionId allocation exceeds effectiveAmount ($eff)"),
                )
            }
        } else if (transferGroupId != null) {
            val group = ledgerRepo.getTransferGroup(transferGroupId)
                ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("TransferGroup", transferGroupId))
            if (group.status != TransferStatus.PAIRED) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.InvalidReconciliationSource("TransferGroup $transferGroupId must be PAIRED (got ${group.status})"),
                )
            }
            DomainValidators.validateCurrency(group.currencyCode, occ.currencyCode).let {
                if (it is DomainResult.Err) return@inTransactionResult it
            }
            if (occ.planType != PlanType.TRANSFER || occ.accountingRole != AccountingRole.PLANNED_TRANSFER) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.IncompatibleReconciliationMatch("PAIRED transfer can only reconcile PLANNED_TRANSFER"),
                )
            }
            if (group.sourceAccountId != occ.sourceAccountId || group.destinationAccountId != occ.destinationAccountId) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.IncompatibleReconciliationMatch("Transfer group accounts do not match occurrence snapshot"),
                )
            }
            val corrections = ledgerRepo.getCorrectionGroupsFor(transferGroupId)
            val effGroup = MoneyMath.effectiveGroupAmount(group, corrections)
            val alreadyAlloc = reconRepo.getLinksForTransferGroup(transferGroupId)
                .filter { it.status == ReconciliationStatus.CONFIRMED && it.id != id }
                .fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) }
            if (Math.addExact(alreadyAlloc, allocatedAmountPaise) > effGroup) {
                return@inTransactionResult DomainResult.Err(
                    DomainError.AllocationCapExceeded("TransferGroup $transferGroupId allocation exceeds effectiveGroupAmount ($effGroup)"),
                )
            }
        }

        // Occurrence cap
        val occAlready = reconRepo.getLinksForOccurrence(occurrenceId)
            .filter { it.status == ReconciliationStatus.CONFIRMED && it.id != id }
            .fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) }
        val occTotal = Math.addExact(occAlready, allocatedAmountPaise)
        if (occTotal > occ.expectedAmountPaise) {
            return@inTransactionResult DomainResult.Err(
                DomainError.AllocationCapExceeded("Occurrence $occurrenceId allocation ($occTotal) exceeds expected (${occ.expectedAmountPaise})"),
            )
        }

        val existing = reconRepo.getLinkById(id)
        if (existing != null) {
            if (existing.status == ReconciliationStatus.VOIDED) {
                return@inTransactionResult DomainResult.Err(DomainError.InvalidLinkStateTransition("VOIDED link is terminal"))
            }
            reconRepo.updateLink(link.copy(matchType = existing.matchType))
        } else {
            reconRepo.insertLink(link)
        }

        val newStatus = DomainValidators.deriveOccurrenceStatus(occ.status, occTotal, occ.expectedAmountPaise)
        planRepo.updateOccurrenceStatus(occurrenceId, newStatus)
        DomainResult.Ok(link)
    }

    suspend fun voidLink(linkId: String): DomainResult<ReconciliationLink> = txRunner.inTransactionResult {
        val link = reconRepo.getLinkById(linkId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("ReconciliationLink", linkId))
        if (link.status == ReconciliationStatus.VOIDED) {
            return@inTransactionResult DomainResult.Err(DomainError.InvalidLinkStateTransition("Link $linkId is already VOIDED"))
        }
        val voided = link.copy(status = ReconciliationStatus.VOIDED, voidedAt = timeProvider.now())
        reconRepo.updateLink(voided)
        recomputeOccurrenceStatus(link.occurrenceId, planRepo, reconRepo)
        DomainResult.Ok(voided)
    }

    /** Universal `EXPECTED -> SKIPPED` rule (`DEF-DOM-154`): voids pending links; rejects confirmed links. */
    suspend fun skipOccurrence(occurrenceId: String): DomainResult<PlannedOccurrence> = txRunner.inTransactionResult {
        val occ = planRepo.getOccurrenceById(occurrenceId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("PlannedOccurrence", occurrenceId))
        if (occ.status != OccurrenceStatus.EXPECTED) {
            return@inTransactionResult DomainResult.Err(
                DomainError.OccurrenceNotReconcilable("Only EXPECTED occurrence can be skipped (got ${occ.status})"),
            )
        }
        val links = reconRepo.getLinksForOccurrence(occurrenceId)
        if (links.any { it.status == ReconciliationStatus.CONFIRMED }) {
            return@inTransactionResult DomainResult.Err(
                DomainError.OccurrenceNotReconcilable("Cannot skip occurrence with CONFIRMED reconciliation links"),
            )
        }
        val now = timeProvider.now()
        links.filter { it.status == ReconciliationStatus.PENDING_CONFIRMATION }.forEach {
            reconRepo.updateLink(it.copy(status = ReconciliationStatus.VOIDED, confirmedAt = null, voidedAt = now))
        }
        planRepo.updateOccurrenceStatus(occurrenceId, OccurrenceStatus.SKIPPED)
        DomainResult.Ok(occ.copy(status = OccurrenceStatus.SKIPPED))
    }

    suspend fun reopenSkippedOccurrence(occurrenceId: String): DomainResult<PlannedOccurrence> = txRunner.inTransactionResult {
        val occ = planRepo.getOccurrenceById(occurrenceId)
            ?: return@inTransactionResult DomainResult.Err(DomainError.EntityNotFound("PlannedOccurrence", occurrenceId))
        if (occ.status != OccurrenceStatus.SKIPPED) {
            return@inTransactionResult DomainResult.Err(
                DomainError.OccurrenceNotReconcilable("Only SKIPPED occurrence can be reopened (got ${occ.status})"),
            )
        }
        planRepo.updateOccurrenceStatus(occurrenceId, OccurrenceStatus.EXPECTED)
        DomainResult.Ok(occ.copy(status = OccurrenceStatus.EXPECTED))
    }

    private fun validateTxOccurrenceCompatibility(tx: Transaction, occ: PlannedOccurrence): DomainResult<Unit> {
        return when (tx.type) {
            TransactionType.INCOME -> {
                if (occ.planType != PlanType.INCOME || occ.accountingRole != AccountingRole.INCOME_INFLOW) {
                    DomainResult.Err(DomainError.IncompatibleReconciliationMatch("INCOME tx can only match INCOME_INFLOW"))
                } else if (occ.destinationAccountId != null && tx.accountId != occ.destinationAccountId) {
                    DomainResult.Err(DomainError.IncompatibleReconciliationMatch("Account mismatch on INCOME occurrence"))
                } else DomainResult.Ok(Unit)
            }
            TransactionType.EXPENSE -> {
                if (tx.emiChargeLiabilityId != null) {
                    if (occ.planType != PlanType.LIABILITY || occ.accountingRole != AccountingRole.CARD_EMI_CHARGE) {
                        DomainResult.Err(DomainError.IncompatibleReconciliationMatch("Card EMI charge EXPENSE can only match CARD_EMI_CHARGE"))
                    } else if (tx.emiChargeLiabilityId != occ.planId || tx.accountId != occ.destinationAccountId) {
                        DomainResult.Err(DomainError.IncompatibleReconciliationMatch("Card EMI charge identity mismatch"))
                    } else if (tx.amountPaise != occ.expectedAmountPaise) {
                        DomainResult.Err(DomainError.InvalidEmiAmountMismatch(tx.amountPaise, occ.expectedAmountPaise))
                    } else DomainResult.Ok(Unit)
                } else {
                    if (occ.planType != PlanType.EXPENSE || occ.accountingRole != AccountingRole.EXPENSE_OUTFLOW) {
                        DomainResult.Err(DomainError.IncompatibleReconciliationMatch("Ordinary EXPENSE can only match EXPENSE_OUTFLOW"))
                    } else if (occ.sourceAccountId != null && tx.accountId != occ.sourceAccountId) {
                        DomainResult.Err(DomainError.IncompatibleReconciliationMatch("Account mismatch on EXPENSE occurrence"))
                    } else DomainResult.Ok(Unit)
                }
            }
            TransactionType.LIABILITY_PAYMENT -> {
                if (occ.planType != PlanType.LIABILITY || occ.accountingRole != AccountingRole.LIABILITY_DIRECT_PAYMENT) {
                    DomainResult.Err(DomainError.IncompatibleReconciliationMatch("LIABILITY_PAYMENT can only match LIABILITY_DIRECT_PAYMENT"))
                } else if (occ.sourceAccountId != null && tx.accountId != occ.sourceAccountId) {
                    DomainResult.Err(DomainError.IncompatibleReconciliationMatch("Account mismatch on LIABILITY_PAYMENT occurrence"))
                } else DomainResult.Ok(Unit)
            }
            else -> DomainResult.Err(DomainError.IncompatibleReconciliationMatch("${tx.type} cannot be reconciled"))
        }
    }
}

internal suspend fun recomputeOccurrenceStatus(
    occurrenceId: String,
    planRepo: PlanRepository,
    reconRepo: ReconciliationRepository,
) {
    val occ = planRepo.getOccurrenceById(occurrenceId) ?: return
    val confirmedSum = reconRepo.getLinksForOccurrence(occurrenceId)
        .filter { it.status == ReconciliationStatus.CONFIRMED }
        .fold(0L) { acc, l -> Math.addExact(acc, l.allocatedAmountPaise) }
    val next = DomainValidators.deriveOccurrenceStatus(occ.status, confirmedSum, occ.expectedAmountPaise)
    if (next != occ.status) {
        planRepo.updateOccurrenceStatus(occurrenceId, next)
    }
}

