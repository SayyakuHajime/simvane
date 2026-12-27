package dev.simvane.app.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import dev.simvane.app.ui.theme.Feel
import dev.simvane.app.ui.theme.LocalMotionPreset
import dev.simvane.app.ui.theme.SimChipMotif
import dev.simvane.app.ui.theme.SimvaneMotion
import dev.simvane.app.ui.theme.SimvanePalette
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.rememberFeel
import dev.simvane.app.ui.theme.simvaneColors
import dev.simvane.core.telco.Operator

/**
 * Sink-and-rebound spring press modifier.
 * Always apply BEFORE `.clip()`, `.background()`, `.border()`, or `.dashedRoundedBorder()`
 * so the entire control scales cleanly. Press-in settles crisply; release rebounds with `pop()`.
 * Renders a 2dp `accentInk` focus ring when keyboard/D-pad focused (WCAG 2.4.7).
 */
fun Modifier.springPressable(
    isCard: Boolean = false,
    enabled: Boolean = true,
    haptic: Feel? = Feel.TAP,
    role: Role? = Role.Button,
    focusShape: Shape = CircleShape,
    onClick: () -> Unit,
): Modifier = composed {
    val c = simvaneColors
    val motion = LocalMotionPreset.current
    val animatorScale = dev.simvane.app.ui.theme.LocalAnimatorScale.current
    val feel = rememberFeel()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val targetScale = when {
        !enabled -> 1f
        pressed -> if (isCard) SimvaneMotion.cardPressScale(motion, animatorScale) else SimvaneMotion.pressScale(motion, animatorScale)
        else -> 1f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (pressed) SimvaneMotion.settle(animatorScale) else SimvaneMotion.pop(motion, animatorScale),
        label = "springPress",
    )
    val focusRingColor = c.accentInk

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (focused) {
                val outline = focusShape.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = outline,
                    color = focusRingColor,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = {
                if (haptic != null) feel(haptic)
                onClick()
            },
        )
}

/**
 * Authentic physical SIM card silhouette: smooth rounded corners on 3 sides and a
 * crisp 45-degree chamfered corner cut on the top-right edge.
 */
@Composable
fun rememberSimCardShape(
    cornerRadius: Dp = 14.dp,
    chamferCut: Dp = 28.dp,
): Shape {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rPx = with(density) { cornerRadius.toPx() }
    val cPx = with(density) { chamferCut.toPx() }
    return remember(rPx, cPx) {
        GenericShape { size, _ ->
            buildSimCardPath(this, size.width, size.height, rPx, cPx)
        }
    }
}

private fun buildSimCardPath(
    path: Path,
    w: Float,
    h: Float,
    r: Float,
    cut: Float,
) {
    // Authentic horizontal physical SIM silhouette:
    // 3 generous rounded corners + bold 45-degree bottom-left chamfer with smooth micro-fillets
    // at both ends of the diagonal bevel (matching real molded 2FF/3FF SIM cards).
    val cr = r.coerceIn(0f, minOf(w, h) * 0.25f)
    val ch = cut.coerceIn(cr, minOf(w, h) * 0.45f)
    val bevelFillet = (ch * 0.22f).coerceIn(2f, 8f)
    val diagStep = bevelFillet * 0.7071f

    path.moveTo(cr, 0f)
    path.lineTo(w - cr, 0f)
    path.arcTo(Rect(w - 2 * cr, 0f, w, 2 * cr), 270f, 90f, false)
    path.lineTo(w, h - cr)
    path.arcTo(Rect(w - 2 * cr, h - 2 * cr, w, h), 0f, 90f, false)

    // Bottom edge into smooth-filleted bottom-left chamfer
    path.lineTo(ch + bevelFillet, h)
    path.quadraticTo(ch, h, ch - diagStep, h - diagStep)
    path.lineTo(diagStep, h - ch + diagStep)
    path.quadraticTo(0f, h - ch, 0f, h - ch - bevelFillet)

    path.lineTo(0f, cr)
    path.arcTo(Rect(0f, 0f, 2 * cr, 2 * cr), 180f, 90f, false)
    path.close()
}

/**
 * Draws a crisp inset solid perimeter tracing the exact smooth-filleted chamfered SIM card path
 * so diagonal bevel strokes never thin or clip.
 */
fun Modifier.simCardBorder(
    color: Color,
    cornerRadius: Dp = 14.dp,
    chamferCut: Dp = 28.dp,
    strokeWidth: Dp = 1.dp,
): Modifier = drawBehind {
    val strokePx = strokeWidth.toPx()
    val half = strokePx / 2f
    val r = (cornerRadius.toPx() - half).coerceAtLeast(0f)
    val cut = (chamferCut.toPx() - half).coerceAtLeast(r)
    val w = (size.width - strokePx).coerceAtLeast(1f)
    val h = (size.height - strokePx).coerceAtLeast(1f)
    val p = Path().apply {
        buildSimCardPath(this, w, h, r, cut)
        translate(Offset(half, half))
    }
    drawPath(
        path = p,
        color = color,
        style = Stroke(width = strokePx, cap = StrokeCap.Round),
    )
}

/**
 * Draws a crisp inset dashed perimeter matching the smooth-filleted bottom-left chamfered SIM silhouette.
 */
fun Modifier.dashedSimCardBorder(
    color: Color,
    cornerRadius: Dp = 14.dp,
    chamferCut: Dp = 28.dp,
    strokeWidth: Dp = 1.5.dp,
    dashLength: Dp = 6.dp,
    gapLength: Dp = 4.dp,
): Modifier = drawBehind {
    val strokePx = strokeWidth.toPx()
    val half = strokePx / 2f
    val r = (cornerRadius.toPx() - half).coerceAtLeast(0f)
    val cut = (chamferCut.toPx() - half).coerceAtLeast(r)
    val w = (size.width - strokePx).coerceAtLeast(1f)
    val h = (size.height - strokePx).coerceAtLeast(1f)
    val p = Path().apply {
        buildSimCardPath(this, w, h, r, cut)
        translate(Offset(half, half))
    }
    drawPath(
        path = p,
        color = color,
        style = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(dashLength.toPx(), gapLength.toPx()),
                0f,
            ),
        ),
    )
}

/**
 * Authentic ISO-7816 physical SIM gold contact-pad plate rendered in its own dedicated quiet zone
 * (opposite the bottom-left SIM chamfer) so zero text or quota bars ever collide with contact lines.
 */
@Composable
fun SimContactChipPlate(
    isEsimOff: Boolean,
    motif: SimChipMotif = SimChipMotif.GOLD_ISO,
    modifier: Modifier = Modifier,
) {
    if (motif == SimChipMotif.MINIMAL) return
    val c = simvaneColors
    val fillBrush = if (isEsimOff) {
        null
    } else when (motif) {
        SimChipMotif.GOLD_ISO -> if (c.isDark) {
            Brush.linearGradient(SimvanePalette.GoldDark)
        } else {
            Brush.linearGradient(SimvanePalette.GoldLight)
        }
        SimChipMotif.TITANIUM -> if (c.isDark) {
            Brush.linearGradient(SimvanePalette.TitaniumDark)
        } else {
            Brush.linearGradient(SimvanePalette.TitaniumLight)
        }
        SimChipMotif.COPPER_PCB -> if (c.isDark) {
            Brush.linearGradient(SimvanePalette.CopperDark)
        } else {
            Brush.linearGradient(SimvanePalette.CopperLight)
        }
        SimChipMotif.MINIMAL -> null
    }
    val seamColor = if (isEsimOff) {
        c.inkMuted.copy(alpha = 0.35f)
    } else when (motif) {
        SimChipMotif.GOLD_ISO -> if (c.isDark) SimvanePalette.GoldEtchDark else SimvanePalette.GoldEtchLight
        SimChipMotif.TITANIUM -> if (c.isDark) SimvanePalette.TitaniumEtchDark else SimvanePalette.TitaniumEtchLight
        SimChipMotif.COPPER_PCB -> if (c.isDark) SimvanePalette.CopperEtchDark else SimvanePalette.CopperEtchLight
        SimChipMotif.MINIMAL -> Color.Transparent
    }

    androidx.compose.foundation.Canvas(
        modifier = modifier.size(width = 86.dp, height = 60.dp),
    ) {
        val strokePx = 1.15.dp.toPx()
        val half = strokePx / 2f
        val w = size.width - strokePx
        val h = size.height - strokePx
        val outerR = if (motif == SimChipMotif.COPPER_PCB) h * 0.12f else h * 0.19f
        val stroke = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            pathEffect = if (isEsimOff) {
                PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
            } else {
                null
            },
        )

        if (fillBrush != null) {
            drawRoundRect(
                brush = fillBrush,
                topLeft = Offset(half, half),
                size = Size(w, h),
                cornerRadius = CornerRadius(outerR, outerR),
            )
        }

        // Outer rounded contact frame
        drawRoundRect(
            color = seamColor,
            topLeft = Offset(half, half),
            size = Size(w, h),
            cornerRadius = CornerRadius(outerR, outerR),
            style = stroke,
        )

        // Authentic ISO-7816 contact divisions: central die island + curved corner sweeps + 6 side pads
        val left = half
        val top = half
        val right = half + w
        val bottom = half + h
        val col1X = left + w * 0.34f
        val col2X = left + w * 0.66f
        val row1Y = top + h * 0.34f
        val row2Y = top + h * 0.66f
        val curve = h * 0.14f

        // Vertical inner walls
        drawLine(seamColor, Offset(col1X, top + curve), Offset(col1X, bottom - curve), strokePx, StrokeCap.Round)
        drawLine(seamColor, Offset(col2X, top + curve), Offset(col2X, bottom - curve), strokePx, StrokeCap.Round)

        // Curved corner sweeps matching physical SIM contact geometry
        val sweeps = Path().apply {
            moveTo(col1X, top + curve)
            quadraticTo(col1X, top, col1X - curve, top)
            moveTo(col1X, bottom - curve)
            quadraticTo(col1X, bottom, col1X - curve, bottom)
            moveTo(col2X, top + curve)
            quadraticTo(col2X, top, col2X + curve, top)
            moveTo(col2X, bottom - curve)
            quadraticTo(col2X, bottom, col2X + curve, bottom)
        }
        drawPath(sweeps, color = seamColor, style = stroke)

        // Horizontal pad divisions (left 3 pads, center die top/bottom, right 3 pads)
        drawLine(seamColor, Offset(left, row1Y), Offset(right, row1Y), strokePx, StrokeCap.Round)
        drawLine(seamColor, Offset(left, row2Y), Offset(right, row2Y), strokePx, StrokeCap.Round)

        // Copper PCB motif adds fine etched micro-via dots in the central die island
        if (motif == SimChipMotif.COPPER_PCB && !isEsimOff) {
            val dotR = 1.6.dp.toPx()
            drawCircle(seamColor, dotR, Offset((col1X + col2X) / 2f, (row1Y + row2Y) / 2f))
            drawCircle(seamColor, dotR * 0.8f, Offset(left + w * 0.17f, top + h * 0.17f))
            drawCircle(seamColor, dotR * 0.8f, Offset(right - w * 0.17f, bottom - h * 0.17f))
        }
    }
}

/**
 * Draws a crisp inset dashed rounded perimeter without half-clipped strokes or pastel fills.
 */
fun Modifier.dashedRoundedBorder(
    color: Color,
    cornerRadius: Dp = SimvanePalette.ContainerRadius,
    strokeWidth: Dp = 1.5.dp,
    dashLength: Dp = 6.dp,
    gapLength: Dp = 4.dp,
): Modifier = drawBehind {
    val strokePx = strokeWidth.toPx()
    val halfStroke = strokePx / 2f
    val radiusPx = (cornerRadius.toPx() - halfStroke).coerceAtLeast(0f)
    drawRoundRect(
        color = color,
        topLeft = Offset(halfStroke, halfStroke),
        size = Size(
            width = (size.width - strokePx).coerceAtLeast(0f),
            height = (size.height - strokePx).coerceAtLeast(0f),
        ),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(dashLength.toPx(), gapLength.toPx()),
                0f,
            ),
        ),
    )
}

/**
 * 48dp circular tactile control (e.g. manual sync button in Deck header).
 */
@Composable
fun GlassCircleButton(
    glyph: SimvaneGlyph,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = simvaneColors.ink,
    rotationDegrees: Float = 0f,
) {
    val c = simvaneColors
    val bg = if (enabled) c.surface else c.surfaceAlt
    val borderColor = if (enabled) c.lineStrong else c.line
    val iconTint = if (enabled) tint else c.inkMuted

    Box(
        modifier = modifier
            .size(48.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .springPressable(enabled = enabled, focusShape = CircleShape, onClick = onClick)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        SimvaneIcon(
            glyph = glyph,
            tint = iconTint,
            size = 19.dp,
            modifier = Modifier.graphicsLayer { rotationZ = rotationDegrees },
        )
    }
}

/**
 * 52dp x 48dp accessible touch wrapper around a 46dp x 26dp capsule switch.
 */
@Composable
fun SemanticSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDescription: String,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = simvaneColors
    val motion = LocalMotionPreset.current
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> c.surfaceAlt
            checked -> c.actionBg
            else -> c.track
        },
        animationSpec = SimvaneMotion.settle(),
        label = "switchTrack",
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled -> c.inkMuted
            checked -> c.actionInk
            else -> c.inkSoft
        },
        animationSpec = SimvaneMotion.settle(),
        label = "switchThumb",
    )
    val thumbOffset by animateFloatAsState(
        targetValue = if (checked) 23f else 3f,
        animationSpec = SimvaneMotion.morph(motion),
        label = "switchThumbOffset",
    )

    Box(
        modifier = modifier
            .size(width = 52.dp, height = 48.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.contentDescription = contentDescription
                this.role = Role.Switch
                this.toggleableState = ToggleableState(checked)
                this.stateDescription = if (checked) "On" else "Off"
            }
            .springPressable(
                enabled = enabled,
                haptic = Feel.TOGGLE,
                role = Role.Switch,
                focusShape = CircleShape,
                onClick = { onCheckedChange(!checked) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 26.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(
                    width = 1.dp,
                    color = when {
                        !enabled -> c.line
                        checked -> c.actionBg
                        else -> c.lineStrong
                    },
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffset.coerceIn(2f, 24f).dp.roundToPx(), 0) }
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(thumbColor),
            )
        }
    }
}

/**
 * High-contrast inverted monochrome primary CTA pill (48dp min height).
 */
@Composable
fun PrimaryPillButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String = text,
    leadingGlyph: SimvaneGlyph? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
) {
    val c = simvaneColors
    val bg by animateColorAsState(
        targetValue = if (enabled) c.actionBg else c.surfaceAlt,
        animationSpec = SimvaneMotion.settle(),
        label = "primaryBg",
    )
    val fg by animateColorAsState(
        targetValue = if (enabled) c.actionInk else c.inkMuted,
        animationSpec = SimvaneMotion.settle(),
        label = "primaryFg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (enabled) c.actionBg else c.line,
        animationSpec = SimvaneMotion.settle(),
        label = "primaryBorder",
    )

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .springPressable(
                enabled = enabled,
                haptic = Feel.CONFIRM,
                focusShape = CircleShape,
                onClick = onClick,
            )
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingGlyph != null) {
            SimvaneIcon(glyph = leadingGlyph, tint = fg, size = 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fg,
            style = SimvaneType.bodySemiBold,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Secondary outline pill button (48dp min height, token-driven disabled state without alpha washout).
 */
@Composable
fun OutlinePillButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    haptic: Feel? = Feel.TAP,
    contentDescription: String = text,
    leadingGlyph: SimvaneGlyph? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
) {
    val c = simvaneColors
    val bg = if (enabled) Color.Transparent else c.surfaceAlt
    val borderColor = if (enabled) c.lineStrong else c.line
    val fg = if (enabled) c.ink else c.inkMuted

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .springPressable(
                enabled = enabled,
                haptic = haptic,
                focusShape = CircleShape,
                onClick = onClick,
            )
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingGlyph != null) {
            SimvaneIcon(glyph = leadingGlyph, tint = fg, size = 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fg,
            style = SimvaneType.bodySemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 28dp top-radius modal bottom sheet with accessible drag handle, tinted scrim,
 * dialog system-bar polarity sync, non-dismissible transaction lock, and `testTagsAsResourceId`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SimvaneBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "simvane_bottom_sheet",
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = simvaneColors
    val currentDismissible by rememberUpdatedState(dismissible)
    val resolvedSheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> currentDismissible || target != SheetValue.Hidden },
    )

    ModalBottomSheet(
        onDismissRequest = {
            if (currentDismissible) onDismissRequest()
        },
        sheetState = resolvedSheetState,
        modifier = modifier.semantics {
            testTagsAsResourceId = true
            this.testTag = testTag
        },
        shape = RoundedCornerShape(
            topStart = SimvanePalette.SheetTopRadius,
            topEnd = SimvanePalette.SheetTopRadius,
        ),
        containerColor = c.sheetBg,
        contentColor = c.ink,
        scrimColor = c.scrim,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissible,
        ),
        dragHandle = {
            if (dismissible) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 36.dp)
                        .semantics {
                            this.testTag = "${testTag}_drag_handle"
                            this.contentDescription = "Dismiss sheet"
                            this.role = Role.Button
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = onDismissRequest,
                        )
                        .padding(top = 12.dp, bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(c.lineStrong),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(c.line),
                    )
                }
            }
        },
    ) {
        val view = LocalView.current
        val isDark = c.isDark
        SideEffect {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                val controller = WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    dialogWindow.isNavigationBarContrastEnforced = false
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    testTagsAsResourceId = true
                }
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                content = content,
            )
        }
    }
}

/**
 * 7dp semantic line identity dot (the ONLY line color cue permitted in design.md).
 */
@Composable
fun OperatorDot(
    operator: Operator,
    modifier: Modifier = Modifier,
    inverted: Boolean = false,
) {
    val c = simvaneColors
    Box(
        modifier = modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(if (inverted) c.actionInk else c.operatorDot(operator)),
    )
}
