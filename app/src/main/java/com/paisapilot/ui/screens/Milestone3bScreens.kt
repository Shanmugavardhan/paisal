package com.paisapilot.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.paisapilot.BuildConfig
import com.paisapilot.domain.*
import com.paisapilot.ui.format.UiFormatters
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import java.time.LocalDate
import java.time.ZoneId

enum class PlanSubTab(val label: String) {
    INCOME("Income"),
    LIABILITIES("Liabilities"),
    EXPENSES("Expenses"),
    TRANSFERS("Transfers"),
    GOALS("Goals"),
}

/** 3. Plan Screen (5 tabs + `Adjust Remaining Installment Schedule` + External attestation). */
@Composable
fun PlanScreen(
    state: PaisaPilotUiState,
    onCreateLiability: (String, LiabilityType, RecurrenceFrequency, Int, Long, LocalDate, String?, String?) -> Unit,
    onAdjustLiability: (String, Int, LocalDate?, RecurrenceFrequency?) -> Unit,
    onCreateExpense: (String, String, Long, RecurrenceFrequency, LocalDate, String?) -> Unit,
    onCreateGoal: (String, GoalType, Long) -> Unit,
) {
    var subTab by remember { mutableStateOf(PlanSubTab.LIABILITIES) }
    var adjustTargetId by remember { mutableStateOf<String?>(null) }
    var adjustCountText by remember { mutableStateOf("") }
    var adjustStartText by remember { mutableStateOf("") }
    var adjustFreq by remember { mutableStateOf<RecurrenceFrequency?>(null) }
    var showAddGoal by remember { mutableStateOf(false) }
    var goalName by remember { mutableStateOf("") }
    var goalTargetText by remember { mutableStateOf("") }
    var goalType by remember { mutableStateOf(GoalType.GENERAL) }
    var extAttested by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = subTab.ordinal) {
            PlanSubTab.entries.forEach { tab ->
                Tab(
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    text = { Text(tab.label) },
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (subTab) {
                PlanSubTab.LIABILITIES -> {
                    if (state.liabilities.isEmpty()) {
                        item { EmptyStateCard("No liabilities tracked yet.") }
                    } else {
                        items(state.liabilities, key = { it.id }) { liab ->
                            val derived = state.snapshot?.derivedLiabilities?.get(liab.id)
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${liab.name} (${liab.type.name})", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Remaining (read-only): ${derived?.remainingInstallments ?: 0} · Next due: ${derived?.nextDueDate ?: "—"}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Button(
                                        onClick = {
                                            adjustTargetId = liab.id
                                            adjustCountText = (derived?.remainingInstallments ?: 0).toString()
                                            adjustStartText = ""
                                            adjustFreq = null
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text("Adjust Remaining Installment Schedule")
                                    }
                                }
                            }
                        }
                    }
                }
                PlanSubTab.INCOME -> {
                    if (state.incomes.isEmpty()) {
                        item { EmptyStateCard("No planned income streams yet.") }
                    } else {
                        items(state.incomes, key = { it.id }) { inc ->
                            Card(Modifier.fillMaxWidth()) {
                                Text("${inc.name} (v${inc.currentScheduleVersion} · ${inc.status.name})", Modifier.padding(16.dp))
                            }
                        }
                    }
                }
                PlanSubTab.EXPENSES -> {
                    if (state.expenses.isEmpty()) {
                        item { EmptyStateCard("No planned expenses yet.") }
                    } else {
                        items(state.expenses, key = { it.id }) { exp ->
                            Card(Modifier.fillMaxWidth()) {
                                Text("${exp.name} (v${exp.currentScheduleVersion} · ${exp.status.name})", Modifier.padding(16.dp))
                            }
                        }
                    }
                }
                PlanSubTab.TRANSFERS -> {
                    if (state.transfers.isEmpty()) {
                        item { EmptyStateCard("No planned transfers yet.") }
                    } else {
                        items(state.transfers, key = { it.id }) { tr ->
                            Card(Modifier.fillMaxWidth()) {
                                Text("${tr.name} (v${tr.currentScheduleVersion} · ${tr.status.name})", Modifier.padding(16.dp))
                            }
                        }
                    }
                }
                PlanSubTab.GOALS -> {
                    item {
                        Button(onClick = { showAddGoal = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Add Goal")
                        }
                    }
                    if (state.goals.isEmpty()) {
                        item { EmptyStateCard("No financial goals yet.") }
                    } else {
                        items(state.goals, key = { it.id }) { goal ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("${goal.name} (${goal.goalType.name} · ${goal.status.name})", style = MaterialTheme.typography.titleMedium)
                                    Text("Target: ${UiFormatters.formatInr(goal.targetPaise)}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    adjustTargetId?.let { liabId ->
        AlertDialog(
            onDismissRequest = { adjustTargetId = null },
            title = { Text("Adjust Remaining Installment Schedule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        adjustCountText, { adjustCountText = it },
                        label = { Text("Target unsettled count") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        adjustStartText, { adjustStartText = it },
                        label = { Text("New start date (YYYY-MM-DD, optional)") },
                        singleLine = true,
                    )
                    localError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = adjustCountText.toIntOrNull()
                        if (target == null || target < 0) {
                            localError = "Enter a valid non-negative integer."
                            return@TextButton
                        }
                        val startDate = if (adjustStartText.isBlank()) null else try {
                            LocalDate.parse(adjustStartText.trim())
                        } catch (_: Exception) {
                            localError = "Date must be YYYY-MM-DD."
                            return@TextButton
                        }
                        onAdjustLiability(liabId, target, startDate, adjustFreq)
                        adjustTargetId = null
                        localError = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { adjustTargetId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }

    if (showAddGoal) {
        AlertDialog(
            onDismissRequest = { showAddGoal = false },
            title = { Text("Add Financial Goal") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(goalName, { goalName = it }, label = { Text("Goal name") }, singleLine = true)
                    OutlinedTextField(
                        goalTargetText, { goalTargetText = it }, label = { Text("Target amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoalType.entries.forEach { gt ->
                            FilterChip(selected = goalType == gt, onClick = { goalType = gt }, label = { Text(gt.name) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = extAttested, onCheckedChange = { extAttested = it })
                        Text("I understand external balances require manual attestation.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val paise = UiFormatters.parseRupeesToPaise(goalTargetText) ?: return@TextButton
                        if (goalName.isBlank()) return@TextButton
                        onCreateGoal(goalName, goalType, paise)
                        showAddGoal = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddGoal = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }
}

/** 4. Transactions, Import & Reconciliation Screen (incl. manual paste + clear clipboard + picker). */
@Composable
fun ActivityScreen(
    state: PaisaPilotUiState,
    onPostManualTx: (String?, TransactionType, TransactionDirection, Long, String, String?) -> Unit,
    onAssignAccount: (String, String) -> Unit,
    onSkipOccurrence: (String) -> Unit,
    onReopenOccurrence: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var filterUnassigned by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var pasteStatus by remember { mutableStateOf<String?>(null) }

    val visibleTxs = if (filterUnassigned) {
        state.transactions.filter { it.assignmentStatus == AssignmentStatus.UNASSIGNED_ACCOUNT }
    } else {
        state.transactions
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Transactions & Reconciliation", style = MaterialTheme.typography.headlineSmall)
        }
        // Manual SMS paste (available in BOTH flavors inside src/main/)
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Import Bank SMS (Manual Paste)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Privacy: Raw SMS text is parsed strictly in memory and never stored or logged.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("Paste bank alert text") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val parsed = com.paisapilot.sms.core.BankSmsParser.parse(
                                    RawSmsInput("MANUAL", pasteText, java.time.Instant.now()),
                                    state.profile?.financialZoneId ?: ZoneId.of("Asia/Kolkata"),
                                )
                                pasteStatus = if (parsed == null) {
                                    "Not recognized as a bank transaction alert."
                                } else {
                                    "Parsed ${parsed.type} ${UiFormatters.formatInr(parsed.amountPaise)} (hint: ${parsed.accountHint ?: "none"})."
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Parse Alert") }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(""))
                                pasteText = ""
                                pasteStatus = "Clipboard cleared."
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Clear Clipboard") }
                    }
                    pasteStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item {
            FilterChip(
                selected = filterUnassigned,
                onClick = { filterUnassigned = !filterUnassigned },
                label = { Text("Unassigned Only") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
        if (visibleTxs.isEmpty()) {
            item { EmptyStateCard("No matching transactions.") }
        } else {
            items(visibleTxs, key = { it.id }) { tx ->
                val signed = if (tx.direction == TransactionDirection.OUTFLOW) -tx.amountPaise else tx.amountPaise
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tx.merchant ?: tx.category, style = MaterialTheme.typography.titleSmall)
                            Text("${tx.type.name} · ${tx.assignmentStatus.name}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            UiFormatters.formatInr(signed),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics {
                                contentDescription = UiFormatters.formatCurrencyContentDescription(signed, tx.merchant ?: tx.category)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Multi-occurrence picker dialog for `AllocationSelectionRequired` (`05-PART-IV-UI-AND-WORKFLOWS.md`). */
@Composable
fun AllocationSelectionPickerDialog(
    excessPaise: Long,
    candidateLinkIds: List<String>,
    onConfirmSelection: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedId by remember { mutableStateOf(candidateLinkIds.firstOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Link to Reduce") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This reversal creates an excess of ${UiFormatters.formatInr(excessPaise)}. Choose which linked occurrence to reduce:",
                    style = MaterialTheme.typography.bodySmall,
                )
                candidateLinkIds.forEach { linkId ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { selectedId = linkId },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selectedId == linkId, onClick = { selectedId = linkId })
                        Text("Link $linkId")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selectedId?.let(onConfirmSelection) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Reduce Selected") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
    )
}

/** 5. Forecast & Settings Screen (6/12/24 mo + What-If + Security/Backup slots). */
@Composable
fun ForecastAndSettingsScreen(
    state: PaisaPilotUiState,
    flagSecureEnabled: Boolean,
    appLockEnabled: Boolean,
    canEnableAppLock: Boolean,
    onToggleFlagSecure: (Boolean) -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onHorizonChange: (Int) -> Unit,
    onUpdateZoneId: (ZoneId) -> Unit,
    onExportBackup: (CharArray) -> Unit = {},
    onRestoreBackup: (CharArray) -> Unit = {},
    onWipeAllData: () -> Unit = {},
) {
    var whatIfInput by remember { mutableStateOf("") }
    var showExportDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }
    val snap = state.snapshot
    val buckets = remember(state.snapshot, state.occurrences, state.confirmedLinks, state.forecastHorizonMonths) {
        if (snap == null) emptyList()
        else ForecastEngine.project(
            openingLiquidCashPaise = snap.totalLiquidCashPaise,
            today = snap.asOfDate,
            months = state.forecastHorizonMonths,
            accounts = state.accounts,
            occurrences = state.occurrences,
            confirmedLinks = state.confirmedLinks,
        )
    }
    val whatIfPaise = UiFormatters.parseRupeesToPaise(whatIfInput) ?: 0L

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Forecast & What-If", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(6, 12, 24).forEach { m ->
                    FilterChip(
                        selected = state.forecastHorizonMonths == m,
                        onClick = { onHorizonChange(m) },
                        label = { Text("${m}m") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
        }
        item {
            OutlinedTextField(
                value = whatIfInput,
                onValueChange = { whatIfInput = it },
                label = { Text("One-time What-If cost (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        items(buckets.take(6)) { bucket ->
            val adjusted = bucket.endingLiquidCashPaise - whatIfPaise
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(bucket.month.toString(), style = MaterialTheme.typography.titleSmall)
                    Text("Projected Ending Liquid: ${UiFormatters.formatInr(adjusted)}", style = MaterialTheme.typography.bodySmall)
                    if (bucket.projectedCardEmiChargePaise > 0L) {
                        Text(
                            "Card-debt increase (EMI): ${UiFormatters.formatInr(bucket.projectedCardEmiChargePaise)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // Settings
        item {
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Text("Security & Settings", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Protect screenshots (FLAG_SECURE)")
                Switch(checked = flagSecureEnabled, onCheckedChange = onToggleFlagSecure)
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("App Lock (Biometric / Screen Lock)")
                    if (!canEnableAppLock) {
                        Text("Enroll a device screen lock to enable.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Switch(
                    checked = appLockEnabled && canEnableAppLock,
                    enabled = canEnableAppLock,
                    onCheckedChange = onToggleAppLock,
                )
            }
        }
        item {
            Text(
                "Build: ${BuildConfig.FLAVOR} (${BuildConfig.APPLICATION_ID}) · Zone: ${state.profile?.financialZoneId?.id ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { passphraseInput = ""; showExportDialog = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Export Encrypted Backup (SAF)") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { passphraseInput = ""; showRestoreDialog = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Restore Encrypted Backup (SAF)") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showWipeConfirm = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Wipe All Data", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false; passphraseInput = "" },
            title = { Text("Export Encrypted Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "A forgotten backup passphrase cannot be recovered (local-only, zero server).",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        label = { Text("Backup passphrase") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chars = passphraseInput.toCharArray()
                        passphraseInput = ""
                        showExportDialog = false
                        if (chars.isNotEmpty()) onExportBackup(chars)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Choose Location & Export") }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false; passphraseInput = "" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false; passphraseInput = "" },
            title = { Text("Restore Encrypted Backup") },
            text = {
                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = { passphraseInput = it },
                    label = { Text("Backup passphrase") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chars = passphraseInput.toCharArray()
                        passphraseInput = ""
                        showRestoreDialog = false
                        if (chars.isNotEmpty()) onRestoreBackup(chars)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Select Backup File") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreDialog = false; passphraseInput = "" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text("Confirm Wipe All Data") },
            text = { Text("This permanently deletes the encrypted local database, WAL/SHM/journal files, Keystore key, and preferences.") },
            confirmButton = {
                TextButton(
                    onClick = { showWipeConfirm = false; onWipeAllData() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Yes, Wipe Everything", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EmptyStateCard(message: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

