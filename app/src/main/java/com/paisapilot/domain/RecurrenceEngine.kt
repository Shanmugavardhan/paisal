package com.paisapilot.domain

import java.time.LocalDate
import java.time.YearMonth

/**
 * Deterministic recurrence anchoring, snapshot role resolution, and `nextLocalIdx`
 * (`09-FINANCIAL-DOMAIN-MODEL` §5.1, §5.2, `DEF-DOM-061`, `DEF-DOM-070`, `DEF-DOM-102`,
 * `DEF-DOM-109`, `DEF-DOM-161`, `DEF-DOM-171`, `DEF-DOM-172`).
 */
object RecurrenceEngine {

    /** Authoritative `resolveAccountingRole` (`DEF-DOM-102`, `DEF-DOM-113`). */
    fun resolveAccountingRole(
        planType: PlanType,
        linkedAccountId: String?,
        liabilityType: LiabilityType?,
    ): DomainResult<AccountingRole> = when (planType) {
        PlanType.INCOME -> DomainResult.Ok(AccountingRole.INCOME_INFLOW)
        PlanType.EXPENSE -> DomainResult.Ok(AccountingRole.EXPENSE_OUTFLOW)
        PlanType.TRANSFER -> DomainResult.Ok(AccountingRole.PLANNED_TRANSFER)
        PlanType.LIABILITY -> {
            if (linkedAccountId != null) {
                if (liabilityType != LiabilityType.EMI) {
                    DomainResult.Err(
                        DomainError.InvalidEmiReference("linkedAccountId requires liability type == EMI (got $liabilityType)"),
                    )
                } else {
                    DomainResult.Ok(AccountingRole.CARD_EMI_CHARGE)
                }
            } else {
                DomainResult.Ok(AccountingRole.LIABILITY_DIRECT_PAYMENT)
            }
        }
    }

    /** Anchor consistency rules (`DEF-DOM-070`). */
    fun validateAnchor(
        frequency: RecurrenceFrequency,
        anchorDate: LocalDate,
        anchorDay: Int,
        anchorMonth: Int?,
    ): DomainResult<Unit> {
        if (anchorDay != anchorDate.dayOfMonth) {
            return DomainResult.Err(
                DomainError.InvalidAnchor("anchorDay ($anchorDay) must equal anchorDate.dayOfMonth (${anchorDate.dayOfMonth})"),
            )
        }
        if (frequency == RecurrenceFrequency.YEARLY) {
            if (anchorMonth != anchorDate.monthValue) {
                return DomainResult.Err(
                    DomainError.InvalidAnchor("YEARLY anchorMonth ($anchorMonth) must equal anchorDate.monthValue (${anchorDate.monthValue})"),
                )
            }
        } else {
            if (anchorMonth != null) {
                return DomainResult.Err(
                    DomainError.InvalidAnchor("Non-YEARLY anchorMonth must be null (got $anchorMonth)"),
                )
            }
        }
        return DomainResult.Ok(Unit)
    }

    /**
     * Always computes occurrence index [k] >= 0 from the original immutable anchor
     * (never iteratively from the previous clamped occurrence — `DEF-DOM-061`, `DEF-DOM-132`).
     */
    fun computedDueDate(
        frequency: RecurrenceFrequency,
        anchorDate: LocalDate,
        anchorDay: Int,
        anchorMonth: Int?,
        k: Int,
    ): LocalDate {
        require(k >= 0) { "Recurrence index k must be >= 0 (got $k)" }
        return when (frequency) {
            RecurrenceFrequency.ONCE -> anchorDate
            RecurrenceFrequency.WEEKLY -> anchorDate.plusDays(7L * k)
            RecurrenceFrequency.BIWEEKLY -> anchorDate.plusDays(14L * k)
            RecurrenceFrequency.MONTHLY -> {
                val ym = YearMonth.from(anchorDate).plusMonths(k.toLong())
                ym.atDay(minOf(anchorDay, ym.lengthOfMonth()))
            }
            RecurrenceFrequency.QUARTERLY -> {
                val ym = YearMonth.from(anchorDate).plusMonths(3L * k)
                ym.atDay(minOf(anchorDay, ym.lengthOfMonth()))
            }
            RecurrenceFrequency.YEARLY -> {
                val month = anchorMonth ?: anchorDate.monthValue
                val ym = YearMonth.of(anchorDate.year + k, month)
                ym.atDay(minOf(anchorDay, ym.lengthOfMonth()))
            }
        }
    }

    fun computedDueDate(snapshot: ScheduleVersionSnapshot, k: Int): LocalDate =
        computedDueDate(
            frequency = snapshot.frequency,
            anchorDate = snapshot.anchorDate,
            anchorDay = snapshot.anchorDay,
            anchorMonth = snapshot.anchorMonth,
            k = k,
        )

    /**
     * Derived exclusive effective end date (`DEF-DOM-109`):
     * `nextVersion.effectiveFromDate` if a newer version exists,
     * else parent plan `effectiveEndDate`, else `null` (unbounded).
     */
    fun derivedEndDate(
        snapshot: ScheduleVersionSnapshot,
        allSnapshotsForPlan: List<ScheduleVersionSnapshot>,
        parentEffectiveEndDate: LocalDate?,
    ): LocalDate? {
        val next = allSnapshotsForPlan
            .filter { it.scheduleVersion > snapshot.scheduleVersion }
            .minByOrNull { it.scheduleVersion }
        return next?.effectiveFromDate ?: parentEffectiveEndDate
    }

    /** `sameCadenceFamily(s)` (`DEF-DOM-171`): strictly same `anchorDate` AND same `frequency`. */
    fun sameCadenceFamily(
        target: ScheduleVersionSnapshot,
        allSnapshotsForPlan: List<ScheduleVersionSnapshot>,
    ): List<ScheduleVersionSnapshot> =
        allSnapshotsForPlan.filter {
            it.anchorDate == target.anchorDate && it.frequency == target.frequency
        }

    /**
     * Formal `nextLocalIdx` (`DEF-DOM-161`, `DEF-DOM-171`, `DEF-DOM-172`):
     * Smallest integer `k >= (max local recurrenceIndex in sameCadenceFamily incl. CANCELLED) + 1`
     * such that BOTH `computedDueDate(s, k) > lastOccDueDate` AND `computedDueDate(s, k) >= effectiveFromDate`.
     */
    fun nextLocalIdx(
        currentSnapshot: ScheduleVersionSnapshot,
        allSnapshotsForPlan: List<ScheduleVersionSnapshot>,
        allOccurrencesForPlan: List<PlannedOccurrence>,
        lastOccDueDate: LocalDate,
        effectiveFromDate: LocalDate,
    ): Int {
        val familyVersions = sameCadenceFamily(currentSnapshot, allSnapshotsForPlan)
            .map { it.scheduleVersion }
            .toSet()
        val maxExistingIdx = allOccurrencesForPlan
            .filter { it.scheduleVersion in familyVersions }
            .maxOfOrNull { it.recurrenceIndex }
        var k = if (maxExistingIdx != null) maxExistingIdx + 1 else 0
        if (currentSnapshot.frequency == RecurrenceFrequency.ONCE) return k
        while (true) {
            val d = computedDueDate(currentSnapshot, k)
            if (d.isAfter(lastOccDueDate) && !d.isBefore(effectiveFromDate)) {
                return k
            }
            k++
        }
    }

    /** Next monotonic plan-wide `contractualSequence` across ALL occurrences incl. CANCELLED (`DEF-DOM-134`). */
    fun nextContractualSequence(allOccurrencesForLiability: List<PlannedOccurrence>): Int {
        val maxSeq = allOccurrencesForLiability.mapNotNull { it.contractualSequence }.maxOrNull()
        return if (maxSeq != null) maxSeq + 1 else 0
    }

    /** Derived read-only liability summary (`DEF-DOM-060`, `DEF-DOM-077`, `DEF-DOM-078`). */
    fun deriveLiabilitySummary(
        liabilityId: String,
        occurrences: List<PlannedOccurrence>,
        currentInstallmentPaise: Long,
    ): DerivedLiabilitySummary {
        val unsettled = occurrences.filter { it.planType == PlanType.LIABILITY && it.planId == liabilityId && it.isUnsettled }
        val remaining = unsettled.size
        val nextDue = unsettled.minOfOrNull { it.dueDate }
        val scheduledTotal = Math.multiplyExact(currentInstallmentPaise, remaining.toLong())
        return DerivedLiabilitySummary(
            liabilityId = liabilityId,
            remainingInstallments = remaining,
            nextDueDate = nextDue,
            scheduledRemainingPaymentsPaise = scheduledTotal,
        )
    }

    /** Validate half-open generation interval `[effectiveFromDate, endDate)`. */
    fun isWithinInterval(dueDate: LocalDate, from: LocalDate, endExclusive: LocalDate?): Boolean =
        !dueDate.isBefore(from) && (endExclusive == null || dueDate.isBefore(endExclusive))

    /** Validate non-same-day interval `end > from` (`DEF-DOM-104`). */
    fun validateStrictInterval(from: LocalDate, end: LocalDate?): DomainResult<Unit> {
        if (end != null && !end.isAfter(from)) {
            return DomainResult.Err(DomainError.InvalidEffectiveInterval(from, end))
        }
        return DomainResult.Ok(Unit)
    }
}

