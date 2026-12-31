package com.paisapilot.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * PaisaPilot Eye-Comfort Dark Fintech Theme (Q1):
 * Low-glare warm charcoal base, calm elevated surfaces, soft off-white ink,
 * and muted pastel accent/status colors designed for clutter-free readability.
 */
object PaisaPilotColors {
    val Background = Color(0xFF121417)
    val Surface = Color(0xFF181C21)
    val SurfaceVariant = Color(0xFF20252C)
    val CardBorder = Color(0xFF2B313A)

    val TextPrimary = Color(0xFFE6E8EC)
    val TextSecondary = Color(0xFF9AA3AF)

    val AccentMint = Color(0xFF6ED3A5)       // Savings / Paid / Positive
    val AccentBlue = Color(0xFF7CB4F5)       // Investments / Info
    val AccentAmber = Color(0xFFF0B96B)      // Warning / Secondary Debt
    val AccentCoral = Color(0xFFEC7A76)      // Overdue / Primary Debt Alert
    val AccentLavender = Color(0xFFB39DF3)   // BNPL / Transfers

    /** Curated muted eye-comfort palette for user-picked liability strips (Q18). */
    val LiabilityPalette: List<Color> = listOf(
        Color(0xFF7CB4F5), // Soft Blue
        Color(0xFF6ED3A5), // Soft Mint
        Color(0xFFF0B96B), // Warm Amber
        Color(0xFFEC7A76), // Muted Coral
        Color(0xFFB39DF3), // Soft Lavender
        Color(0xFF6CC5D1), // Calm Teal
        Color(0xFFE89BB8), // Dusty Rose
        Color(0xFFA7C97B), // Sage Green
    )

    val LiabilityPaletteHex: List<Long> = listOf(
        0xFF7CB4F5L,
        0xFF6ED3A5L,
        0xFFF0B96BL,
        0xFFEC7A76L,
        0xFFB39DF3L,
        0xFF6CC5D1L,
        0xFFE89BB8L,
        0xFFA7C97BL,
    )
}

private val EyeComfortDarkScheme = darkColorScheme(
    primary = PaisaPilotColors.AccentMint,
    onPrimary = Color(0xFF0E1B15),
    primaryContainer = Color(0xFF1F382D),
    onPrimaryContainer = Color(0xFFBDEBD5),
    secondary = PaisaPilotColors.AccentBlue,
    onSecondary = Color(0xFF0E1824),
    secondaryContainer = Color(0xFF1E2C3E),
    onSecondaryContainer = Color(0xFFCDE2FA),
    tertiary = PaisaPilotColors.AccentAmber,
    onTertiary = Color(0xFF231A0B),
    background = PaisaPilotColors.Background,
    onBackground = PaisaPilotColors.TextPrimary,
    surface = PaisaPilotColors.Surface,
    onSurface = PaisaPilotColors.TextPrimary,
    surfaceVariant = PaisaPilotColors.SurfaceVariant,
    onSurfaceVariant = PaisaPilotColors.TextSecondary,
    outline = PaisaPilotColors.CardBorder,
    error = PaisaPilotColors.AccentCoral,
    onError = Color(0xFF2A1010),
)

private val PaisaPilotTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, color = PaisaPilotColors.TextPrimary),
    headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = PaisaPilotColors.TextPrimary),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = PaisaPilotColors.TextPrimary),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = PaisaPilotColors.TextPrimary),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = PaisaPilotColors.TextPrimary),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = PaisaPilotColors.TextSecondary),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = PaisaPilotColors.TextPrimary),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = PaisaPilotColors.TextSecondary),
)

@Composable
fun PaisaPilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EyeComfortDarkScheme,
        typography = PaisaPilotTypography,
        content = content,
    )
}

