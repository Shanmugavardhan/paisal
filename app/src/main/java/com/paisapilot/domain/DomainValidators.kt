package com.paisapilot.domain

/**
 * Pure domain invariant validators (`09-FINANCIAL-DOMAIN-MODEL` §2.1, §3, §6.1, §8, §9).
 */
object DomainValidators {
    const val CORE_V1_CURRENCY = "INR"

    fun validateCurrency(currencyCode: String, expected: String = CORE_V1_CURRENCY): DomainResult<Unit> {
        if (currencyCode != expected) {
            return DomainResult.Err(DomainError.CurrencyMismatch(expected, currencyCode))
        }
        return DomainResult.Ok(Unit)
    }

    fun validatePositiveAmount(amountPaise: Long, fieldName: String): DomainResult<Unit> {
        if (amountPaise <= 0L) {
            return DomainResult.Err(DomainError.InvalidAmount("$fieldName must be > 0 (got $amountPaise)"))
        }
        return DomainResult.Ok(Unit)
    }

    fun validateNonNegativeAmount(amountPaise: Long, fieldName: String): DomainResult<Unit> {
        if (amountPaise < 0L) {
            return DomainResult.Err(DomainError.InvalidAmount("$fieldName must be >= 0 (got $amountPaise)"))
        }
        return DomainResult.Ok(Unit)
    }

    /**
     * Validates `Transaction` against Section 6.1 matrix, bidirectional assignment,
     * `sourceMessageId` contract (`INV-15`), and bidirectional EMI refs (`INV-25`, `INV-26`).
     */
    fun validateTransactionMatrix(tx: Transaction): DomainResult<Unit> {
        validatePositiveAmount(tx.amountPaise, "Transaction.amountPaise").let {
            if (it is DomainResult.Err) return it
        }
        validateCurrency(tx.currencyCode).let {
            if (it is DomainResult.Err) return it
        }

        // Bidirectional account assignment
        val assignedExpected = tx.accountId != null
        if (assignedExpected && tx.assignmentStatus != AssignmentStatus.ASSIGNED) {
            return DomainResult.Err(DomainError.InvalidTypeDirection("Non-null accountId requires ASSIGNED status"))
        }
        if (!assignedExpected && tx.assignmentStatus != AssignmentStatus.UNASSIGNED_ACCOUNT) {
            return DomainResult.Err(DomainError.InvalidTypeDirection("Null accountId requires UNASSIGNED_ACCOUNT status"))
        }

        // sourceMessageId contract (`INV-15`)
        if (tx.source == TransactionSource.BANK_SMS && tx.sourceMessageId.isNullOrBlank()) {
            return DomainResult.Err(
                DomainError.InvalidTypeDirection("BANK_SMS transaction requires non-null sourceMessageId"),
            )
        }

        // Mutually exclusive EMI references (`INV-26`)
        if (tx.emiConversionLiabilityId != null && tx.emiChargeLiabilityId != null) {
            return DomainResult.Err(
                DomainError.InvalidEmiReference("Transaction cannot have both emiConversionLiabilityId and emiChargeLiabilityId"),
            )
        }

        // Bidirectional EMI conversion rules (`INV-25`)
        if ((tx.emiConversionLiabilityId != null) != (tx.emiConversionMode != null)) {
            return DomainResult.Err(
                DomainError.InvalidEmiReference("emiConversionLiabilityId and emiConversionMode must both be set or both null"),
            )
        }
        if (tx.emiConversionMode == EmiConversionMode.ISSUER_REVERSAL && tx.emiConversionReversalTransactionId == null) {
            return DomainResult.Err(
                DomainError.InvalidEmiReference("ISSUER_REVERSAL requires emiConversionReversalTransactionId"),
            )
        }
        if (tx.emiConversionMode != EmiConversionMode.ISSUER_REVERSAL && tx.emiConversionReversalTransactionId != null) {
            return DomainResult.Err(
                DomainError.InvalidEmiReference("emiConversionReversalTransactionId allowed only for ISSUER_REVERSAL"),
            )
        }
        if (tx.excludedFromSpending != (tx.emiConversionMode == EmiConversionMode.MANUAL_RECLASSIFICATION)) {
            return DomainResult.Err(
                DomainError.InvalidEmiReference("excludedFromSpending must be true iff emiConversionMode == MANUAL_RECLASSIFICATION"),
            )
        }

        // Type x Direction & link matrix
        return when (tx.type) {
            TransactionType.INCOME -> {
                if (tx.direction != TransactionDirection.INFLOW) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("INCOME must be INFLOW"))
                } else if (tx.originalTransactionId != null || tx.transferGroupId != null || tx.correctionGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("INCOME cannot carry original/transfer/correction links"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
            TransactionType.EXPENSE -> {
                if (tx.direction != TransactionDirection.OUTFLOW) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("EXPENSE must be OUTFLOW"))
                } else if (tx.originalTransactionId != null || tx.transferGroupId != null || tx.correctionGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("EXPENSE cannot carry original/transfer/correction links"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
            TransactionType.LIABILITY_PAYMENT -> {
                if (tx.direction != TransactionDirection.OUTFLOW) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("LIABILITY_PAYMENT must be OUTFLOW"))
                } else if (tx.accountId == null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("LIABILITY_PAYMENT requires an assigned liquid accountId"))
                } else if (tx.originalTransactionId != null || tx.transferGroupId != null || tx.correctionGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("LIABILITY_PAYMENT cannot carry original/transfer/correction links"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
            TransactionType.TRANSFER -> {
                if (tx.transferGroupId == null || tx.transferStatus == null) {
                    DomainResult.Err(DomainError.InvalidTransferGroup("TRANSFER requires both transferGroupId and transferStatus"))
                } else if (tx.transferStatus == TransferStatus.PAIRED && tx.accountId == null) {
                    DomainResult.Err(DomainError.InvalidTransferGroup("PAIRED TRANSFER requires assigned accountId"))
                } else if (tx.originalTransactionId != null || tx.correctionGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTransferGroup("TRANSFER cannot carry originalTransactionId or correctionGroupId"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
            TransactionType.REFUND -> {
                if (tx.direction != TransactionDirection.INFLOW) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("REFUND must be INFLOW"))
                } else if (tx.transferGroupId != null || tx.correctionGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("REFUND cannot carry transfer/correction links"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
            TransactionType.REVERSAL -> {
                if (tx.originalTransactionId == null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("REVERSAL requires originalTransactionId"))
                } else if (tx.transferGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("REVERSAL cannot have transferGroupId"))
                } else if ((tx.correctionGroupId != null) != (tx.reversesTransferGroupId != null)) {
                    DomainResult.Err(DomainError.InvalidCorrectionGroup("correctionGroupId and reversesTransferGroupId must both be set or both null"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
            TransactionType.ADJUSTMENT -> {
                if (tx.accountId == null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("ADJUSTMENT requires an assigned accountId"))
                } else if (tx.originalTransactionId != null || tx.transferGroupId != null || tx.correctionGroupId != null) {
                    DomainResult.Err(DomainError.InvalidTypeDirection("ADJUSTMENT cannot carry original/transfer/correction links"))
                } else {
                    DomainResult.Ok(Unit)
                }
            }
        }
    }

    /** Strict `matchType × status × confirmedAt` table (`DEF-DOM-099`, `INV-19`). */
    fun validateReconciliationLinkShape(link: ReconciliationLink): DomainResult<Unit> {
        validatePositiveAmount(link.allocatedAmountPaise, "ReconciliationLink.allocatedAmountPaise").let {
            if (it is DomainResult.Err) return it
        }
        validateCurrency(link.currencyCode).let {
            if (it is DomainResult.Err) return it
        }
        // Strict XOR
        val hasTx = link.transactionId != null
        val hasGroup = link.transferGroupId != null
        if (hasTx == hasGroup) {
            return DomainResult.Err(
                DomainError.InvalidReconciliationSource("ReconciliationLink requires strict XOR: transactionId ⊕ transferGroupId"),
            )
        }
        // Terminal timestamp sanity
        if (link.status == ReconciliationStatus.CONFIRMED && link.voidedAt != null) {
            return DomainResult.Err(
                DomainError.InvalidLinkStateTransition("CONFIRMED link cannot have voidedAt set"),
            )
        }
        return when (link.matchType to link.status) {
            MatchType.AUTO_SUGGESTED to ReconciliationStatus.PENDING_CONFIRMATION -> {
                if (link.confirmedAt != null) {
                    DomainResult.Err(DomainError.InvalidLinkStateTransition("AUTO_SUGGESTED PENDING_CONFIRMATION must have confirmedAt = null"))
                } else DomainResult.Ok(Unit)
            }
            MatchType.AUTO_SUGGESTED to ReconciliationStatus.CONFIRMED -> {
                if (link.confirmedAt == null) {
                    DomainResult.Err(DomainError.InvalidLinkStateTransition("AUTO_SUGGESTED CONFIRMED requires confirmedAt"))
                } else DomainResult.Ok(Unit)
            }
            MatchType.AUTO_SUGGESTED to ReconciliationStatus.VOIDED -> DomainResult.Ok(Unit)
            MatchType.MANUAL_CONFIRMED to ReconciliationStatus.CONFIRMED -> {
                if (link.confirmedAt == null) {
                    DomainResult.Err(DomainError.InvalidLinkStateTransition("MANUAL_CONFIRMED CONFIRMED requires confirmedAt"))
                } else DomainResult.Ok(Unit)
            }
            MatchType.MANUAL_CONFIRMED to ReconciliationStatus.VOIDED -> {
                if (link.confirmedAt == null) {
                    DomainResult.Err(DomainError.InvalidLinkStateTransition("MANUAL_CONFIRMED VOIDED must preserve confirmedAt"))
                } else DomainResult.Ok(Unit)
            }
            else -> DomainResult.Err(
                DomainError.InvalidLinkStateTransition("Invalid matchType × status combination: ${link.matchType} × ${link.status}"),
            )
        }
    }

    /** Status precedence derivation (`DEF-DOM-068`). */
    fun deriveOccurrenceStatus(
        currentStatus: OccurrenceStatus,
        confirmedAllocatedPaise: Long,
        expectedAmountPaise: Long,
    ): OccurrenceStatus {
        if (currentStatus == OccurrenceStatus.CANCELLED) return OccurrenceStatus.CANCELLED
        if (currentStatus == OccurrenceStatus.SKIPPED) return OccurrenceStatus.SKIPPED
        return when {
            confirmedAllocatedPaise <= 0L -> OccurrenceStatus.EXPECTED
            confirmedAllocatedPaise < expectedAmountPaise -> OccurrenceStatus.PARTIAL
            else -> OccurrenceStatus.MATCHED
        }
    }

    /** Global liquid account admission constraint (`DEF-DOM-063`, `INV-21`). */
    fun validateGoalAllocationAdmission(
        account: Account,
        currentActiveAllocationsOnAccountPaise: Long,
        deltaPaise: Long,
        calculatedBalancePaise: Long,
    ): DomainResult<Unit> {
        if (!account.isLiquid) {
            return DomainResult.Err(
                DomainError.AllocationExceedsBalance(account.id, deltaPaise, 0L),
            )
        }
        if (deltaPaise <= 0L) return DomainResult.Ok(Unit)
        val maxAllowed = maxOf(0L, calculatedBalancePaise)
        val projected = Math.addExact(currentActiveAllocationsOnAccountPaise, deltaPaise)
        if (projected > maxAllowed) {
            return DomainResult.Err(
                DomainError.AllocationExceedsBalance(
                    accountId = account.id,
                    requiredPaise = projected,
                    availablePaise = maxAllowed,
                ),
            )
        }
        return DomainResult.Ok(Unit)
    }
}

