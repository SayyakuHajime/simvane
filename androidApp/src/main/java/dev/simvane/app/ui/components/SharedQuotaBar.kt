package dev.simvane.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.formatGb
import dev.simvane.app.ui.theme.simvaneColors
import dev.simvane.core.scoring.QuotaBuckets

/**
 * Shared-scale horizontal stacked capsule bar.
 * Distinct semantic segments (`barMain`, `barRollover`, `barLocal`, `barNight`, `barApp`) share a single
 * `deckMaxGb` denominator across all SIMs, separated by 1.5dp knockout gaps with a 4dp minimum visible floor.
 */
@Composable
fun SharedQuotaBar(
    buckets: QuotaBuckets,
    deckMaxGb: Double,
    idealRemainingFraction: Float?,
    modifier: Modifier = Modifier,
    barHeight: Dp = 9.dp,
    gapColor: Color = simvaneColors.surface,
    showScaleRuler: Boolean = false,
    highlightRolloverActive: Boolean = false,
) {
    val c = simvaneColors
    val safeMax = deckMaxGb.coerceAtLeast(0.1)
    val mainFrac = (buckets.mainGb / safeMax).toFloat().coerceIn(0f, 1f)
    val rolloverFrac = (buckets.rolloverGb / safeMax).toFloat().coerceIn(0f, 1f - mainFrac)
    val fiveGFrac = (buckets.fiveGGb / safeMax).toFloat().coerceIn(0f, 1f - mainFrac - rolloverFrac)
    val localFrac = (buckets.localGb / safeMax).toFloat().coerceIn(0f, 1f - mainFrac - rolloverFrac - fiveGFrac)
    val nightFrac = (buckets.nightGb / safeMax).toFloat().coerceIn(0f, 1f - mainFrac - rolloverFrac - fiveGFrac - localFrac)
    val appLikeGb = buckets.appGb + buckets.fupGb
    val appFrac = (appLikeGb / safeMax).toFloat().coerceIn(0f, 1f - mainFrac - rolloverFrac - fiveGFrac - localFrac - nightFrac)

    val a11yDescription = buildString {
        append("Quota bar: ")
        append("${formatGb(buckets.mainGb)} GB main")
        if (buckets.rolloverGb > 0.0) append(", ${formatGb(buckets.rolloverGb)} GB rollover")
        if (buckets.fiveGGb > 0.0) append(", ${formatGb(buckets.fiveGGb)} GB 5G")
        if (buckets.localGb > 0.0) append(", ${formatGb(buckets.localGb)} GB local")
        if (buckets.nightGb > 0.0) append(", ${formatGb(buckets.nightGb)} GB night")
        if (appLikeGb > 0.0) append(", ${formatGb(appLikeGb)} GB app or restricted")
        append(" out of ${formatGb(deckMaxGb)} GB deck scale")
        if (idealRemainingFraction != null) {
            val pct = (idealRemainingFraction.coerceIn(0f, 1f) * 100f).toInt()
            append(", ideal pace marker at $pct percent")
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight + 6.dp)
                .semantics {
                    contentDescription = a11yDescription
                },
        ) {
            val trackH = barHeight.toPx()
            val trackTop = (size.height - trackH) / 2f
            val radius = 2.dp.toPx()
            val trackRect = RoundRect(
                left = 0f,
                top = trackTop,
                right = size.width,
                bottom = trackTop + trackH,
                cornerRadius = CornerRadius(radius, radius),
            )
            val clip = Path().apply { addRoundRect(trackRect) }

            drawRoundRect(
                color = c.track,
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(radius, radius),
            )

            val segments = buildList {
                if (mainFrac > 0f) add(mainFrac to c.barMain)
                if (rolloverFrac > 0f) add(rolloverFrac to c.barRollover)
                if (fiveGFrac > 0f) add(fiveGFrac to c.barFiveG)
                if (localFrac > 0f) add(localFrac to c.barLocal)
                if (nightFrac > 0f) add(nightFrac to c.barNight)
                if (appFrac > 0f) add(appFrac to c.barApp)
            }

            val gapPx = 2.dp.toPx()
            val minSegPx = 4.dp.toPx()
            val totalGapPx = if (segments.size > 1) gapPx * (segments.size - 1) else 0f
            val availablePx = (size.width - totalGapPx).coerceAtLeast(0f)

            val rawWidths = segments.map { (frac, _) ->
                (size.width * frac).coerceAtLeast(minSegPx)
            }
            val rawSum = rawWidths.sum()
            val scaleDown = if (rawSum > availablePx && rawSum > 0f) availablePx / rawSum else 1f
            val finalWidths = rawWidths.map { it * scaleDown }

            var rolloverStartX = -1f
            var rolloverSegW = 0f

            clipPath(clip) {
                var cursorX = 0f
                segments.forEachIndexed { idx, (_, segColor) ->
                    val segW = finalWidths[idx]
                    if (segColor == c.barRollover) {
                        rolloverStartX = cursorX
                        rolloverSegW = segW
                    }
                    drawRect(
                        color = segColor,
                        topLeft = Offset(cursorX, trackTop),
                        size = Size(segW, trackH),
                    )
                    cursorX += segW
                    if (idx < segments.lastIndex) {
                        drawRect(
                            color = gapColor,
                            topLeft = Offset(cursorX, trackTop),
                            size = Size(gapPx, trackH),
                        )
                        cursorX += gapPx
                    }
                }
            }

            if (highlightRolloverActive && rolloverStartX >= 0f && rolloverSegW > 0f) {
                // Crisp active-drain highlight rail right along the top edge of the Rollover segment
                drawRoundRect(
                    color = c.barRollover,
                    topLeft = Offset(rolloverStartX, (trackTop - 2.5.dp.toPx()).coerceAtLeast(0f)),
                    size = Size(rolloverSegW, 2.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }

            drawRoundRect(
                color = c.line,
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = 1.dp.toPx()),
            )

            if (idealRemainingFraction != null) {
                val tickW = 2.dp.toPx()
                val haloPx = 1.dp.toPx()
                val minX = tickW / 2f + haloPx
                val maxX = (size.width - tickW / 2f - haloPx).coerceAtLeast(minX)
                val tickX = (size.width * idealRemainingFraction).coerceIn(minX, maxX)
                val haloW = tickW + haloPx * 2f

                drawRoundRect(
                    color = gapColor,
                    topLeft = Offset(tickX - haloW / 2f, 0f),
                    size = Size(haloW, size.height),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
                drawRoundRect(
                    color = c.paceTick,
                    topLeft = Offset(tickX - tickW / 2f, haloPx),
                    size = Size(tickW, (size.height - haloPx * 2f).coerceAtLeast(2f)),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }
        }

        if (showScaleRuler) {
            val third = (deckMaxGb / 3.0).toInt()
            val twoThirds = (deckMaxGb * 2.0 / 3.0).toInt()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    for (i in 0..3) {
                        val x = size.width * i / 3f
                        drawLine(c.inkMuted, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    ScaleTickLabel("0", Modifier.weight(1.5f), Alignment.CenterStart)
                    ScaleTickLabel(third.toString(), Modifier.weight(1f), Alignment.Center)
                    Spacer(Modifier.weight(1f))
                    ScaleTickLabel(twoThirds.toString(), Modifier.weight(1f), Alignment.Center)
                    ScaleTickLabel("${deckMaxGb.toInt()} GB", Modifier.weight(1.5f), Alignment.CenterEnd)
                }
            }
        }
    }
}

@Composable
private fun ScaleTickLabel(label: String, modifier: Modifier, alignment: Alignment) {
    val c = simvaneColors
    Box(modifier, contentAlignment = alignment) {
        Text(
            text = label,
            color = c.inkMuted,
            style = SimvaneType.monoLabel,
            maxLines = 1,
        )
    }
}

/**
 * Compact inline quota breakdown row shown right below the bar on every SIM card so users
 * immediately distinguish Main, Rollover, Local, Night, and App buckets and keep card heights uniform.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuotaBreakdownRow(
    buckets: QuotaBuckets,
    modifier: Modifier = Modifier,
    highlightRolloverActive: Boolean = false,
    singleLine: Boolean = false,
) {
    val c = simvaneColors
    val items = buildList {
        if (buckets.mainGb > 0.0 || buckets.headlineGb == 0.0) add(Triple("Main", buckets.mainGb, c.barMain))
        if (buckets.rolloverGb > 0.0) add(Triple("Rollover", buckets.rolloverGb, c.barRollover))
        if (buckets.fiveGGb > 0.0) add(Triple("5G", buckets.fiveGGb, c.barFiveG))
        if (buckets.localGb > 0.0) add(Triple("Local", buckets.localGb, c.barLocal))
        if (buckets.nightGb > 0.0) add(Triple("Night", buckets.nightGb, c.barNight))
        if (buckets.appGb + buckets.fupGb > 0.0) add(Triple("App", buckets.appGb + buckets.fupGb, c.barApp))
    }

    @Composable
    fun BreakdownItem(label: String, gb: Double, swatch: Color) {
        val isHighlightedRollover = highlightRolloverActive && label == "Rollover"
        val pillShape = RoundedCornerShape(6.dp)
        Row(
            modifier = if (isHighlightedRollover) {
                Modifier
                    .clip(pillShape)
                    .background(c.barRollover.copy(alpha = 0.14f))
                    .border(1.dp, c.barRollover.copy(alpha = 0.50f), pillShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            } else {
                Modifier.padding(vertical = 3.dp)
            },
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(swatch),
            )
            Text(
                text = "${formatGb(gb)} GB $label",
                color = if (isHighlightedRollover) c.barRollover else c.inkSoft,
                style = SimvaneType.caption,
                maxLines = 1,
            )
        }
    }

    if (singleLine) {
        // Fixed single-line strip guarantees identical vertical height across all physical SIM cards
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (label, gb, swatch) ->
                BreakdownItem(label, gb, swatch)
            }
        }
    } else {
        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { (label, gb, swatch) ->
                BreakdownItem(label, gb, swatch)
            }
        }
    }
}
