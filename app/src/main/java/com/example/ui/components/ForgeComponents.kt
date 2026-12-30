package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.LocalGlassTheme
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLiquidBackdrop
import com.example.ui.theme.LocalListScrollingProvider
import com.example.ui.theme.LocalMarqueeSpeedDpPerSec
import com.example.ui.theme.forgeCardBorder
import com.example.ui.theme.forgeCardColors
import com.example.ui.theme.forgeLiquidDialogContainerColor
import com.example.ui.theme.forgeLiquidGlass
import com.example.ui.theme.isLiquidRefractionSupported
import com.example.ui.theme.liquidChromeTint
import com.example.ui.theme.scaledDp
import com.example.usb.UsbDeviceInfo
import kotlinx.coroutines.launch

@Composable
fun AutoMarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    overrideSpeedDpPerSec: Int? = null
) {
    val speedDp = (overrideSpeedDpPerSec ?: LocalMarqueeSpeedDpPerSec.current).coerceIn(0, 90)
    val isScrollingProvider = LocalListScrollingProvider.current
    val isScrolling by remember(isScrollingProvider) {
        derivedStateOf { isScrollingProvider() }
    }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    var isOverflowing by remember(text, style, fontFamily, fontWeight, containerWidthPx) {
        mutableStateOf(false)
    }

    val attachMarquee = speedDp > 0 && isOverflowing && !isScrolling
    val measuredModifier = modifier.onSizeChanged { size ->
        if (size.width > 0 && size.width != containerWidthPx) {
            containerWidthPx = size.width
        }
    }

    if (attachMarquee) {
        Text(
            text = text,
            style = style,
            color = color,
            fontFamily = fontFamily,
            fontWeight = fontWeight,
            textAlign = textAlign,
            maxLines = 1,
            softWrap = false,
            modifier = measuredModifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                animationMode = MarqueeAnimationMode.Immediately,
                repeatDelayMillis = 1500,
                initialDelayMillis = 900,
                velocity = speedDp.dp
            )
        )
    } else {
        Text(
            text = text,
            style = style,
            color = color,
            fontFamily = fontFamily,
            fontWeight = fontWeight,
            textAlign = textAlign,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!isOverflowing && (result.hasVisualOverflow || result.didOverflowWidth)) {
                    isOverflowing = true
                }
            },
            modifier = measuredModifier
        )
    }
}

@Composable
fun StatusBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun HeroBannerCard(
    title: String,
    subtitle: String,
    badgeText: String,
    badgeActive: Boolean,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {}
) {
    val gradient = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.surface
        )
    )
    Card(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .padding(14.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(scaledDp(38.dp))
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(scaledDp(20.dp))
                            )
                        }
                        Spacer(Modifier.width(scaledDp(10.dp)))
                        Column(modifier = Modifier.weight(1f)) {
                            AutoMarqueeText(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            AutoMarqueeText(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusBadge(
                        label = badgeText,
                        containerColor = if (badgeActive) {
                            EmeraldOk.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        contentColor = if (badgeActive) {
                            EmeraldOk
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        icon = if (badgeActive) Icons.Rounded.CheckCircle else Icons.Rounded.Lock
                    )
                }
                content()
            }
        }
    }
}

@Composable
fun UsbDeviceSummaryRow(
    device: UsbDeviceInfo,
    selected: Boolean,
    onSelect: () -> Unit,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val border = forgeCardBorder(
        defaultBorder = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        highlighted = selected
    )
    Card(
        onClick = onSelect,
        shape = MaterialTheme.shapes.medium,
        border = border,
        colors = forgeCardColors(
            defaultContainerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
            } else {
                MaterialTheme.colorScheme.surface
            },
            highlighted = selected
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("usb_device_card_${device.deviceId}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (device.isMassStorage) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Usb,
                            contentDescription = "USB Device",
                            tint = if (device.isMassStorage) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        AutoMarqueeText(
                            text = device.productName,
                            style = MaterialTheme.typography.titleMedium
                        )
                        AutoMarqueeText(
                            text = "${device.manufacturerName} • VID:PID ${device.vidPidHex}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                StatusBadge(
                    label = if (device.hasPermission) "Authorized" else "Locked",
                    containerColor = if (device.hasPermission) {
                        EmeraldOk.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    contentColor = if (device.hasPermission) {
                        EmeraldOk
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${device.classLabel} • ${device.interfaces.size} interface(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!device.hasPermission) {
                    OutlinedButton(
                        onClick = onRequestPermission,
                        modifier = Modifier.testTag("grant_usb_btn_${device.deviceId}")
                    ) {
                        Text("Grant USB", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun ConfirmDestructiveDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = forgeLiquidDialogContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh),
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = "Destructive Action Warning",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_destructive_button")
            ) {
                Text(confirmLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_destructive_button")
            ) {
                Text("Cancel")
            }
        }
    )
}

data class AppStatusNotification(
    val title: String,
    val message: String,
    val isSuccess: Boolean
)

@Composable
fun StatusNotificationPopup(
    notification: AppStatusNotification,
    onDismiss: () -> Unit
) {
    val accent = if (notification.isSuccess) EmeraldOk else MaterialTheme.colorScheme.error
    val isGlass = LocalGlassTheme.current
    val isDark = LocalIsDarkTheme.current
    val backdrop = LocalLiquidBackdrop.current
    val refracting = isGlass && isLiquidRefractionSupported() && backdrop != null
    val popupShape = MaterialTheme.shapes.extraLarge
    val glassTint = liquidChromeTint(
        isDark = isDark,
        refracting = refracting,
        alphaDark = if (refracting) 0.72f else 0.90f,
        alphaLight = if (refracting) 0.82f else 0.94f
    )

    BackHandler(onBack = onDismiss)

    // Rendered as an in-window overlay so io.github.kyant0:backdrop can sample the live
    // Activity window behind the popup with true same-window coordinates.
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (isDark) 0.44f else 0.30f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(20.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        val cardModifier = Modifier
            .fillMaxWidth(0.92f)
            .widthIn(min = 280.dp, max = 420.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .let { base ->
                if (isGlass) {
                    base.forgeLiquidGlass(
                        shape = popupShape,
                        backdrop = backdrop,
                        enabled = true,
                        isDark = isDark,
                        tintColor = glassTint,
                        borderColor = accent.copy(alpha = 0.55f),
                        blurRadius = 18.dp,
                        refractionHeight = 14.dp,
                        refractionAmount = 24.dp,
                        includeShadow = true
                    )
                } else {
                    base
                }
            }
            .testTag("status_notification_popup")

        Surface(
            shape = popupShape,
            color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
            tonalElevation = if (isGlass) 0.dp else 8.dp,
            border = if (isGlass) null else BorderStroke(1.2.dp, accent.copy(alpha = 0.45f)),
            modifier = cardModifier
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)
            ) {
                AnimatedStatusGlyph(
                    isSuccess = notification.isSuccess,
                    accent = accent
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = notification.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = notification.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (notification.message.length < 110 && !notification.message.contains('\n')) {
                            TextAlign.Center
                        } else {
                            TextAlign.Start
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (notification.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        contentColor = if (notification.isSuccess) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("status_popup_ok_btn")
                ) {
                    Text("OK", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AnimatedStatusGlyph(
    isSuccess: Boolean,
    accent: Color
) {
    val badgeScale = remember(isSuccess) { Animatable(0.35f) }
    val drawProgress = remember(isSuccess) { Animatable(0f) }
    val wobbleX = remember(isSuccess) { Animatable(0f) }

    LaunchedEffect(isSuccess) {
        badgeScale.snapTo(0.35f)
        drawProgress.snapTo(0f)
        wobbleX.snapTo(0f)
        launch {
            badgeScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            drawProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing)
            )
        }
        if (!isSuccess) {
            launch {
                val offsets = listOf(-8f, 8f, -5f, 5f, -2f, 0f)
                for (target in offsets) {
                    wobbleX.animateTo(target, tween(durationMillis = 55))
                }
            }
        }
    }

    Canvas(
        modifier = Modifier
            .size(72.dp)
            .graphicsLayer {
                scaleX = badgeScale.value
                scaleY = badgeScale.value
                translationX = wobbleX.value
            }
    ) {
        val w = size.width
        val h = size.height
        val radius = size.minDimension / 2f

        // Soft outer halo + crisp inner badge
        drawCircle(
            color = accent.copy(alpha = 0.14f),
            radius = radius
        )
        drawCircle(
            color = accent.copy(alpha = 0.22f),
            radius = radius * 0.80f
        )
        drawCircle(
            color = accent,
            radius = radius * 0.80f,
            style = Stroke(width = 2.5.dp.toPx())
        )

        val p = drawProgress.value
        val strokeW = 4.2.dp.toPx()

        if (isSuccess) {
            // 2-segment progressive checkmark
            val start = Offset(w * 0.28f, h * 0.52f)
            val corner = Offset(w * 0.44f, h * 0.67f)
            val end = Offset(w * 0.72f, h * 0.35f)

            val seg1Frac = (p / 0.42f).coerceIn(0f, 1f)
            if (seg1Frac > 0f) {
                val seg1End = Offset(
                    x = start.x + (corner.x - start.x) * seg1Frac,
                    y = start.y + (corner.y - start.y) * seg1Frac
                )
                drawLine(
                    color = accent,
                    start = start,
                    end = seg1End,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
            val seg2Frac = ((p - 0.42f) / 0.58f).coerceIn(0f, 1f)
            if (seg2Frac > 0f) {
                val seg2End = Offset(
                    x = corner.x + (end.x - corner.x) * seg2Frac,
                    y = corner.y + (end.y - corner.y) * seg2Frac
                )
                drawLine(
                    color = accent,
                    start = corner,
                    end = seg2End,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
        } else {
            // Animated exclamation mark: top stem draws down, then dot pops in
            val stemTop = Offset(w * 0.50f, h * 0.27f)
            val stemBot = Offset(w * 0.50f, h * 0.55f)
            val stemFrac = (p / 0.70f).coerceIn(0f, 1f)
            if (stemFrac > 0f) {
                drawLine(
                    color = accent,
                    start = stemTop,
                    end = Offset(stemTop.x, stemTop.y + (stemBot.y - stemTop.y) * stemFrac),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
            val dotFrac = ((p - 0.68f) / 0.32f).coerceIn(0f, 1f)
            if (dotFrac > 0f) {
                drawCircle(
                    color = accent,
                    radius = (strokeW * 0.58f) * dotFrac,
                    center = Offset(w * 0.50f, h * 0.70f)
                )
            }
        }
    }
}
