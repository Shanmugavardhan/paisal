package com.paisapilot.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paisapilot.BuildConfig
import com.paisapilot.data.v2.LiabilityDisplayMetaEntity
import com.paisapilot.data.v2.UserCategoryEntity
import com.paisapilot.domain.*
import com.paisapilot.ui.components.ScreenIntroPager
import com.paisapilot.ui.components.ScreenIntros
import com.paisapilot.ui.format.UiFormatters
import com.paisapilot.ui.format.UiFormatters.toUiBanner
import com.paisapilot.ui.theme.PaisaPilotColors
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Exact v2.0 5-tab navigation (Q4A): Dashboard | Accounts | Calendar | Graphs | Settings. */
enum class V2Tab(val label: String) {
    DASHBOARD("Dashboard"),
    ACCOUNTS("Accounts"),
    CALENDAR("Calendar"),
    GRAPHS("Graphs"),
    SETTINGS("Settings"),
}

@Composable
fun V2MainShell(
    state: PaisaPilotUiState,
    categories: List<UserCategoryEntity>,
    liabilityMeta: Map<String, LiabilityDisplayMetaEntity>,
    isIntroSeen: (String) -> Boolean,
    onMarkIntroSeen: (String) -> Unit,
    onResetAllIntros: () -> Unit,
    flagSecureEnabled: Boolean,
    appLockEnabled: Boolean,
    lockTimeoutSeconds: Int,
    canEnableAppLock: Boolean,
    isDirectInboxSupported: Boolean,
    onToggleFlagSecure: (Boolean) -> Unit,
    onRequestToggleAppLock: (Boolean) -> Unit,
    onChangeLockTimeout: (Int) -> Unit,
    onLockNow: () -> Unit,
    onCompleteOnboarding: (String, ZoneId, String, AccountType, Long, Instant) -> Unit,
    onCreateAccount: (String, AccountType, Long, Long?, String?) -> Unit,
    onConfirmBalance: (String, Long) -> Unit,
    onArchiveAccount: (String) -> Unit,
    onCreateLiabilityV2: (String, String?, Boolean, Long, String, Boolean, RecurrenceFrequency, Int, Long, LocalDate, Long?, Int?, String?, String?, String?) -> Unit,
    onTogglePrimaryLiability: (String, Boolean) -> Unit,
    onCategorizeTransaction: (Transaction, String, String?, String?) -> Unit,
    onAddCustomCategory: (String, String?, String, Long) -> Unit,
    onDeleteCategoryWithReplacement: (String, String) -> Unit,
    onScanPast30DaysSms: () -> Unit,
    onExportBackup: (CharArray) -> Unit,
    onRestoreBackup: (CharArray) -> Unit,
    onWipeAllData: () -> Unit,
    onDismissFeedback: () -> Unit,
) {
    if (state.isLoading) {
        Box(Modifier.fillMaxSize().background(PaisaPilotColors.Background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = PaisaPilotColors.AccentMint)
        }
        return
    }
    if (state.needsOnboarding) {
        OnboardingScreen(inlineError = state.inlineError, onComplete = onCompleteOnboarding)
        return
    }

    var selectedTab by remember { mutableStateOf(V2Tab.DASHBOARD) }
    var introVersion by remember { mutableIntStateOf(0) }
    var categorizingTx by remember { mutableStateOf<Transaction?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.inlineError, state.inlineNotice) {
        val msg = state.inlineError ?: state.inlineNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onDismissFeedback()
    }

    Scaffold(
        containerColor = PaisaPilotColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = PaisaPilotColors.Surface) {
                V2Tab.entries.forEach { tab ->
                    val icon = when (tab) {
                        V2Tab.DASHBOARD -> Icons.Filled.Home
                        V2Tab.ACCOUNTS -> Icons.Filled.AccountBalanceWallet
                        V2Tab.CALENDAR -> Icons.Filled.DateRange
                        V2Tab.GRAPHS -> Icons.Filled.TrendingUp
                        V2Tab.SETTINGS -> Icons.Filled.Settings
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            when (selectedTab) {
                V2Tab.DASHBOARD -> V2DashboardScreen(
                    state = state,
                    liabilityMeta = liabilityMeta,
                    showIntro = remember(introVersion) { !isIntroSeen("dashboard") },
                    onDismissIntro = { onMarkIntroSeen("dashboard"); introVersion++ },
                    onTogglePrimary = onTogglePrimaryLiability,
                    onPickCategoryForTx = { categorizingTx = it },
                )
                V2Tab.ACCOUNTS -> V2AccountsScreen(
                    state = state,
                    liabilityMeta = liabilityMeta,
                    showIntro = remember(introVersion) { !isIntroSeen("accounts") },
                    onDismissIntro = { onMarkIntroSeen("accounts"); introVersion++ },
                    onCreateAccount = onCreateAccount,
                    onConfirmBalance = onConfirmBalance,
                    onArchiveAccount = onArchiveAccount,
                    onPickCategoryForTx = { categorizingTx = it },
                )
                V2Tab.CALENDAR -> CalendarScreen(
                    state = state,
                    categories = categories,
                    liabilityMeta = liabilityMeta,
                    showIntro = remember(introVersion) { !isIntroSeen("calendar") },
                    onDismissIntro = { onMarkIntroSeen("calendar"); introVersion++ },
                    onCreateLiabilityV2 = onCreateLiabilityV2,
                )
                V2Tab.GRAPHS -> GraphsScreen(
                    state = state,
                    showIntro = remember(introVersion) { !isIntroSeen("graphs") },
                    onDismissIntro = { onMarkIntroSeen("graphs"); introVersion++ },
                )
                V2Tab.SETTINGS -> V2SettingsScreen(
                    state = state,
                    categories = categories,
                    showIntro = remember(introVersion) { !isIntroSeen("settings") },
                    onDismissIntro = { onMarkIntroSeen("settings"); introVersion++ },
                    onReplayAllIntros = { onResetAllIntros(); introVersion++ },
                    flagSecureEnabled = flagSecureEnabled,
                    appLockEnabled = appLockEnabled,
                    lockTimeoutSeconds = lockTimeoutSeconds,
                    canEnableAppLock = canEnableAppLock,
                    isDirectInboxSupported = isDirectInboxSupported,
                    onToggleFlagSecure = onToggleFlagSecure,
                    onRequestToggleAppLock = onRequestToggleAppLock,
                    onChangeLockTimeout = onChangeLockTimeout,
                    onLockNow = onLockNow,
                    onAddCustomCategory = onAddCustomCategory,
                    onDeleteCategoryWithReplacement = onDeleteCategoryWithReplacement,
                    onScanPast30DaysSms = onScanPast30DaysSms,
                    onExportBackup = onExportBackup,
                    onRestoreBackup = onRestoreBackup,
                    onWipeAllData = onWipeAllData,
                )
            }
        }
    }

    // Card-based Category -> Sub-category -> Specific Liability picker (Q6a, Q13)
    categorizingTx?.let { tx ->
        CardCategorizeDialog(
            tx = tx,
            categories = categories,
            activeLiabilities = state.liabilities.filter { it.status == EntityStatus.ACTIVE },
            onDismiss = { categorizingTx = null },
            onConfirm = { topId, subId, liabId ->
                onCategorizeTransaction(tx, topId, subId, liabId)
                categorizingTx = null
            },
        )
    }
}

@Composable
private fun V2DashboardScreen(
    state: PaisaPilotUiState,
    liabilityMeta: Map<String, LiabilityDisplayMetaEntity>,
    showIntro: Boolean,
    onDismissIntro: () -> Unit,
    onTogglePrimary: (String, Boolean) -> Unit,
    onPickCategoryForTx: (Transaction) -> Unit,
) {
    val snap = state.snapshot
    val uncategorized = state.transactions.filter { !it.reviewed || it.category == "OTHER" }
    val activeLiabs = state.liabilities.filter { it.status == EntityStatus.ACTIVE }
    val primaryLiabs = activeLiabs.filter { liabilityMeta[it.id]?.isPrimary == true }
    val secondaryLiabs = activeLiabs.filter { liabilityMeta[it.id]?.isPrimary != true }
    val needsPrimaryPrompt = primaryLiabs.isEmpty() && secondaryLiabs.isNotEmpty()

    val primaryDebtPaise = primaryLiabs.sumOf { snap?.derivedLiabilities?.get(it.id)?.scheduledRemainingPaymentsPaise ?: 0L }
    val secondaryDebtPaise = secondaryLiabs.sumOf { snap?.derivedLiabilities?.get(it.id)?.scheduledRemainingPaymentsPaise ?: 0L } +
        (snap?.creditCardDebtOwedPaise ?: 0L)

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(PaisaPilotColors.Background).padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showIntro) {
            item { ScreenIntroPager(ScreenIntros.dashboard, onDismiss = onDismissIntro) }
        }
        item {
            Text("Dashboard", style = MaterialTheme.typography.headlineSmall)
            state.profile?.let {
                Text("As of ${snap?.asOfDate ?: "—"} · ${it.financialZoneId.id}", style = MaterialTheme.typography.bodySmall)
            }
        }

        // Balance Savings (Total Liquid Cash, Q24)
        item {
            V2MetricCard("Balance Savings", snap?.totalLiquidCashPaise ?: 0L, PaisaPilotColors.AccentMint)
        }
        // Primary & Secondary Debts (Q4)
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    V2MetricCard("Primary Debts", -primaryDebtPaise, PaisaPilotColors.AccentCoral)
                }
                Box(Modifier.weight(1f)) {
                    V2MetricCard("Secondary Debts", -secondaryDebtPaise, PaisaPilotColors.AccentAmber)
                }
            }
        }

        // Dashboard-only prompt to pick next Primary debt when cleared (Q6E)
        if (needsPrimaryPrompt) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.SurfaceVariant),
                    border = BorderStroke(1.dp, PaisaPilotColors.AccentAmber),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Pick Your Next Primary Debt", style = MaterialTheme.typography.titleMedium, color = PaisaPilotColors.AccentAmber)
                        Text("No active Primary debt is selected. Tap a Secondary debt to promote it:", style = MaterialTheme.typography.bodySmall)
                        secondaryLiabs.forEach { liab ->
                            OutlinedButton(
                                onClick = { onTogglePrimary(liab.id, true) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("Promote: ${liab.name}")
                            }
                        }
                    }
                }
            }
        }

        // Uncategorised review banner (Q12C)
        if (uncategorized.isNotEmpty()) {
            item {
                Text("Needs Categorisation (${uncategorized.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(uncategorized.take(5), key = { it.id }) { tx ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onPickCategoryForTx(tx) },
                    colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                    border = BorderStroke(1.dp, PaisaPilotColors.AccentAmber.copy(alpha = 0.5f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tx.merchant ?: "Unlabelled Transaction", style = MaterialTheme.typography.titleSmall)
                            Text("Tap to categorise", style = MaterialTheme.typography.bodySmall, color = PaisaPilotColors.AccentAmber)
                        }
                        Text(UiFormatters.formatInr(tx.amountPaise), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        // DomainWarning banners
        val warnings = snap?.warnings.orEmpty()
        if (warnings.isNotEmpty()) {
            item { Text("Warnings", style = MaterialTheme.typography.titleMedium) }
            items(warnings) { w ->
                val b = w.toUiBanner()
                WarningCard(b.severity, b.title, b.message)
            }
        }
    }
}

@Composable
private fun V2AccountsScreen(
    state: PaisaPilotUiState,
    liabilityMeta: Map<String, LiabilityDisplayMetaEntity>,
    showIntro: Boolean,
    onDismissIntro: () -> Unit,
    onCreateAccount: (String, AccountType, Long, Long?, String?) -> Unit,
    onConfirmBalance: (String, Long) -> Unit,
    onArchiveAccount: (String) -> Unit,
    onPickCategoryForTx: (Transaction) -> Unit,
) {
    var selectedAccountId by remember { mutableStateOf<String?>(null) }
    var subTab by remember { mutableIntStateOf(0) } // 0 = Categorised, 1 = Pending Liabilities
    val today = state.snapshot?.asOfDate ?: LocalDate.now()
    val curYm = YearMonth.from(today)

    val categorizedTxs = state.transactions.filter { it.reviewed && it.category != "OTHER" }
    val pendingOccs = state.occurrences.filter { occ ->
        occ.planType == PlanType.LIABILITY &&
            (occ.status == OccurrenceStatus.EXPECTED || occ.status == OccurrenceStatus.PARTIAL) &&
            (occ.dueDate.isBefore(today) || YearMonth.from(occ.dueDate) == curYm)
    }.sortedBy { it.dueDate }

    if (selectedAccountId != null) {
        val acc = state.accounts.firstOrNull { it.id == selectedAccountId }
        val accTxs = state.transactions.filter { it.accountId == selectedAccountId }
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(PaisaPilotColors.Background).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selectedAccountId = null }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back to Accounts")
                    }
                    Text(acc?.name ?: "Account Detail", style = MaterialTheme.typography.headlineSmall)
                }
            }
            if (accTxs.isEmpty()) {
                item { Text("No transactions for this account yet.", style = MaterialTheme.typography.bodySmall) }
            } else {
                items(accTxs, key = { it.id }) { tx ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onPickCategoryForTx(tx) },
                        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(tx.merchant ?: tx.category, style = MaterialTheme.typography.titleSmall)
                                Text("Category: ${tx.category} (tap to edit)", style = MaterialTheme.typography.bodySmall, color = PaisaPilotColors.AccentBlue)
                            }
                            Text(UiFormatters.formatInr(if (tx.direction == TransactionDirection.OUTFLOW) -tx.amountPaise else tx.amountPaise))
                        }
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(PaisaPilotColors.Background).padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showIntro) {
            item { ScreenIntroPager(ScreenIntros.accounts, onDismiss = onDismissIntro) }
        }
        item {
            Text("Accounts", style = MaterialTheme.typography.headlineSmall)
        }
        // Account cards (tap to open scoped Account Detail)
        items(state.accounts, key = { it.id }) { acc ->
            val bal = state.snapshot?.accountBalancesPaise?.get(acc.id) ?: acc.openingBalancePaise
            Card(
                modifier = Modifier.fillMaxWidth().clickable { selectedAccountId = acc.id },
                colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                border = BorderStroke(1.dp, PaisaPilotColors.CardBorder),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(acc.name, style = MaterialTheme.typography.titleMedium)
                        Text("${acc.type.name} · Tap to view transactions", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(UiFormatters.formatInr(bal), style = MaterialTheme.typography.titleMedium, color = PaisaPilotColors.AccentMint)
                }
            }
        }
        // Two switchable sections with counts (Q9A, Q11)
        item {
            TabRow(selectedTabIndex = subTab, containerColor = PaisaPilotColors.Surface) {
                Tab(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    text = { Text("Categorised (${categorizedTxs.size})") },
                )
                Tab(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    text = { Text("Pending (${pendingOccs.size})") },
                )
            }
        }
        if (subTab == 0) {
            if (categorizedTxs.isEmpty()) {
                item { Text("No categorised transactions yet.", style = MaterialTheme.typography.bodySmall) }
            } else {
                items(categorizedTxs, key = { it.id }) { tx ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onPickCategoryForTx(tx) },
                        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(tx.merchant ?: tx.category, style = MaterialTheme.typography.titleSmall)
                                Text(tx.category, style = MaterialTheme.typography.bodySmall, color = PaisaPilotColors.AccentBlue)
                            }
                            Text(UiFormatters.formatInr(if (tx.direction == TransactionDirection.OUTFLOW) -tx.amountPaise else tx.amountPaise))
                        }
                    }
                }
            }
        } else {
            // Pending liabilities — NEVER manually "Mark Paid" (Q11!)
            item {
                Text(
                    "Pending liabilities clear automatically only when a categorised transaction links to them.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (pendingOccs.isEmpty()) {
                item { Text("No overdue or upcoming liabilities for this month.", style = MaterialTheme.typography.bodySmall) }
            } else {
                items(pendingOccs, key = { it.id }) { occ ->
                    val isOverdue = occ.dueDate.isBefore(today)
                    val meta = liabilityMeta[occ.planId]
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
                        border = BorderStroke(1.dp, if (isOverdue) PaisaPilotColors.AccentCoral else PaisaPilotColors.CardBorder),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(meta?.shortLabel ?: occ.planId, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${if (isOverdue) "OVERDUE" else "DUE"} · ${occ.dueDate}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isOverdue) PaisaPilotColors.AccentCoral else PaisaPilotColors.TextSecondary,
                                )
                            }
                            Text(UiFormatters.formatInr(occ.expectedAmountPaise), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun V2SettingsScreen(
    state: PaisaPilotUiState,
    categories: List<UserCategoryEntity>,
    showIntro: Boolean,
    onDismissIntro: () -> Unit,
    onReplayAllIntros: () -> Unit,
    flagSecureEnabled: Boolean,
    appLockEnabled: Boolean,
    lockTimeoutSeconds: Int,
    canEnableAppLock: Boolean,
    isDirectInboxSupported: Boolean,
    onToggleFlagSecure: (Boolean) -> Unit,
    onRequestToggleAppLock: (Boolean) -> Unit,
    onChangeLockTimeout: (Int) -> Unit,
    onLockNow: () -> Unit,
    onAddCustomCategory: (String, String?, String, Long) -> Unit,
    onDeleteCategoryWithReplacement: (String, String) -> Unit,
    onScanPast30DaysSms: () -> Unit,
    onExportBackup: (CharArray) -> Unit,
    onRestoreBackup: (CharArray) -> Unit,
    onWipeAllData: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var pasteText by remember { mutableStateOf("") }
    var pasteStatus by remember { mutableStateOf<String?>(null) }
    var showAddCategory by remember { mutableStateOf(false) }
    var newCatName by remember { mutableStateOf("") }
    var newCatGroup by remember { mutableStateOf("DEBT") }
    var showExportDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var passText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(PaisaPilotColors.Background).padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showIntro) {
            item { ScreenIntroPager(ScreenIntros.settings, onDismiss = onDismissIntro) }
        }
        item { Text("Settings & Security", style = MaterialTheme.typography.headlineSmall) }

        // App Lock (FIXED Q25: confirms biometric before ON + timeout + Lock Now!)
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("App Lock", style = MaterialTheme.typography.titleMedium)
                            Text(if (canEnableAppLock) "Biometric or PIN required on resume" else "Set a device screen lock first", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = appLockEnabled, enabled = canEnableAppLock, onCheckedChange = onRequestToggleAppLock)
                    }
                    if (appLockEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "Immediate", 30 to "30s", 60 to "60s").forEach { (sec, label) ->
                                FilterChip(
                                    selected = lockTimeoutSeconds == sec,
                                    onClick = { onChangeLockTimeout(sec) },
                                    label = { Text(label) },
                                )
                            }
                        }
                        OutlinedButton(onClick = onLockNow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Lock Now")
                        }
                    }
                }
            }
        }

        // FLAG_SECURE + Replay Intros
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Block screenshots (FLAG_SECURE)", style = MaterialTheme.typography.titleSmall)
                        Switch(checked = flagSecureEnabled, onCheckedChange = onToggleFlagSecure)
                    }
                    OutlinedButton(onClick = onReplayAllIntros, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Replay Intro Guides")
                    }
                }
            }
        }

        // SMS Import (Q26: scan past 30 days on directInbox)
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Bank SMS Import", style = MaterialTheme.typography.titleMedium)
                    if (isDirectInboxSupported) {
                        Button(onClick = onScanPast30DaysSms, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Scan Past 30 Days SMS Inbox")
                        }
                    }
                    OutlinedTextField(pasteText, { pasteText = it }, label = { Text("Manual SMS paste") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val p = com.paisapilot.sms.core.BankSmsParser.parse(RawSmsInput("MANUAL", pasteText, Instant.now()), state.profile?.financialZoneId ?: ZoneId.of("Asia/Kolkata"))
                            pasteStatus = if (p == null) "Not recognized." else "Parsed ${p.type} ${UiFormatters.formatInr(p.amountPaise)}"
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Parse") }
                        OutlinedButton(onClick = { clipboard.setText(AnnotatedString("")); pasteText = ""; pasteStatus = "Clipboard cleared." }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Clear Clipboard")
                        }
                    }
                    pasteStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        // Custom Categories (Q16–Q17)
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Categories (${categories.size})", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { showAddCategory = true }) { Text("+ Add") }
                    }
                    Text("Tap '+ Add' to create custom categories or sub-categories.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Encrypted Backup / Restore / Wipe
        item {
            OutlinedButton(onClick = { passText = ""; showExportDialog = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Export Encrypted Backup (SAF)") }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { passText = ""; showRestoreDialog = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Restore Encrypted Backup (SAF)") }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { showWipeConfirm = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Wipe All Data", color = PaisaPilotColors.AccentCoral) }
            Spacer(Modifier.height(6.dp))
            Text("Build: ${BuildConfig.FLAVOR} (${BuildConfig.APPLICATION_ID})", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (showAddCategory) {
        AlertDialog(
            onDismissRequest = { showAddCategory = false },
            containerColor = PaisaPilotColors.Surface,
            title = { Text("Add Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newCatName, { newCatName = it }, label = { Text("Category name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("DEBT", "SAVINGS", "INVESTMENTS", "LIVING_EXPENSES").forEach { g ->
                            FilterChip(selected = newCatGroup == g, onClick = { newCatGroup = g }, label = { Text(g.take(4)) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newCatName.isNotBlank()) {
                        onAddCustomCategory(newCatName.trim(), null, newCatGroup, PaisaPilotColors.LiabilityPaletteHex.random())
                        newCatName = ""
                        showAddCategory = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddCategory = false }) { Text("Cancel") } },
        )
    }
    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false; passText = "" },
            containerColor = PaisaPilotColors.Surface,
            title = { Text("Export Encrypted Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("A forgotten backup passphrase cannot be recovered (local-only, zero server).", color = PaisaPilotColors.AccentCoral, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(passText, { passText = it }, label = { Text("Backup passphrase") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val c = passText.toCharArray(); passText = ""; showExportDialog = false
                    if (c.isNotEmpty()) onExportBackup(c)
                }) { Text("Export") }
            },
            dismissButton = { TextButton(onClick = { showExportDialog = false; passText = "" }) { Text("Cancel") } },
        )
    }
    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false; passText = "" },
            containerColor = PaisaPilotColors.Surface,
            title = { Text("Restore Encrypted Backup") },
            text = { OutlinedTextField(passText, { passText = it }, label = { Text("Backup passphrase") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val c = passText.toCharArray(); passText = ""; showRestoreDialog = false
                    if (c.isNotEmpty()) onRestoreBackup(c)
                }) { Text("Select File") }
            },
            dismissButton = { TextButton(onClick = { showRestoreDialog = false; passText = "" }) { Text("Cancel") } },
        )
    }
    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            containerColor = PaisaPilotColors.Surface,
            title = { Text("Confirm Wipe All Data") },
            text = { Text("Permanently deletes the encrypted database, Keystore key, and preferences.") },
            confirmButton = { TextButton(onClick = { showWipeConfirm = false; onWipeAllData() }) { Text("Wipe", color = PaisaPilotColors.AccentCoral) } },
            dismissButton = { TextButton(onClick = { showWipeConfirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun V2MetricCard(title: String, paise: Long, accent: Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.Surface),
        border = BorderStroke(1.dp, PaisaPilotColors.CardBorder),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Text(UiFormatters.formatInr(paise), style = MaterialTheme.typography.headlineSmall, color = accent)
        }
    }
}

/** Button/card-based Category -> Sub-category -> Specific Liability picker (Q6a, Q13). */
@Composable
private fun CardCategorizeDialog(
    tx: Transaction,
    categories: List<UserCategoryEntity>,
    activeLiabilities: List<Liability>,
    onDismiss: () -> Unit,
    onConfirm: (String, String?, String?) -> Unit,
) {
    var step by remember { mutableIntStateOf(1) }
    var pickedTop by remember { mutableStateOf<UserCategoryEntity?>(null) }
    var pickedSub by remember { mutableStateOf<UserCategoryEntity?>(null) }

    val topCats = remember(categories) { categories.filter { it.parentId == null } }
    val subCats = remember(categories, pickedTop) { categories.filter { it.parentId == pickedTop?.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaisaPilotColors.Surface,
        title = {
            Text("Categorise ${UiFormatters.formatInr(tx.amountPaise)} · Step $step")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tx.merchant ?: "Transaction", style = MaterialTheme.typography.bodySmall)
                when (step) {
                    1 -> topCats.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { cat ->
                                OutlinedButton(
                                    onClick = {
                                        pickedTop = cat
                                        val hasSubs = categories.any { it.parentId == cat.id }
                                        if (hasSubs) step = 2 else onConfirm(cat.name.uppercase(), null, null)
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) { Text(cat.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    2 -> subCats.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { sub ->
                                OutlinedButton(
                                    onClick = {
                                        pickedSub = sub
                                        if (pickedTop?.topGroup == "DEBT" && activeLiabilities.isNotEmpty()) {
                                            step = 3
                                        } else {
                                            onConfirm("${pickedTop?.topGroup}:${sub.name}", sub.id, null)
                                        }
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) { Text(sub.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    3 -> activeLiabilities.forEach { liab ->
                        OutlinedButton(
                            onClick = { onConfirm("DEBT:${pickedSub?.name ?: liab.name}", pickedSub?.id, liab.id) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(liab.name) }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (step > 1) step-- else onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (step > 1) "Back" else "Cancel")
            }
        },
        confirmButton = {},
    )
}

