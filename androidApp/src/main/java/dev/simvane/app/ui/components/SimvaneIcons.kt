package dev.simvane.app.ui.components

import androidx.compose.foundation.Canvas
import dev.simvane.app.ui.theme.SimvanePalette
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class SimvaneGlyph {
    Deck,
    Promos,
    Feel,
    Sync,
    SignalOff,
    ChevronDown,
    ChevronUp,
    Lock,
    Warning,
    Check,
    Qr,
}

/**
 * Proportionally scaled vector glyphs rendered directly on Compose Canvas.
 * Zero emoji icons, zero external icon font dependency.
 */
@Composable
fun SimvaneIcon(
    glyph: SimvaneGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val strokePx = (size * 0.095f).coerceIn(1.3.dp, 2.0.dp).toPx()
        val stroke = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val w = this.size.width
        val h = this.size.height

        when (glyph) {
            SimvaneGlyph.Deck -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.14f),
                    size = Size(w * 0.72f, h * 0.30f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.56f),
                    size = Size(w * 0.31f, h * 0.30f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.55f, h * 0.56f),
                    size = Size(w * 0.31f, h * 0.30f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke,
                )
            }

            SimvaneGlyph.Promos -> {
                val path = Path().apply {
                    moveTo(w * 0.16f, h * 0.16f)
                    lineTo(w * 0.52f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.50f)
                    lineTo(w * 0.50f, h * 0.86f)
                    lineTo(w * 0.16f, h * 0.52f)
                    close()
                }
                drawPath(path = path, color = tint, style = stroke)
                drawCircle(
                    color = tint,
                    radius = w * 0.06f,
                    center = Offset(w * 0.34f, h * 0.34f),
                )
            }

            SimvaneGlyph.Feel -> {
                drawLine(tint, Offset(w * 0.16f, h * 0.34f), Offset(w * 0.84f, h * 0.34f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.68f), Offset(w * 0.84f, h * 0.68f), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.64f, h * 0.34f))
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.36f, h * 0.68f))
            }

            SimvaneGlyph.Sync -> {
                // Open circular arc ending cleanly at -45 deg (top-right) where the arrowhead tip anchors
                drawArc(
                    color = tint,
                    startAngle = 30f,
                    sweepAngle = 285f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke,
                )
                val tipX = w * 0.726f
                val tipY = h * 0.274f
                val arrow = Path().apply {
                    moveTo(tipX - w * 0.01f, tipY - h * 0.15f)
                    lineTo(tipX, tipY)
                    lineTo(tipX - w * 0.15f, tipY + h * 0.01f)
                }
                drawPath(arrow, color = tint, style = stroke)
            }

            SimvaneGlyph.SignalOff -> {
                drawLine(tint.copy(alpha = 0.65f), Offset(w * 0.22f, h * 0.82f), Offset(w * 0.22f, h * 0.64f), strokePx, StrokeCap.Round)
                drawLine(tint.copy(alpha = 0.65f), Offset(w * 0.44f, h * 0.82f), Offset(w * 0.44f, h * 0.50f), strokePx, StrokeCap.Round)
                drawLine(tint.copy(alpha = 0.65f), Offset(w * 0.66f, h * 0.82f), Offset(w * 0.66f, h * 0.34f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.18f), Offset(w * 0.84f, h * 0.84f), strokePx, StrokeCap.Round)
            }

            SimvaneGlyph.ChevronDown -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.38f)
                    lineTo(w * 0.50f, h * 0.64f)
                    lineTo(w * 0.76f, h * 0.38f)
                }
                drawPath(p, color = tint, style = stroke)
            }

            SimvaneGlyph.ChevronUp -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.62f)
                    lineTo(w * 0.50f, h * 0.36f)
                    lineTo(w * 0.76f, h * 0.62f)
                }
                drawPath(p, color = tint, style = stroke)
            }

            SimvaneGlyph.Lock -> {
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.32f, h * 0.16f),
                    size = Size(w * 0.36f, h * 0.36f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.32f, h * 0.34f), Offset(w * 0.32f, h * 0.46f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.68f, h * 0.34f), Offset(w * 0.68f, h * 0.46f), strokePx, StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.22f, h * 0.46f),
                    size = Size(w * 0.56f, h * 0.38f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
            }

            SimvaneGlyph.Warning -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.84f)
                    lineTo(w * 0.12f, h * 0.84f)
                    close()
                }
                drawPath(p, color = tint, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.37f), Offset(w * 0.50f, h * 0.55f), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = strokePx * 0.52f, center = Offset(w * 0.50f, h * 0.70f))
            }

            SimvaneGlyph.Check -> {
                val p = Path().apply {
                    moveTo(w * 0.20f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.74f)
                    lineTo(w * 0.82f, h * 0.30f)
                }
                drawPath(p, color = tint, style = stroke)
            }

            SimvaneGlyph.Qr -> {
                // Enlarged 0.30w corner finder boxes + crisp bottom-right data modules
                val boxSize = Size(w * 0.30f, h * 0.30f)
                val r = CornerRadius(w * 0.05f, w * 0.05f)
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.14f), boxSize, r, style = stroke)
                drawRoundRect(tint, Offset(w * 0.56f, h * 0.14f), boxSize, r, style = stroke)
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.56f), boxSize, r, style = stroke)
                drawRect(tint, Offset(w * 0.56f, h * 0.56f), Size(w * 0.11f, h * 0.11f))
                drawRect(tint, Offset(w * 0.75f, h * 0.56f), Size(w * 0.11f, h * 0.11f))
                drawRect(tint, Offset(w * 0.65f, h * 0.75f), Size(w * 0.21f, h * 0.11f))
            }
        }
    }
}

/**
 * Industrial Copper Simvane brand mark: cool carbon squircle, chamfered nano-SIM housing,
 * precision contact ticks, Signal Copper & ivory compass vane needle, and Rollover Mint pivot.
 */
@Composable
fun SimvaneLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Cool carbon squircle background
        drawRoundRect(
            color = SimvanePalette.LogoBase,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.23f, h * 0.23f),
        )
        drawRoundRect(
            color = SimvanePalette.LogoRim,
            topLeft = Offset(w * 0.02f, h * 0.02f),
            size = Size(w * 0.96f, h * 0.96f),
            cornerRadius = CornerRadius(w * 0.21f, h * 0.21f),
            style = Stroke(width = (w * 0.025f).coerceAtLeast(1f)),
        )

        // Chamfered nano-SIM housing
        val simPath = Path().apply {
            moveTo(w * 0.22f, h * 0.18f)
            lineTo(w * 0.63f, h * 0.18f)
            lineTo(w * 0.79f, h * 0.34f)
            lineTo(w * 0.79f, h * 0.80f)
            lineTo(w * 0.22f, h * 0.80f)
            close()
        }
        drawPath(simPath, color = SimvanePalette.LogoHousing)
        drawPath(
            simPath,
            color = SimvanePalette.LogoEdge,
            style = Stroke(width = (w * 0.024f).coerceAtLeast(1f)),
        )

        // Left contact ticks
        val pad = Offset(w * .27f, h * .37f)
        val extent = Size(w * .47f, h * .36f)
        val radius = CornerRadius(w * .045f, h * .045f)
        val etch = SimvanePalette.LogoEtch
        val line = (w * .014f).coerceAtLeast(1f)
        drawRoundRect(SimvanePalette.LogoPad, pad, extent, radius)
        drawRoundRect(etch, pad, extent, radius, style = Stroke(line))
        for (i in 1..2) {
            val x = pad.x + extent.width * i / 3f
            val y = pad.y + extent.height * i / 3f
            drawLine(etch, Offset(x, pad.y), Offset(x, pad.y + extent.height), line)
            drawLine(etch, Offset(pad.x, y), Offset(pad.x + extent.width, y), line)
        }

        // Directional compass vane (Signal Copper lower facet + ivory upper facet)
        val lowerVane = Path().apply {
            moveTo(w * 0.36f, h * 0.67f)
            lineTo(w * 0.69f, h * 0.32f)
            lineTo(w * 0.59f, h * 0.69f)
            lineTo(w * 0.51f, h * 0.57f)
            close()
        }
        val upperVane = Path().apply {
            moveTo(w * 0.36f, h * 0.67f)
            lineTo(w * 0.69f, h * 0.32f)
            lineTo(w * 0.47f, h * 0.46f)
            lineTo(w * 0.51f, h * 0.57f)
            close()
        }
        drawPath(lowerVane, color = SimvanePalette.DarkActionBg)
        drawPath(upperVane, color = SimvanePalette.DarkInk)

        // Rollover Mint center pivot
        drawCircle(
            color = SimvanePalette.DarkBarRollover,
            radius = w * 0.044f,
            center = Offset(w * 0.51f, h * 0.54f),
        )
    }
}
