package dev.simvane.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.simvane.app.ui.theme.Feel
import dev.simvane.app.ui.theme.LocalMotionPreset
import dev.simvane.app.ui.theme.LocalSolidDock
import dev.simvane.app.ui.theme.SimvaneMotion
import dev.simvane.app.ui.theme.rememberFeel
import dev.simvane.app.ui.theme.simvaneColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

data class GlassTabItem(
    val id: String,
    val label: String,
    val glyph: SimvaneGlyph,
)

/**
 * Material Design 3 Expressive Icon-Only Floating Navigation Bar (`Deck`, `Promos`, `Feel`).
 * - Pure icon destinations (zero visual text labels; full TalkBack `contentDescription` + `testTag`)
 * - Material 3 tonal elevated `Surface` capsule + native `ripple` touch feedback
 * - Sliding M3 active pill indicator (`64dp × 40dp` stadium in tonal copper container) with
 *   drag/flick gesture support, RTL awareness, haptic Tick detents, and high-contrast solid mode.
 */
@Composable
fun GlassTabs(
    items: List<GlassTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = simvaneColors
    val motion = LocalMotionPreset.current
    val solidDock = LocalSolidDock.current
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val rtlSign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f

    val blobPos = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var rawStretch by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(selectedIndex, motion) {
        if (!isDragging) {
            blobPos.animateTo(selectedIndex.toFloat(), SimvaneMotion.morph(motion))
        }
    }

    val barScale by animateFloatAsState(
        targetValue = if (isDragging) 1.02f else 1f,
        animationSpec = if (isDragging) SimvaneMotion.settle() else SimvaneMotion.pop(motion),
        label = "m3NavScale",
    )
    val stretchFactor by animateFloatAsState(
        targetValue = rawStretch,
        animationSpec = SimvaneMotion.settle(),
        label = "m3IndicatorStretch",
    )

    val containerColor = if (solidDock) {
        if (c.isDark) c.surfaceAlt else c.surface
    } else {
        c.glassBar
    }
    val indicatorColor by animateColorAsState(
        targetValue = if (solidDock) c.actionBg else c.navIndicatorBg,
        animationSpec = SimvaneMotion.settle(),
        label = "m3IndicatorColor",
    )
    val activeIconColor by animateColorAsState(
        targetValue = if (solidDock) c.actionInk else c.navIndicatorInk,
        animationSpec = SimvaneMotion.settle(),
        label = "m3ActiveIconColor",
    )
    val inactiveIconColor = if (solidDock) c.ink else c.inkMuted
    val borderColor = if (solidDock) c.lineStrong else c.glassBorder
    val borderWidth = if (solidDock) 1.5.dp else 1.dp

    Surface(
        modifier = modifier
            .widthIn(min = 216.dp, max = 252.dp)
            .height(64.dp)
            .graphicsLayer {
                scaleX = barScale
                scaleY = barScale
            },
        shape = CircleShape,
        color = containerColor,
        tonalElevation = if (solidDock) 6.dp else 3.dp,
        shadowElevation = 10.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .border(borderWidth, borderColor, CircleShape)
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            val innerWidthPx = with(density) { maxWidth.toPx() }
            val count = items.size.coerceAtLeast(1)
            val tabWidthDp = maxWidth / count
            val tabWidthPx = (innerWidthPx / count).coerceAtLeast(1f)

            val pillWidth by animateDpAsState(
                targetValue = (tabWidthDp - 8.dp).coerceIn(52.dp, 68.dp),
                animationSpec = SimvaneMotion.settle(),
                label = "m3PillWidth",
            )
            val pillInsetPx = with(density) { ((tabWidthDp - pillWidth) / 2f).toPx() }

            val blobScaleX = 1f + stretchFactor
            val blobScaleY = 1f - stretchFactor * 0.35f

            // Material 3 stadium active indicator pill
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset((blobPos.value * tabWidthPx + pillInsetPx).roundToInt(), 0) }
                    .width(pillWidth)
                    .height(40.dp)
                    .graphicsLayer {
                        scaleX = blobScaleX
                        scaleY = blobScaleY
                    }
                    .clip(CircleShape)
                    .background(indicatorColor),
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .selectableGroup()
                    .pointerInput(count, motion, selectedIndex, tabWidthPx, layoutDirection) {
                        val velocityTracker = VelocityTracker()
                        var lastDetent = selectedIndex

                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                rawStretch = 0f
                                velocityTracker.resetTracking()
                                lastDetent = blobPos.value.roundToInt().coerceIn(0, count - 1)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val directionalDelta = dragAmount * rtlSign
                                val next = (blobPos.value + directionalDelta / tabWidthPx)
                                    .coerceIn(0f, (count - 1).toFloat())
                                val edgeDampen = if (count <= 1) {
                                    0f
                                } else {
                                    minOf(next, (count - 1).toFloat() - next)
                                        .coerceIn(0f, 0.35f) / 0.35f
                                }
                                rawStretch = ((abs(dragAmount) / 28f).coerceIn(0f, 0.18f)) * edgeDampen

                                val crossedDetent = next.roundToInt().coerceIn(0, count - 1)
                                if (crossedDetent != lastDetent) {
                                    lastDetent = crossedDetent
                                    feel(Feel.TICK)
                                }
                                scope.launch { blobPos.snapTo(next) }
                            },
                            onDragEnd = {
                                isDragging = false
                                rawStretch = 0f
                                val vx = velocityTracker.calculateVelocity().x * rtlSign
                                val flickProjection = (vx / (tabWidthPx * 8f)).coerceIn(-0.6f, 0.6f)
                                val target = (blobPos.value + flickProjection)
                                    .roundToInt()
                                    .coerceIn(0, count - 1)
                                if (target != selectedIndex) {
                                    if (target != lastDetent) {
                                        feel(Feel.TICK)
                                    }
                                    onSelect(target)
                                }
                                scope.launch {
                                    blobPos.animateTo(target.toFloat(), SimvaneMotion.morph(motion))
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                rawStretch = 0f
                                scope.launch {
                                    blobPos.animateTo(selectedIndex.toFloat(), SimvaneMotion.morph(motion))
                                }
                            },
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == selectedIndex
                    val overlap = (1f - abs(blobPos.value - index)).coerceIn(0f, 1f)
                    val iconScale by animateFloatAsState(
                        targetValue = when {
                            overlap > 0.5f && isDragging -> SimvaneMotion.blobSwell(motion)
                            isSelected -> 1.06f
                            else -> 1f
                        },
                        animationSpec = if (isDragging) SimvaneMotion.settle() else SimvaneMotion.pop(motion),
                        label = "m3IconScale",
                    )
                    val iconTint = lerp(inactiveIconColor, activeIconColor, overlap)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .semantics {
                                testTag = "tab_${item.id}"
                                selected = isSelected
                                stateDescription = if (isSelected) "Selected" else "Not selected"
                                role = Role.Tab
                                contentDescription = item.label
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(bounded = true, color = c.accentInk),
                                role = Role.Tab,
                            ) {
                                if (index != selectedIndex) {
                                    feel(Feel.TICK)
                                    onSelect(index)
                                }
                            }
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        SimvaneIcon(glyph = item.glyph, tint = iconTint, size = 22.dp)
                    }
                }
            }
        }
    }
}
