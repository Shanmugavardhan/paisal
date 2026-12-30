package com.paisapilot.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import java.time.Instant
import java.time.ZoneId

/**
 * 5-tab Compose shell using opaque route IDs only (`05-PART-IV-UI-AND-WORKFLOWS.md`).
 * Milestone 3A renders Onboarding, Dashboard, and Accounts; Milestone 3B fills in Plan, Activity, and Forecast/Settings.
 */
@Composable
fun PaisaPilotApp(
    state: PaisaPilotUiState,
    onCompleteOnboarding: (String, ZoneId, String, com.paisapilot.domain.AccountType, Long, Instant) -> Unit,
    onCreateAccount: (String, com.paisapilot.domain.AccountType, Long, Long?, String?) -> Unit,
    onConfirmBalance: (String, Long) -> Unit,
    onArchiveAccount: (String) -> Unit,
    onDismissFeedback: () -> Unit,
    planContent: @Composable () -> Unit = { Box(Modifier.fillMaxSize().padding(16.dp)) { Text("Plan (coming in 3B)") } },
    activityContent: @Composable () -> Unit = { Box(Modifier.fillMaxSize().padding(16.dp)) { Text("Activity (coming in 3B)") } },
    forecastContent: @Composable () -> Unit = { Box(Modifier.fillMaxSize().padding(16.dp)) { Text("Forecast & Settings (coming in 3B)") } },
) {
    if (state.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (state.needsOnboarding) {
        OnboardingScreen(
            inlineError = state.inlineError,
            onComplete = onCompleteOnboarding,
        )
        return
    }

    var selectedTab by remember { mutableStateOf(MainTab.DASHBOARD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.inlineError, state.inlineNotice) {
        val msg = state.inlineError ?: state.inlineNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onDismissFeedback()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        MainTab.DASHBOARD -> Icons.Filled.Home
                        MainTab.ACCOUNTS -> Icons.Filled.AccountBalanceWallet
                        MainTab.PLAN -> Icons.Filled.DateRange
                        MainTab.ACTIVITY -> Icons.AutoMirrored.Filled.List
                        MainTab.FORECAST -> Icons.Filled.Settings
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (selectedTab) {
                MainTab.DASHBOARD -> DashboardScreen(state)
                MainTab.ACCOUNTS -> AccountsScreen(
                    state = state,
                    onCreateAccount = onCreateAccount,
                    onConfirmBalance = onConfirmBalance,
                    onArchiveAccount = onArchiveAccount,
                )
                MainTab.PLAN -> planContent()
                MainTab.ACTIVITY -> activityContent()
                MainTab.FORECAST -> forecastContent()
            }
        }
    }
}

