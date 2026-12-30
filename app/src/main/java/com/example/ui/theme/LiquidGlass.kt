package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/**
 * Captured layer containing the ambient backdrop + scrollable content behind floating
 * chrome (top bar, bottom nav bar, navigation rail, and in-window overlays).
 * Never wrap the consuming glass element inside this layer (prevents self-capture).
 */
val LocalLiquidBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * Captured layer containing ONLY the ambient theme backdrop behind screen content.
 * Combined with a screen's own list LayerBackdrop so a screen-level floating CTA button
 * refracts both background glow and scrolling cards without self-capture.
 */
val LocalLiquidBgBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * Safe insets around the floating top bar / bottom navigation bar / rail so scrollable
 * lists reserve resting clearance while still gliding underneath the glass chrome.
 */
val LocalScaffoldContentPadding = staticCompositionLocalOf { PaddingValues(0.dp) }

/**
 * AGSL RuntimeShader lens refraction requires Android 13 (API 33 / TIRAMISU).
 * Below API 33, liquid glass surfaces fall back to clean plain translucency.
 */
fun isLiquidRefractionSupported(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Translucent tint used over the refracted glass surface (or as plain translucency
 * when refraction is unavailable). Calibrated so foreground text remains legible
 * in both light and dark themes.
 */
fun liquidChromeTint(
    isDark: Boolean,
    refracting: Boolean = isLiquidRefractionSupported(),
    alphaDark: Float = if (refracting) 0.54f else 0.80f,
    alphaLight: Float = if (refracting) 0.70f else 0.88f
): Color = if (isDark) {
    Color(0xFF0A1624).copy(alpha = alphaDark)
} else {
    Color(0xFFF6FAFF).copy(alpha = alphaLight)
}

@Composable
fun forgeLiquidDialogContainerColor(defaultColor: Color): Color {
    if (!LocalGlassTheme.current) return defaultColor
    val isDark = LocalIsDarkTheme.current
    return if (isDark) {
        Color(0xFF0E1D2F).copy(alpha = 0.88f)
    } else {
        Color(0xFFF8FBFF).copy(alpha = 0.92f)
    }
}

fun liquidEdgeBorderColor(isDark: Boolean, alphaDark: Float = 0.24f, alphaLight: Float = 0.76f): Color =
    if (isDark) {
        Color.White.copy(alpha = alphaDark)
    } else {
        Color.White.copy(alpha = alphaLight)
    }

/**
 * Applies liquid glass backed by io.github.kyant0:backdrop on Android 13+ when a
 * same-window [backdrop] is provided and [enabled] is true. Falls back to plain
 * translucency (tint + subtle border, no blur or shader) on Android 12 and below
 * or when no same-window backdrop is available (e.g. separate Dialog windows).
 */
fun Modifier.forgeLiquidGlass(
    shape: Shape,
    backdrop: Backdrop?,
    enabled: Boolean,
    isDark: Boolean,
    tintColor: Color,
    borderColor: Color = liquidEdgeBorderColor(isDark),
    blurRadius: Dp = 14.dp,
    refractionHeight: Dp = 10.dp,
    refractionAmount: Dp = 18.dp,
    highlightAlpha: Float = if (isDark) 0.42f else 0.65f,
    includeShadow: Boolean = true
): Modifier {
    if (!enabled) return this
    return if (isLiquidRefractionSupported() && backdrop != null) {
        // backdrop 1.0.6 lens() and Highlight.Default require CornerBasedShape (or RoundedRectangularShape);
        // passing RectangleShape throws UnsupportedOperationException at draw time.
        val supportsLensShape = shape is CornerBasedShape
        this.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(radius = blurRadius.toPx())
                if (supportsLensShape) {
                    lens(
                        refractionHeight = refractionHeight.toPx(),
                        refractionAmount = refractionAmount.toPx(),
                        depthEffect = true
                    )
                }
            },
            highlight = {
                if (supportsLensShape) {
                    Highlight.Default.copy(alpha = highlightAlpha)
                } else {
                    Highlight.Plain.copy(alpha = highlightAlpha)
                }
            },
            shadow = {
                if (includeShadow) Shadow.Default else null
            },
            onDrawSurface = {
                drawRect(color = tintColor)
            }
        )
    } else {
        this
            .clip(shape)
            .background(color = tintColor, shape = shape)
            .border(width = 1.dp, color = borderColor, shape = shape)
    }
}
