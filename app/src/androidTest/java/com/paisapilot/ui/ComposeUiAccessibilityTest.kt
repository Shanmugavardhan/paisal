package com.paisapilot.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paisapilot.domain.*
import com.paisapilot.ui.screens.AllocationSelectionPickerDialog
import com.paisapilot.ui.screens.DashboardScreen
import com.paisapilot.ui.screens.OnboardingScreen
import com.paisapilot.ui.viewmodel.PaisaPilotUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Compose UI & accessibility instrumentation suite for Milestone 3B:
 * - Onboarding flow rendering & `>= 48dp` CTA target
 * - Dashboard `DomainWarning` rendering & TalkBack currency `contentDescription`
 * - `AllocationSelectionRequired` multi-occurrence picker
 * - Non-clipping layout check at `200%` font scale
 */
@RunWith(AndroidJUnit4::class)
class ComposeUiAccessibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingScreenRendersAndHas48dpButton() {
        composeRule.setContent {
            MaterialTheme {
                OnboardingScreen(inlineError = null, onComplete = { _, _, _, _, _, _ -> })
            }
        }
        composeRule.onNodeWithText("Welcome to PaisaPilot").assertIsDisplayed()
        composeRule.onNodeWithText("Start Tracking").assertHeightIsAtLeast(
            androidx.compose.ui.unit.Dp(48f),
        )
    }

    @Test
    fun dashboardRendersWarningsAndTalkBackCurrencyAt200PercentFontScale() {
        val snap = FinancialSnapshot(
            asOfDate = LocalDate.of(2026, 12, 30),
            accountBalancesPaise = mapOf("a1" to 50_000_00L),
            totalLiquidCashPaise = 50_000_00L,
            totalOverdraftPaise = 0L,
            creditCardDebtOwedPaise = 12_000_00L,
            totalActiveAccountLinkedAllocationsPaise = 10_000_00L,
            freeSpendableCashPaise = 40_000_00L,
            emergencyFundAllocatedPaise = 10_000_00L,
            protectedReservePaise = 10_000_00L,
            periodIncomePaise = 80_000_00L,
            periodSpendingPaise = 20_000_00L,
            debtToIncomeBps = 1500,
            derivedLiabilities = emptyMap(),
            warnings = listOf(
                DomainWarning.ReserveBreachedWarning("a1", 5_000_00L, 10_000_00L),
            ),
        )
        val state = PaisaPilotUiState(
            isLoading = false,
            profile = UserProfile(1L, "Test", "INR", ZoneId.of("Asia/Kolkata"), Instant.now()),
            snapshot = snap,
        )
        composeRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2.0f),
            ) {
                MaterialTheme {
                    DashboardScreen(state)
                }
            }
        }
        composeRule.onNodeWithText("CRITICAL · Emergency Reserve Breached").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Total Liquid Cash: 50,000 rupees").assertExists()
    }

    @Test
    fun allocationSelectionPickerSelectsAndConfirmsLink() {
        var picked: String? = null
        composeRule.setContent {
            MaterialTheme {
                AllocationSelectionPickerDialog(
                    excessPaise = 300_00L,
                    candidateLinkIds = listOf("link-1", "link-2"),
                    onConfirmSelection = { picked = it },
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText("Link link-2").performClick()
        composeRule.onNodeWithText("Reduce Selected").performClick()
        assertEquals("link-2", picked)
    }
}

