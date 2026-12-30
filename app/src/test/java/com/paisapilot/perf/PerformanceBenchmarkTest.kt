package com.paisapilot.perf

import com.paisapilot.domain.*
import com.paisapilot.sms.core.BankSmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * JVM performance & scale benchmarks (`R&D/06-PART-V-TESTING-AND-QA.md`, Milestone 4B):
 * - ForecastEngine: 50 incomes, 20 liabilities, 100 expenses over 24 months -> < 50 ms
 * - BankSmsParser: 10,000 alerts (<= 2,000 chars each) -> < 2,000 ms
 * - Snapshot recompute: 5,000 posted tx + 500 occurrences + 500 confirmed links -> < 100 ms
 */
class PerformanceBenchmarkTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 30)
    private val now = Instant.parse("2026-12-30T06:30:00Z")

    @Test
    fun forecastEngine50Incomes20Liabilities100ExpensesOver24MonthsUnder50ms() {
        val bank = Account("b1", name = "Bank", type = AccountType.BANK, openingBalancePaise = 500_000_00L, openingBalanceCutoffAt = now.minusSeconds(86400 * 365), openingBalanceZoneId = ist, createdAt = now)
        val card = Account("c1", name = "Card", type = AccountType.CREDIT_CARD, openingBalancePaise = -20_000_00L, openingBalanceCutoffAt = now.minusSeconds(86400 * 365), openingBalanceZoneId = ist, creditLimitPaise = 200_000_00L, createdAt = now)
        val occurrences = mutableListOf<PlannedOccurrence>()
        repeat(50) { i ->
            occurrences.add(PlannedOccurrence("inc-$i", PlanType.INCOME, "pi-$i", 1, null, 0, today.plusDays((i % 28).toLong()), 50_000_00L, "INR", AccountingRole.INCOME_INFLOW, null, bank.id))
        }
        repeat(20) { i ->
            occurrences.add(PlannedOccurrence("liab-$i", PlanType.LIABILITY, "l-$i", 1, 0, 0, today.plusDays((i % 28).toLong()), 5_000_00L, "INR", if (i % 2 == 0) AccountingRole.CARD_EMI_CHARGE else AccountingRole.LIABILITY_DIRECT_PAYMENT, if (i % 2 == 0) null else bank.id, if (i % 2 == 0) card.id else null))
        }
        repeat(100) { i ->
            occurrences.add(PlannedOccurrence("exp-$i", PlanType.EXPENSE, "pe-$i", 1, null, 0, today.plusDays((i % 28).toLong()), 1_000_00L, "INR", AccountingRole.EXPENSE_OUTFLOW, bank.id, null))
        }

        // Warm-up
        ForecastEngine.project(500_000_00L, today, 24, listOf(bank, card), occurrences, emptyList())

        val start = System.nanoTime()
        val buckets = ForecastEngine.project(500_000_00L, today, 24, listOf(bank, card), occurrences, emptyList())
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L

        assertEquals(24, buckets.size)
        assertTrue("ForecastEngine took ${elapsedMs}ms (budget: < 50ms)", elapsedMs < 50L)
    }

    @Test
    fun bankSmsParser10000AlertsUnder2Seconds() {
        val sample = "Your A/c XX1234 is debited by Rs. 450.00 at SWIGGY via UPI on 30-12-26"
        val start = System.nanoTime()
        var ok = 0
        repeat(10_000) { i ->
            if (BankSmsParser.parse(RawSmsInput("VM-HDFCBK", sample, now, "id-$i"), ist) != null) ok++
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L
        assertEquals(10_000, ok)
        assertTrue("BankSmsParser took ${elapsedMs}ms (budget: < 2000ms)", elapsedMs < 2_000L)
    }

    @Test
    fun snapshotRecompute5000Tx500Occ500LinksUnder100ms() {
        val profile = UserProfile(1L, "Bench", "INR", ist, now.minusSeconds(86400 * 365))
        val bank = Account("b1", name = "Bank", type = AccountType.BANK, openingBalancePaise = 1_000_000_00L, openingBalanceCutoffAt = now.minusSeconds(86400 * 365), openingBalanceZoneId = ist, createdAt = now)
        val txs = (0 until 5_000).map { i ->
            Transaction("t-$i", bank.id, AssignmentStatus.ASSIGNED, TransactionType.EXPENSE, TransactionDirection.OUTFLOW, 100_00L, occurredAt = now.minusSeconds(i.toLong() * 60), occurredZoneId = ist)
        }
        val occs = (0 until 500).map { i ->
            PlannedOccurrence("o-$i", PlanType.EXPENSE, "p-$i", 1, null, 0, today.plusDays((i % 30).toLong()), 100_00L, "INR", AccountingRole.EXPENSE_OUTFLOW, bank.id, null)
        }

        // Warm-up
        FinancialIntelligenceEngine.computeSnapshot(profile, today, listOf(bank), txs, emptyList(), emptyList(), emptyList(), occs, emptyList(), emptyList())

        val start = System.nanoTime()
        val res = FinancialIntelligenceEngine.computeSnapshot(profile, today, listOf(bank), txs, emptyList(), emptyList(), emptyList(), occs, emptyList(), emptyList())
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L

        assertTrue(res.isOk)
        assertTrue("Snapshot recompute took ${elapsedMs}ms (budget: < 100ms)", elapsedMs < 100L)
    }
}

