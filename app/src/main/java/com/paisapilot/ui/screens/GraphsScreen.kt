package com.paisapilot.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.paisapilot.domain.*
import com.paisapilot.ui.components.ScreenIntroPager
import com.paisapilot.ui.components.ScreenIntros
import com.paisapilot.ui.format.UiFormatters
import com.paisapilot.ui.theme.PaisaPilotColors
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Graphs Section (Q23 A, B, E + Q3B What-If calculator kept):
 * - **Debt Payoff Timeline** (remaining scheduled debt dropping month-by-month)
 * - **Monthly Cash Allocation** bar chart (Debts vs. Savings vs. Investments vs. Expenses)
 * - **Savings + Investments Growth Curve**
 * - **What-If One-Time Cost Calculator**
 */
@Composable
fun GraphsScreen(
    state: PaisaPilotUiState,
    showIntro: Boolean,
    onDismissIntro: () -> Unit,
) {
    val today = state.snapshot?.asOfDate ?: LocalDate.now()
    val zone = state.profile?.financialZoneId ?: ZoneId.of("Asia/Kolkata")
    var whatIfText by remember { mutableStateOf("") }
    val whatIfPaise = UiFormatters.parseRupeesToPaise(whatIfText) ?: 0L

    // 1. Debt payoff timeline across next 12 months
    val debtSeries = remember(state.occurrences, today) {
        val futureLiabOccs = state.occurrences.filter {
            it.planType == PlanType.LIABILITY && it.isUnsettled
        }
        var remaining = futureLiabOccs.sumOf { it.expectedAmountPaise }
        (0 until 12).map { i ->
            val ym = YearMonth.from(today).plusMonths(i.toLong())
            val monthDue = futureLiabOccs.filter { YearMonth.from(it.dueDate) == ym }.sumOf { it.expectedAmountPaise }
            remaining = (remaining - monthDue).coerceAtLeast(0L)
            remaining
        }
    }

    // 2. Current-month cash allocation bars (Debts, Savings, Investments, Expenses)
    val monthTxs = remember(state.transactions, today) {
        val curYm = YearMonth.from(today)
        state.transactions.filter {
            it.direction == TransactionDirection.OUTFLOW &&
                YearMonth.from(it.occurredAt.atZone(zone).toLocalDate()) == curYm
        }
    }
    val debtOut = monthTxs.filter { it.type == TransactionType.LIABILITY_PAYMENT || it.category.contains("DEBT", true) }.sumOf { it.amountPaise }
    val savingsOut = monthTxs.filter { it.category.contains("SAVING", true) }.sumOf { it.amountPaise }
    val investOut = monthTxs.filter { it.category.contains("INVEST", true) }.sumOf { it.amountPaise }
    val expenseOut = monthTxs.filter {
        it.type == TransactionType.EXPENSE && !it.category.contains("SAVING", true) && !it.category.contains("INVEST", true)
    }.sumOf { it.amountPaise }

    // 3. Savings + Investments cumulative growth curve (last 6 months)
    val growthSeries = remember(state.transactions, today) {
        var cum = 0L
        (5 downTo 0).map { ago ->
            val ym = YearMonth.from(today).minusMonths(ago.toLong())
            val added = state.transactions.filter {
                YearMonth.from(it.occurredAt.atZone(zone).toLocalDate()) == ym &&
                    (it.category.contains("SAVING", true) || it.category.contains("INVEST", true))
            }.sumOf { it.amountPaise }
            cum += added
            cum
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(PaisaPilotColors.Background)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showIntro) {
            item { ScreenIntroPager(ScreenIntros.graphs, onDismiss = onDismissIntro) }
        }
        item {
            Text("Graphs & Trends", style = MaterialTheme.typography.headlineSmall)
            Text("Make calm decisions from your debt, savings, and investment curves.", style = MaterialTheme.typography.bodySmall)
        }

        // Chart A: Debt Payoff Timeline
        item {
            ChartCard("Debt Payoff Timeline (12 mo)", "Projected remaining scheduled debt") {
                LineChartCanvas(values = debtSeries, strokeColor = PaisaPilotColors.AccentCoral)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Now: ${UiFormatters.formatInr(debtSeries.firstOrNull() ?: 0L)}  →  12m: ${UiFormatters.formatInr(debtSeries.lastOrNull() ?: 0L)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Chart B: Monthly Cash Allocation
        item {
            ChartCard("Monthly Cash Allocation", "Debts · Savings · Investments · Expenses") {
                val bars = listOf(
                    Triple("Debts", debtOut, PaisaPilotColors.AccentCoral),
                    Triple("Savings", savingsOut, PaisaPilotColors.AccentMint),
                    Triple("Invest", investOut, PaisaPilotColors.AccentBlue),
                    Triple("Expense", expenseOut, PaisaPilotColors.AccentAmber),
                )
                BarChartCanvas(bars)
                Spacer(Modifier.height(6.dp))
                bars.forEach { (label, amount, _) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, style = MaterialTheme.typography.bodySmall)
                        Text(UiFormatters.formatInr(amount), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Chart E: Savings + Investments Growth Curve
        item {
            ChartCard("Savings + Investments Growth (6 mo)", "Cumulative tagged inflows") {
                LineChartCanvas(values = growthSeries, strokeColor = PaisaPilotColors.AccentMint)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Total tagged: ${UiFormatters.formatInr(growthSeries.lastOrNull() ?: 0L)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // What-If Calculator (kept per Q3B)
        item {
            val baseLiquid = state.snapshot?.totalLiquidCashPaise ?: 0L
            ChartCard("What-If Calculator", "Test a one-time expense impact on Balance Savings") {
                OutlinedTextField(
                    value = whatIfText,
                    onValueChange = { whatIfText = it },
                    label = { Text("One-time cost (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Projected Balance Savings: ${UiFormatters.formatInr(baseLiquid - whatIfPaise)}",
                    color = if (baseLiquid - whatIfPaise >= 0L) PaisaPilotColors.AccentMint else PaisaPilotColors.AccentCoral,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

@Composable
private fun ChartCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
        border = BorderStroke(1.dp, PaisaPilotColors.CardBorder),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun LineChartCanvas(values: List<Long>, strokeColor: Color) {
    val maxVal = (values.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
    Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
        if (values.isEmpty()) return@Canvas
        val stepX = if (values.size <= 1) 0f else size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - ((v.toFloat() / maxVal) * (size.height - 16f)) - 8f
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = strokeColor, style = Stroke(width = 5f))
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - ((v.toFloat() / maxVal) * (size.height - 16f)) - 8f
            drawCircle(color = strokeColor, radius = 5f, center = Offset(x, y))
        }
    }
}

@Composable
private fun BarChartCanvas(bars: List<Triple<String, Long, Color>>) {
    val maxVal = (bars.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L).toFloat()
    Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
        val barWidth = size.width / (bars.size * 2f)
        bars.forEachIndexed { idx, (_, value, color) ->
            val barH = ((value.toFloat() / maxVal) * (size.height - 12f)).coerceAtLeast(4f)
            val left = idx * (barWidth * 2f) + (barWidth / 2f)
            drawRoundRect(
                color = color,
                topLeft = Offset(left, size.height - barH),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(12f, 12f),
            )
        }
    }
}

