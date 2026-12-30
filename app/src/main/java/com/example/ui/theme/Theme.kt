package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val LocalUiScale = staticCompositionLocalOf { 1.0f }
val LocalMarqueeSpeedDpPerSec = staticCompositionLocalOf { 30 }
val LocalDetailedPopups = staticCompositionLocalOf { false }
val LocalGlassTheme = staticCompositionLocalOf { false }
val LocalIsDarkTheme = staticCompositionLocalOf { true }
/**
 * Reads whether the enclosing scrollable list is currently scrolling.
 * Stored as a lambda inside staticCompositionLocalOf so flipping scroll state
 * never triggers recomposition of the entire LazyColumn subtree.
 */
val LocalListScrollingProvider = staticCompositionLocalOf<() -> Boolean> { { false } }

/**
 * LocalDensity.density already scales every dp globally when UI Element Size changes,
 * so scaledDp returns [base] directly without double-multiplying.
 */
@Composable
fun scaledDp(base: Dp): Dp = base

private val DarkColorScheme = darkColorScheme(
    primary = ElectricTeal,
    onPrimary = Color(0xFF002019),
    primaryContainer = TealContainerDark,
    onPrimaryContainer = OnTealContainerDark,
    secondary = CyanAccent,
    onSecondary = Color(0xFF001E2E),
    secondaryContainer = CyanContainerDark,
    onSecondaryContainer = OnCyanContainerDark,
    tertiary = AmberWarn,
    onTertiary = Color(0xFF2B1700),
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = OnAmberContainerDark,
    error = CrimsonDanger,
    onError = Color(0xFFFFFFFF),
    errorContainer = CrimsonContainerDark,
    onErrorContainer = OnCrimsonContainerDark,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = SlateSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    outline = SlateOutline,
    outlineVariant = Color(0xFF1F2E3D)
)

private val LightColorScheme = lightColorScheme(
    primary = TealLight,
    onPrimary = Color.White,
    primaryContainer = TealContainerLight,
    onPrimaryContainer = OnTealContainerLight,
    secondary = CyanLight,
    onSecondary = Color.White,
    secondaryContainer = CyanContainerLight,
    onSecondaryContainer = OnCyanContainerLight,
    tertiary = AmberLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = OnAmberContainerLight,
    error = CrimsonLight,
    onError = Color.White,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = OnCrimsonContainerLight,
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E8F0)
)

private val GlassDarkColorScheme = DarkColorScheme.copy(
    primary = Color(0xFF38F2D6),
    primaryContainer = Color(0xFF0D4D4A),
    onPrimaryContainer = Color(0xFFB5FFF2),
    secondary = Color(0xFF60D5FF),
    secondaryContainer = Color(0xFF124468),
    background = Color(0xFF060E18),
    surface = Color(0xFF122031),
    surfaceVariant = Color(0xFF192A3E),
    surfaceContainerLowest = Color(0xFF0D1927),
    surfaceContainerLow = Color(0xFF101D2D),
    surfaceContainer = Color(0xFF122031),
    surfaceContainerHigh = Color(0xFF17273B),
    surfaceContainerHighest = Color(0xFF1C2F46),
    outline = Color(0xFF2D435C),
    outlineVariant = Color(0xFF1E3044)
)

private val GlassLightColorScheme = LightColorScheme.copy(
    primary = Color(0xFF007AFF),
    primaryContainer = Color(0xFFD6EAFF),
    onPrimaryContainer = Color(0xFF002B5B),
    secondary = Color(0xFF0A84FF),
    secondaryContainer = Color(0xFFE0F2FE),
    background = Color(0xFFE9F2FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF1F6FC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7FAFE),
    surfaceContainer = Color(0xFFF3F7FC),
    surfaceContainerHigh = Color(0xFFEDF3FA),
    surfaceContainerHighest = Color(0xFFE6EEF7),
    outline = Color(0xFFC6D4E4),
    outlineVariant = Color(0xFFDCE5F0)
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val GlassAppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

/**
 * Scrolling cards stay opaque even when Liquid Glass Chrome is enabled; glass refraction
 * is reserved exclusively for top bar, bottom navigation/rail, dialogs, and main CTA.
 */
@Composable
fun forgeCardContainerColor(
    defaultColor: Color = MaterialTheme.colorScheme.surface,
    highlighted: Boolean = false
): Color {
    if (!highlighted) return defaultColor
    return MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (LocalIsDarkTheme.current) 0.28f else 0.45f)
}

@Composable
fun forgeCardColors(
    defaultContainerColor: Color = MaterialTheme.colorScheme.surface,
    highlighted: Boolean = false
): CardColors {
    val container = forgeCardContainerColor(defaultContainerColor, highlighted)
    return CardDefaults.cardColors(containerColor = container)
}

@Composable
fun forgeCardBorder(
    defaultBorder: BorderStroke = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    highlighted: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary
): BorderStroke {
    if (!highlighted) return defaultBorder
    return BorderStroke(
        width = 1.4.dp,
        color = accentColor.copy(alpha = if (LocalIsDarkTheme.current) 0.72f else 0.65f)
    )
}

@Composable
fun forgeGlassChromeColor(alphaDark: Float = 0.78f, alphaLight: Float = 0.86f): Color {
    if (!LocalGlassTheme.current) return MaterialTheme.colorScheme.surface
    return liquidChromeTint(
        isDark = LocalIsDarkTheme.current,
        alphaDark = alphaDark,
        alphaLight = alphaLight
    )
}

@Composable
fun ForgeGlassBackdrop(
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        modifier.fillMaxSize().blur(44.dp)
    } else {
        modifier.fillMaxSize()
    }

    Canvas(modifier = blurModifier) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                colors = if (dark) {
                    listOf(Color(0xFF050B14), Color(0xFF081423), Color(0xFF060E18))
                } else {
                    listOf(Color(0xFFDCEBFB), Color(0xFFEAF3FC), Color(0xFFDDE7F5))
                }
            )
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = if (dark) {
                    listOf(Color(0xFF00E5B8).copy(alpha = 0.24f), Color.Transparent)
                } else {
                    listOf(Color(0xFF38BDF8).copy(alpha = 0.34f), Color.Transparent)
                },
                center = Offset(w * 0.16f, h * 0.14f),
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.16f, h * 0.14f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = if (dark) {
                    listOf(Color(0xFF2563EB).copy(alpha = 0.26f), Color.Transparent)
                } else {
                    listOf(Color(0xFF818CF8).copy(alpha = 0.24f), Color.Transparent)
                },
                center = Offset(w * 0.88f, h * 0.42f),
                radius = w * 0.68f
            ),
            radius = w * 0.68f,
            center = Offset(w * 0.88f, h * 0.42f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = if (dark) {
                    listOf(Color(0xFF0EA5E9).copy(alpha = 0.20f), Color.Transparent)
                } else {
                    listOf(Color(0xFF2DD4BF).copy(alpha = 0.24f), Color.Transparent)
                },
                center = Offset(w * 0.30f, h * 0.86f),
                radius = w * 0.76f
            ),
            radius = w * 0.76f,
            center = Offset(w * 0.30f, h * 0.86f)
        )
    }
}

@Composable
fun USBForgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    glassThemeEnabled: Boolean = false,
    uiElementScale: Float = 1.0f,
    fontScaleMultiplier: Float = 1.0f,
    marqueeSpeedDpPerSec: Int = 30,
    detailedPopupsEnabled: Boolean = false,
    content: @Composable () -> Unit
) {
    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        glassThemeEnabled -> if (darkTheme) GlassDarkColorScheme else GlassLightColorScheme
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val colorScheme = if (glassThemeEnabled && dynamicColor) {
        baseScheme.copy(
            background = if (darkTheme) Color(0xFF060E18) else Color(0xFFE9F2FA)
        )
    } else {
        baseScheme
    }

    val effectiveUiScale = uiElementScale.coerceIn(0.82f, 1.32f)
    val effectiveFontScale = fontScaleMultiplier.coerceIn(0.50f, 1.75f)
    val currentDensity = LocalDensity.current
    // Divide fontScale by effectiveUiScale so sp text scaling (50%-175%) and dp element scaling act independently.
    val customDensity = Density(
        density = currentDensity.density * effectiveUiScale,
        fontScale = ((currentDensity.fontScale * effectiveFontScale) / effectiveUiScale).coerceIn(0.30f, 3.2f)
    )

    CompositionLocalProvider(
        LocalDensity provides customDensity,
        LocalUiScale provides effectiveUiScale,
        LocalMarqueeSpeedDpPerSec provides marqueeSpeedDpPerSec.coerceIn(0, 90),
        LocalDetailedPopups provides detailedPopupsEnabled,
        LocalGlassTheme provides glassThemeEnabled,
        LocalIsDarkTheme provides darkTheme
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = if (glassThemeEnabled) GlassAppShapes else AppShapes,
            content = content
        )
    }
}
