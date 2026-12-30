package com.paisapilot.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.paisapilot.domain.*
import com.paisapilot.ui.format.UiFormatters
import com.paisapilot.ui.format.UiFormatters.toUiBanner
import com.paisapilot.ui.format.WarningSeverity
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import java.time.Instant
import java.time.ZoneId

/**
 * Opaque route identifiers only — never amounts, account hints, or SMS text (`05-PART-IV-UI-AND-WORKFLOWS.md`).
 */
enum class MainTab(val route: String, val label: String) {
    DASHBOARD("tab_dashboard", "Dashboard"),
    ACCOUNTS("tab_accounts", "Accounts"),
    PLAN("tab_plan", "Plan"),
    ACTIVITY("tab_activity", "Activity"),
    FORECAST("tab_forecast", "Forecast"),
}

@Composable
fun OnboardingScreen(
    inlineError: String?,
    onComplete: (String, ZoneId, String, AccountType, Long, Instant) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var zoneText by remember { mutableStateOf("Asia/Kolkata") }
    var accountName by remember { mutableStateOf("Primary Bank") }
    var balanceText by remember { mutableStateOf("0.00") }
    var selectedType by remember { mutableStateOf(AccountType.BANK) }
    var localError by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Welcome to PaisaPilot", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Local-first, encrypted personal finance. No internet permission, zero cloud tracking.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Your name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = zoneText,
                onValueChange = { zoneText = it },
                label = { Text("Financial timezone (IANA)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = accountName,
                onValueChange = { accountName = it },
                label = { Text("First account name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AccountType.BANK, AccountType.CASH, AccountType.WALLET).forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = { Text(type.name) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            OutlinedTextField(
                value = balanceText,
                onValueChange = { balanceText = it },
                label = { Text("Opening balance (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val err = localError ?: inlineError
            if (!err.isNullOrBlank()) {
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = {
                    val zone = try { ZoneId.of(zoneText.trim()) } catch (_: Exception) {
                        localError = "Enter a valid IANA timezone (e.g., Asia/Kolkata)."
                        return@Button
                    }
                    val paise = UiFormatters.parseRupeesToPaise(balanceText)
                    if (paise == null) {
                        localError = "Enter a valid INR amount (e.g., 25000.00)."
                        return@Button
                    }
                    localError = null
                    onComplete(name, zone, accountName, selectedType, paise, Instant.now())
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Start Tracking")
            }
        }
    }
}

@Composable
fun DashboardScreen(state: PaisaPilotUiState) {
    val snap = state.snapshot
    var affordInput by remember { mutableStateOf("") }
    var affordFeedback by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Dashboard & Health",
                style = MaterialTheme.typography.headlineSmall,
            )
            state.profile?.let {
                Text(
                    text = "As of ${snap?.asOfDate ?: "—"} (${it.financialZoneId.id})",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (snap == null) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Add your first account or complete onboarding to see your financial health.",
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            return@LazyColumn
        }

        item {
            MetricCard("Total Liquid Cash", snap.totalLiquidCashPaise)
        }
        item {
            MetricCard("Free Spendable Cash", snap.freeSpendableCashPaise)
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    MetricCard("Card Debt Owed", -snap.creditCardDebtOwedPaise)
                }
                Box(modifier = Modifier.weight(1f)) {
                    MetricCard("Emergency Fund", snap.emergencyFundAllocatedPaise)
                }
            }
        }

        // DomainWarning strip
        if (snap.warnings.isNotEmpty()) {
            item {
                Text("Warnings & Notices", style = MaterialTheme.typography.titleMedium)
            }
            items(snap.warnings) { warning ->
                val banner = warning.toUiBanner()
                WarningCard(banner.severity, banner.title, banner.message)
            }
        }

        // Quick Affordability Check with inline validation
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quick Affordability Check", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = affordInput,
                        onValueChange = { affordInput = it },
                        label = { Text("Planned purchase (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val paise = UiFormatters.parseRupeesToPaise(affordInput)
                            affordFeedback = if (paise == null || paise <= 0L) {
                                "Enter a positive INR amount."
                            } else if (paise <= snap.freeSpendableCashPaise) {
                                "Covered by Free Spendable Cash (${UiFormatters.formatInr(snap.freeSpendableCashPaise - paise)} left)."
                            } else {
                                "Exceeds Free Spendable Cash by ${UiFormatters.formatInr(paise - snap.freeSpendableCashPaise)}."
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Check")
                    }
                    affordFeedback?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun AccountsScreen(
    state: PaisaPilotUiState,
    onCreateAccount: (String, AccountType, Long, Long?, String?) -> Unit,
    onConfirmBalance: (String, Long) -> Unit,
    onArchiveAccount: (String) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf(AccountType.BANK) }
    var newOpening by remember { mutableStateOf("0.00") }
    var newLimit by remember { mutableStateOf("") }
    var newHint by remember { mutableStateOf("") }
    var confirmAccountId by remember { mutableStateOf<String?>(null) }
    var confirmText by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Accounts & Balances", style = MaterialTheme.typography.headlineSmall)
                Button(onClick = { showAdd = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Add")
                }
            }
        }
        items(state.accounts, key = { it.id }) { acc ->
            val bal = state.snapshot?.accountBalancesPaise?.get(acc.id) ?: acc.openingBalancePaise
            val availCredit = MoneyMath.calculatedAvailableCredit(acc, bal)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${acc.name} (${acc.type.name} · ${acc.status.name})", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = UiFormatters.formatInr(bal),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics {
                            contentDescription = UiFormatters.formatCurrencyContentDescription(bal, acc.name)
                        },
                    )
                    if (acc.type == AccountType.CREDIT_CARD && availCredit != null) {
                        Text(
                            "Limit: ${UiFormatters.formatInr(acc.creditLimitPaise ?: 0L)} · Calc. Available: ${UiFormatters.formatInr(availCredit)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    acc.confirmedBalancePaise?.let { conf ->
                        Text(
                            "Confirmed snapshot: ${UiFormatters.formatInr(conf)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (acc.status == EntityStatus.ACTIVE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    confirmAccountId = acc.id
                                    confirmText = ""
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Confirm Balance")
                            }
                            OutlinedButton(
                                onClick = { onArchiveAccount(acc.id) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Archive")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newName, { newName = it }, label = { Text("Name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AccountType.entries.forEach { t ->
                            FilterChip(selected = newType == t, onClick = { newType = t }, label = { Text(t.name.take(4)) })
                        }
                    }
                    OutlinedTextField(
                        newOpening, { newOpening = it }, label = { Text("Opening balance (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                    )
                    if (newType == AccountType.CREDIT_CARD) {
                        OutlinedTextField(
                            newLimit, { newLimit = it }, label = { Text("Credit limit (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                        )
                    }
                    OutlinedTextField(newHint, { newHint = it }, label = { Text("Last 4 digits hint") }, singleLine = true)
                    formError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val openPaise = UiFormatters.parseRupeesToPaise(newOpening)
                        if (openPaise == null || newName.isBlank()) {
                            formError = "Enter a valid name and opening balance."
                            return@TextButton
                        }
                        val limitPaise = if (newType == AccountType.CREDIT_CARD && newLimit.isNotBlank()) {
                            UiFormatters.parseRupeesToPaise(newLimit)
                        } else null
                        onCreateAccount(newName, newType, openPaise, limitPaise, newHint.ifBlank { null })
                        showAdd = false
                        formError = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }

    confirmAccountId?.let { accId ->
        AlertDialog(
            onDismissRequest = { confirmAccountId = null },
            title = { Text("Confirm Current Balance") },
            text = {
                OutlinedTextField(
                    confirmText, { confirmText = it }, label = { Text("Statement balance (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val paise = UiFormatters.parseRupeesToPaise(confirmText) ?: return@TextButton
                        onConfirmBalance(accId, paise)
                        confirmAccountId = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAccountId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun MetricCard(title: String, paise: Long) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = UiFormatters.formatInr(paise),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics {
                    contentDescription = UiFormatters.formatCurrencyContentDescription(paise, title)
                },
            )
        }
    }
}

@Composable
fun WarningCard(severity: WarningSeverity, title: String, message: String) {
    val icon = when (severity) {
        WarningSeverity.CRITICAL -> Icons.Filled.Error
        WarningSeverity.WARNING -> Icons.Filled.Warning
        WarningSeverity.INFO -> Icons.Filled.Info
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(imageVector = icon, contentDescription = severity.name)
            Column {
                Text("${severity.name} · $title", style = MaterialTheme.typography.labelLarge)
                Text(message, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

