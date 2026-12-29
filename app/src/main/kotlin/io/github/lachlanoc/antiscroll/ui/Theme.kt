package io.github.lachlanoc.antiscroll.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.service.R as ServiceR

/**
 * Blue (primary) means switched on or selected. Amber (tertiary) means paused or waiting, and
 * nothing else. The background matches `@color/window_background`, which shows before Compose draws.
 */
internal val AppColors = darkColorScheme(
    primary = Color(0xFF86C5D6),
    onPrimary = Color(0xFF04222B),
    primaryContainer = Color(0xFF1B4453),
    onPrimaryContainer = Color(0xFFD5EAF1),
    inversePrimary = Color(0xFF1B5468),
    secondary = Color(0xFFA9C0C9),
    onSecondary = Color(0xFF14262D),
    secondaryContainer = Color(0xFF1B4453),
    onSecondaryContainer = Color(0xFFD5EAF1),
    tertiary = Color(0xFFEEB06A),
    onTertiary = Color(0xFF3A2100),
    tertiaryContainer = Color(0xFF3B2810),
    onTertiaryContainer = Color(0xFFFBDDB8),
    background = Color(0xFF07090B),
    onBackground = Color(0xFFE3EAED),
    surface = Color(0xFF07090B),
    onSurface = Color(0xFFE3EAED),
    surfaceVariant = Color(0xFF1D262B),
    onSurfaceVariant = Color(0xFF8F9FA6),
    surfaceTint = Color(0xFF86C5D6),
    inverseSurface = Color(0xFFE3EAED),
    inverseOnSurface = Color(0xFF11161A),
    error = Color(0xFFF2A199),
    onError = Color(0xFF4A100C),
    errorContainer = Color(0xFF4F1A16),
    onErrorContainer = Color(0xFFFFDAD5),
    outline = Color(0xFF64747B),
    outlineVariant = Color(0xFF242D32),
    surfaceDim = Color(0xFF07090B),
    surfaceBright = Color(0xFF283339),
    surfaceContainerLowest = Color(0xFF040506),
    surfaceContainerLow = Color(0xFF0C1013),
    surfaceContainer = Color(0xFF11161A),
    surfaceContainerHigh = Color(0xFF171E22),
    surfaceContainerHighest = Color(0xFF1D262B),
)

/** Behind the status on Home: calmer than `primaryContainer`, which marks what is switched on. */
val StatusPanelColor = Color(0xFF122A35)

/** `primary`, a few steps darker: bars in a chart that are not the ones being looked at. */
val MutedBarColor = Color(0xFF406877)

/** For headings and large numbers. Everything else uses the phone's own font. */
@OptIn(ExperimentalTextApi::class)
private val HeadingFont = FontFamily(
    Font(
        ServiceR.font.red_hat_display,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Bold.weight)),
    ),
)

private val AppTypography = Typography().run {
    fun TextStyle.heading() = copy(fontFamily = HeadingFont, fontWeight = FontWeight.Bold)
    copy(
        displayLarge = displayLarge.heading(),
        displayMedium = displayMedium.heading(),
        displaySmall = displaySmall.heading(),
        headlineLarge = headlineLarge.heading(),
        headlineMedium = headlineMedium.heading(),
        headlineSmall = headlineSmall.heading(),
        titleLarge = titleLarge.heading(),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Dark whatever the phone's own setting is. */
@Composable
fun AntiScrollTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = AppColors, typography = AppTypography, shapes = AppShapes, content = content)
