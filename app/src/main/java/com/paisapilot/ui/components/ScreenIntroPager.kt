package com.paisapilot.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.paisapilot.ui.theme.PaisaPilotColors
import kotlinx.coroutines.launch

data class IntroSlide(
    val title: String,
    val body: String,
    val badge: String,
)

/**
 * Reusable swipeable per-screen intro card deck (Q2: "For each screen there should be swipeable intro cards").
 * Skippable and replayable from Settings.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenIntroPager(
    slides: List<IntroSlide>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (slides.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PaisaPilotColors.SurfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
                val slide = slides[page]
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = slide.badge.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = PaisaPilotColors.AccentMint,
                    )
                    Text(text = slide.title, style = MaterialTheme.typography.titleMedium)
                    Text(text = slide.body, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(slides.size) { idx ->
                        val active = pagerState.currentPage == idx
                        Box(
                            modifier = Modifier
                                .size(if (active) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (active) PaisaPilotColors.AccentMint else PaisaPilotColors.CardBorder),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 40.dp)) {
                        Text("Skip", color = PaisaPilotColors.TextSecondary)
                    }
                    TextButton(
                        onClick = {
                            if (pagerState.currentPage < slides.lastIndex) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            } else {
                                onDismiss()
                            }
                        },
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text(if (pagerState.currentPage < slides.lastIndex) "Next" else "Got it")
                    }
                }
            }
        }
    }
}

object ScreenIntros {
    val dashboard = listOf(
        IntroSlide("Quick Guide · 1/3", "Balance Savings & Debts", "See your liquid cash alongside Primary and Secondary debts in one calm glance."),
        IntroSlide("Quick Guide · 2/3", "Primary Debt Focus", "Mark one or more debts as Primary. When a Primary debt clears, Dashboard asks you to pick the next one."),
        IntroSlide("Quick Guide · 3/3", "Uncategorised Prompts", "New transactions waiting for a category appear right at the top—tap a card to sort them fast."),
    )
    val accounts = listOf(
        IntroSlide("Quick Guide · 1/2", "Categorised vs. Pending", "Switch between Categorised transactions and Pending Liabilities with live counts."),
        IntroSlide("Quick Guide · 2/2", "Real Payments Only", "Pending liabilities are never manually ticked paid—they clear only when a categorised transaction links to them."),
    )
    val calendar = listOf(
        IntroSlide("Quick Guide · 1/2", "Year Timeline = Truth Check", "Every loan or EMI appears as a color-coded strip across Jan–Dec so you see exactly how many months remain."),
        IntroSlide("Quick Guide · 2/2", "Tap Any Month", "Switch between the Day Grid with due-date dots and the grouped Month Summary list."),
    )
    val graphs = listOf(
        IntroSlide("Quick Guide · 1/2", "See Your Payoff Arc", "Track remaining debt dropping month-by-month alongside cash allocation across Debts, Savings, Investments, and Expenses."),
        IntroSlide("Quick Guide · 2/2", "Savings & Investments Growth", "Every transaction you tag as Savings or Investments updates your growth curve automatically."),
    )
    val settings = listOf(
        IntroSlide("Quick Guide · 1/2", "Manage Categories", "Add, edit, or safely replace custom categories and sub-categories anytime."),
        IntroSlide("Quick Guide · 2/2", "Local-Only Security", "Zero internet permission. Protect with App Lock, FLAG_SECURE, and encrypted SAF backups."),
    )
}

