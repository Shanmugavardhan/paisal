package com.paisapilot.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paisapilot.data.v2.LiabilityDisplayMetaEntity
import com.paisapilot.data.v2.UserCategoryEntity
import com.paisapilot.domain.*
import com.paisapilot.ui.components.ScreenIntroPager
import com.paisapilot.ui.components.ScreenIntros
import com.paisapilot.ui.format.UiFormatters
import com.paisapilot.ui.theme.PaisaPilotColors
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private val MONTH_LETTERS = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")

/**
 * Calendar Section — User's Source of Truth (Q18–Q22):
 * - **Year View (Gantt timeline):** each liability is a row with a horizontal colored strip spanning Jan..Dec.
 *   - Solid = Upcoming / Pending
 *   - Faded = Paid (`MATCHED`)
 *   - Red outline = Overdue (`EXPECTED` / `PARTIAL` before `today`)
 * - **Month View (tap any month):** toggle between Day Grid (colored dots) and Summary List.
 * - **Stepped Add Liability Wizard** (calm cards, never a giant wall-of-fields form).
 */
@Composable
fun CalendarScreen(
    state: PaisaPilotUiState,
    categories: List<UserCategoryEntity>,
    liabilityMeta: Map<String, LiabilityDisplayMetaEntity>,
    showIntro: Boolean,
    onDismissIntro: () -> Unit,
    onCreateLiabilityV2: (
        name: String,
        subCategoryId: String?,
        isPrimary: Boolean,
        colorHex: Long,
        shortLabel: String,
        isInstallmentBased: Boolean,
        frequency: RecurrenceFrequency,
        count: Int,
        installmentPaise: Long,
        firstDueDate: LocalDate,
        totalLoanPaise: Long?,
        annualRateBps: Int?,
        linkedCardId: String?,
        paymentAccountId: String?,
        notes: String?,
    ) -> Unit,
) {
    val today = state.snapshot?.asOfDate ?: LocalDate.now()
    var selectedYear by remember { mutableIntStateOf(today.year) }
    var selectedMonth by remember { mutableStateOf<YearMonth?>(null) }
    var monthShowGrid by remember { mutableStateOf(true) }
    var showAddWizard by remember { mutableStateOf(false) }

    val debtSubs = remember(categories) {
        categories.filter { it.topGroup == "DEBT" && it.parentId != null }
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
            item { ScreenIntroPager(ScreenIntros.calendar, onDismiss = onDismissIntro) }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectedMonth == null) {
                    Column {
                        Text("Calendar · $selectedYear", style = MaterialTheme.typography.headlineSmall)
                        Text("Tap any month to open Day Grid & Summary", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { selectedYear-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text("‹") }
                        TextButton(onClick = { selectedYear++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("›") }
                        FilledIconButton(
                            onClick = { showAddWizard = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Add Liability")
                        }
                    }
                } else {
                    val ym = selectedMonth!!
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedMonth = null }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "Back to Year View")
                        }
                        Text(
                            "${ym.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${ym.year}",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    FilterChip(
                        selected = monthShowGrid,
                        onClick = { monthShowGrid = !monthShowGrid },
                        label = { Text(if (monthShowGrid) "Grid" else "Summary") },
                        modifier = Modifier.heightIn(min = 40.dp),
                    )
                }
            }
        }

        if (selectedMonth == null) {
            // Legend
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(PaisaPilotColors.AccentBlue, "Pending")
                    LegendDot(PaisaPilotColors.AccentBlue.copy(alpha = 0.35f), "Paid")
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .border(1.5.dp, PaisaPilotColors.AccentCoral, RoundedCornerShape(3.dp)),
                    )
                    Text("Overdue", style = MaterialTheme.typography.bodySmall)
                }
            }

            // Month headers (tappable -> opens Month View)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                    border = BorderStroke(1.dp, PaisaPilotColors.CardBorder),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Liability",
                                modifier = Modifier.width(86.dp),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            MONTH_LETTERS.forEachIndexed { idx, letter ->
                                val ym = YearMonth.of(selectedYear, idx + 1)
                                Text(
                                    text = letter,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { selectedMonth = ym }
                                        .padding(vertical = 6.dp),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (ym == YearMonth.from(today)) PaisaPilotColors.AccentMint else PaisaPilotColors.TextSecondary,
                                )
                            }
                        }

                        if (state.liabilities.isEmpty()) {
                            Text(
                                "No liabilities yet. Tap + to add your first loan, EMI, or BNPL.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            state.liabilities.forEachIndexed { idx, liab ->
                                val meta = liabilityMeta[liab.id]
                                val stripColor = Color(meta?.colorHex ?: PaisaPilotColors.LiabilityPaletteHex[idx % PaisaPilotColors.LiabilityPaletteHex.size])
                                val label = meta?.shortLabel?.ifBlank { liab.name } ?: liab.name
                                val occs = state.occurrences.filter { it.planType == PlanType.LIABILITY && it.planId == liab.id && it.status != OccurrenceStatus.CANCELLED }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.width(86.dp).padding(end = 4.dp)) {
                                        Text(
                                            label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = PaisaPilotColors.TextPrimary,
                                        )
                                        Text(
                                            if (meta?.isPrimary == true) "PRIMARY" else "SECONDARY",
                                            fontSize = 9.sp,
                                            color = if (meta?.isPrimary == true) PaisaPilotColors.AccentCoral else PaisaPilotColors.TextSecondary,
                                        )
                                    }
                                    (1..12).forEach { m ->
                                        val ym = YearMonth.of(selectedYear, m)
                                        val monthOccs = occs.filter { YearMonth.from(it.dueDate) == ym }
                                        val hasOcc = monthOccs.isNotEmpty()
                                        val isPaid = hasOcc && monthOccs.all { it.status == OccurrenceStatus.MATCHED }
                                        val isOverdue = monthOccs.any {
                                            (it.status == OccurrenceStatus.EXPECTED || it.status == OccurrenceStatus.PARTIAL) &&
                                                it.dueDate.isBefore(today)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(22.dp)
                                                .padding(horizontal = 1.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .clickable { selectedMonth = ym }
                                                .then(
                                                    if (!hasOcc) Modifier.background(PaisaPilotColors.SurfaceVariant.copy(alpha = 0.3f))
                                                    else if (isPaid) Modifier.background(stripColor.copy(alpha = 0.30f))
                                                    else Modifier.background(stripColor),
                                                )
                                                .then(
                                                    if (isOverdue) Modifier.border(1.5.dp, PaisaPilotColors.AccentCoral, RoundedCornerShape(4.dp))
                                                    else Modifier,
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val ym = selectedMonth!!
            val monthOccs = state.occurrences.filter {
                YearMonth.from(it.dueDate) == ym && it.status != OccurrenceStatus.CANCELLED
            }
            val monthTxs = state.transactions.filter {
                YearMonth.from(it.occurredAt.atZone(state.profile?.financialZoneId ?: java.time.ZoneId.of("Asia/Kolkata")).toLocalDate()) == ym
            }

            if (monthShowGrid) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                        border = BorderStroke(1.dp, PaisaPilotColors.CardBorder),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val daysInMonth = ym.lengthOfMonth()
                            val rows = (1..daysInMonth).chunked(7)
                            rows.forEach { week ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    week.forEach { day ->
                                        val d = ym.atDay(day)
                                        val dayOccs = monthOccs.filter { it.dueDate == d }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (d == today) PaisaPilotColors.AccentMint.copy(alpha = 0.18f) else PaisaPilotColors.SurfaceVariant),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("$day", style = MaterialTheme.typography.labelMedium)
                                                if (dayOccs.isNotEmpty()) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        dayOccs.take(3).forEach { occ ->
                                                            val c = liabilityMeta[occ.planId]?.colorHex?.let(::Color) ?: PaisaPilotColors.AccentCoral
                                                            Box(Modifier.size(5.dp).clip(CircleShape).background(c))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            } else {
                // Grouped Month Summary List
                item {
                    val debtDue = monthOccs.filter { it.planType == PlanType.LIABILITY }.sumOf { it.expectedAmountPaise }
                    val savingsSum = monthTxs.filter { it.category.contains("SAVING", ignoreCase = true) }.sumOf { it.amountPaise }
                    val investSum = monthTxs.filter { it.category.contains("INVEST", ignoreCase = true) }.sumOf { it.amountPaise }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                        border = BorderStroke(1.dp, PaisaPilotColors.CardBorder),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Month Summary", style = MaterialTheme.typography.titleMedium)
                            Text("Debts scheduled: ${UiFormatters.formatInr(debtDue)}", color = PaisaPilotColors.AccentCoral)
                            Text("Savings tagged: ${UiFormatters.formatInr(savingsSum)}", color = PaisaPilotColors.AccentMint)
                            Text("Investments tagged: ${UiFormatters.formatInr(investSum)}", color = PaisaPilotColors.AccentBlue)
                        }
                    }
                }
            }

            items(monthOccs, key = { it.id }) { occ ->
                val color = Color(liabilityMeta[occ.planId]?.colorHex ?: PaisaPilotColors.AccentAmber.value.toLong())
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                            Column {
                                Text("${occ.dueDate} · ${occ.status.name}", style = MaterialTheme.typography.titleSmall)
                                Text(occ.accountingRole.name, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(UiFormatters.formatInr(occ.expectedAmountPaise), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    if (showAddWizard) {
        SteppedAddLiabilityDialog(
            debtSubCategories = debtSubs,
            accounts = state.accounts.filter { it.status == EntityStatus.ACTIVE },
            onDismiss = { showAddWizard = false },
            onSave = { name, subId, isPrimary, colorHex, shortLabel, isInst, freq, count, emiPaise, firstDue, totalPaise, rateBps, cardId, payId, notes ->
                onCreateLiabilityV2(name, subId, isPrimary, colorHex, shortLabel, isInst, freq, count, emiPaise, firstDue, totalPaise, rateBps, cardId, payId, notes)
                showAddWizard = false
            },
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

/** Calm 4-step Add Liability wizard (Q22: "not like an application form"). */
@Composable
private fun SteppedAddLiabilityDialog(
    debtSubCategories: List<UserCategoryEntity>,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSave: (String, String?, Boolean, Long, String, Boolean, RecurrenceFrequency, Int, Long, LocalDate, Long?, Int?, String?, String?, String?) -> Unit,
) {
    var step by remember { mutableIntStateOf(1) }
    var name by remember { mutableStateOf("") }
    var shortLabel by remember { mutableStateOf("") }
    var subCatId by remember { mutableStateOf(debtSubCategories.firstOrNull()?.id) }
    var isPrimary by remember { mutableStateOf(true) }
    var colorHex by remember { mutableLongStateOf(PaisaPilotColors.LiabilityPaletteHex.first()) }
    var isInstallment by remember { mutableStateOf(true) }
    var countText by remember { mutableStateOf("12") }
    var emiText by remember { mutableStateOf("") }
    var firstDueText by remember { mutableStateOf(LocalDate.now().plusMonths(1).toString()) }
    var totalLoanText by remember { mutableStateOf("") }
    var rateText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaisaPilotColors.Surface,
        title = { Text("Add Liability · Step $step / 4") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (step) {
                    1 -> {
                        OutlinedTextField(name, { name = it }, label = { Text("Name (e.g., Bike Loan)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("Pick sub-category", style = MaterialTheme.typography.labelMedium)
                        debtSubCategories.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                pair.forEach { cat ->
                                    FilterChip(
                                        selected = subCatId == cat.id,
                                        onClick = { subCatId = cat.id; colorHex = cat.colorHex },
                                        label = { Text(cat.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    2 -> {
                        Text("Priority tier", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = isPrimary, onClick = { isPrimary = true }, label = { Text("Primary Debt") }, modifier = Modifier.weight(1f))
                            FilterChip(selected = !isPrimary, onClick = { isPrimary = false }, label = { Text("Secondary Debt") }, modifier = Modifier.weight(1f))
                        }
                        Text("Calendar strip color", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PaisaPilotColors.LiabilityPaletteHex.forEach { hex ->
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(hex))
                                        .then(if (colorHex == hex) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                                        .clickable { colorHex = hex },
                                )
                            }
                        }
                        OutlinedTextField(shortLabel, { shortLabel = it }, label = { Text("Short label for Year view") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    3 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = isInstallment, onClick = { isInstallment = true }, label = { Text("Fixed EMIs") }, modifier = Modifier.weight(1f))
                            FilterChip(selected = !isInstallment, onClick = { isInstallment = false }, label = { Text("Open / Borrow") }, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(countText, { countText = it }, label = { Text("Tenure (months)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(firstDueText, { firstDueText = it }, label = { Text("First due date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    4 -> {
                        OutlinedTextField(emiText, { emiText = it }, label = { Text("Monthly EMI amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(totalLoanText, { totalLoanText = it }, label = { Text("Total loan balance (₹, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(rateText, { rateText = it }, label = { Text("Interest % (info only, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                    }
                }
                error?.let { Text(it, color = PaisaPilotColors.AccentCoral, style = MaterialTheme.typography.bodySmall) }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (step == 1) onDismiss() else step-- }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (step == 1) "Cancel" else "Back")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (step < 4) {
                        if (step == 1 && name.isBlank()) { error = "Enter a name."; return@TextButton }
                        error = null
                        step++
                    } else {
                        val emiPaise = UiFormatters.parseRupeesToPaise(emiText)
                        val count = countText.toIntOrNull()?.coerceAtLeast(1)
                        val firstDue = runCatching { LocalDate.parse(firstDueText.trim()) }.getOrNull()
                        if (emiPaise == null || emiPaise <= 0L || count == null || firstDue == null) {
                            error = "Check EMI amount, tenure, and first due date."
                            return@TextButton
                        }
                        val totalPaise = if (totalLoanText.isBlank()) null else UiFormatters.parseRupeesToPaise(totalLoanText)
                        val bps = rateText.toDoubleOrNull()?.let { (it * 100).toInt() }
                        val label = shortLabel.ifBlank { name.take(10) }
                        val payAccount = accounts.firstOrNull { it.isLiquid }?.id
                        onSave(name.trim(), subCatId, isPrimary, colorHex, label, isInstallment, RecurrenceFrequency.MONTHLY, count, emiPaise, firstDue, totalPaise, bps, null, payAccount, notes.ifBlank { null })
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (step < 4) "Next" else "Save")
            }
        },
    )
}

