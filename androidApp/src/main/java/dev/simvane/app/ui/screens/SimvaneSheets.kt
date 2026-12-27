package dev.simvane.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.simvane.app.data.DetectedDeviceSim
import dev.simvane.app.data.LinkLineSheetState
import dev.simvane.app.data.LinkLineStep
import dev.simvane.app.data.ObservedUsageSummary
import dev.simvane.app.ui.components.OperatorDot
import dev.simvane.app.ui.components.OutlinePillButton
import dev.simvane.app.ui.components.PrimaryPillButton
import dev.simvane.app.ui.components.QrCodeRenderer
import dev.simvane.app.ui.components.QuotaBreakdownRow
import dev.simvane.app.ui.components.SharedQuotaBar
import dev.simvane.app.ui.components.SimvaneBottomSheet
import dev.simvane.app.ui.components.SimvaneGlyph
import dev.simvane.app.ui.components.SimvaneIcon
import dev.simvane.app.ui.components.dashedRoundedBorder
import dev.simvane.app.ui.components.springPressable
import dev.simvane.app.ui.theme.Feel
import dev.simvane.app.ui.theme.SimCardFinish
import dev.simvane.app.ui.theme.SimCardStyle
import dev.simvane.app.ui.theme.SimChipMotif
import dev.simvane.app.ui.theme.SimvanePalette
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.formatGb
import dev.simvane.app.ui.theme.formatIdr
import dev.simvane.app.ui.theme.formatIdrPerGb
import dev.simvane.app.ui.theme.simvaneColors
import dev.simvane.core.scoring.BurnRateProjection
import dev.simvane.core.scoring.StackingRule
import dev.simvane.core.telco.CheckoutEvent
import dev.simvane.core.telco.CheckoutUiState
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.OrderStatus
import dev.simvane.core.telco.PaymentMethod
import dev.simvane.core.telco.PrefixRouter
import dev.simvane.core.telco.SimAccount
import kotlinx.coroutines.delay
import java.util.Locale

private fun allowanceLabel(remaining: String, total: String?): String {
    val pattern = Regex("""(\d+)\s*([a-zA-Z]+)""")
    fun parts(text: String): Pair<String, String>? {
        val match = pattern.matchEntire(text.trim()) ?: return null
        val (number, unit) = match.destructured
        return number.reversed().chunked(3).joinToString(".").reversed() to unit
    }
    val left = parts(remaining)
    val right = total?.let(::parts)
    if (left != null && right != null && left.second.equals(right.second, ignoreCase = true)) {
        return "${left.first} / ${right.first} ${left.second}"
    }
    return listOfNotNull(remaining, total).joinToString(" / ") { text ->
        parts(text)?.let { (number, unit) -> "$number $unit" } ?: text
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SecondarySimDetailSheet(
    sim: SimAccount,
    cardStyle: SimCardStyle = SimCardStyle(),
    projection: BurnRateProjection?,
    usageSummary: ObservedUsageSummary? = null,
    deckMaxGb: Double,
    isPreviewMode: Boolean,
    onDismiss: () -> Unit,
    onUpdateCardStyle: (SimCardStyle) -> Unit = {},
    onRelink: () -> Unit,
    onOpenPromos: (Operator) -> Unit,
    onOpenEsimGuide: (String) -> Unit,
) {
    val c = simvaneColors
    val operatorLabel = sim.operator.labelFor(isPreviewMode)

    SimvaneBottomSheet(
        onDismissRequest = onDismiss,
        testTag = "sheet_sim_detail",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OperatorDot(operator = sim.operator)
                    Column {
                        Text(
                            text = operatorLabel,
                            color = c.ink,
                            style = SimvaneType.sectionTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sim.roleLabel,
                                color = c.inkMuted,
                                style = SimvaneType.caption,
                                maxLines = 1,
                            )
                            Text(
                                text = sim.maskedMsisdn,
                                color = c.inkMuted,
                                style = SimvaneType.monoLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (sim.isEsimOff) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SimvaneIcon(
                            glyph = SimvaneGlyph.SignalOff,
                            tint = c.warnInk,
                            size = 15.dp,
                        )
                        Text(
                            text = sim.radioBadge,
                            color = c.warnInk,
                            style = SimvaneType.caption,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(text = formatGb(sim.totalGb), color = c.ink, style = SimvaneType.displayMetric)
                    Text(text = "GB", color = c.inkSoft, style = SimvaneType.sectionTitle, modifier = Modifier.padding(bottom = 3.dp))
                }
                Text(
                    text = projection?.summaryLabel ?: sim.lastSyncedLabel,
                    color = c.inkSoft,
                    style = SimvaneType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            SharedQuotaBar(
                buckets = sim.buckets,
                deckMaxGb = deckMaxGb,
                idealRemainingFraction = projection?.idealRemainingFraction,
                gapColor = c.sheetBg,
                highlightRolloverActive = sim.isUsingRolloverNow,
            )
            QuotaBreakdownRow(
                buckets = sim.buckets,
                highlightRolloverActive = sim.isUsingRolloverNow,
            )

            if (sim.syncErrorMessage != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 14.dp)
                    Text(
                        text = sim.syncErrorMessage.orEmpty(),
                        color = c.warnInk,
                        style = SimvaneType.label,
                    )
                }
                androidx.compose.material3.TextButton(onClick = onRelink) {
                    Text("Link again", color = c.accentInk, style = SimvaneType.bodySemiBold)
                }
            }

            HorizontalDivider(thickness = 1.dp, color = c.line)

            // Active package cards (remaining / total GB + auto-renew tag) or category drain order
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (sim.quotaDetails.isNotEmpty()) "Active packages (${sim.quotaDetails.size})" else "Drain order",
                    color = c.inkMuted,
                    style = SimvaneType.caption,
                )
                if (sim.quotaDetails.isNotEmpty()) {
                    sim.quotaDetails.forEach { item ->
                        val swatch = c.quotaColor(item.category)
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                    )
                                    Text(
                                        text = item.name,
                                        color = c.ink,
                                        style = SimvaneType.bodySemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (item.totalGb != null) {
                                        "${formatGb(item.remainingGb)} / ${formatGb(item.totalGb!!)} GB"
                                    } else {
                                        "${formatGb(item.remainingGb)} GB"
                                    },
                                    color = c.ink,
                                    style = SimvaneType.label,
                                )
                            }
                            if (item.totalGb != null && item.totalGb!! > 0.0) {
                                val frac = (item.remainingGb / item.totalGb!!).toFloat().coerceIn(0f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(c.track),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(frac)
                                            .height(5.dp)
                                            .clip(CircleShape)
                                            .background(swatch),
                                    )
                                }
                            }
                            if (item.expiryLabel != null || item.isAutoRenew) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = item.expiryLabel?.let { "Expires $it" }.orEmpty(),
                                        color = c.inkMuted,
                                        style = SimvaneType.caption,
                                    )
                                    if (item.isAutoRenew) {
                                        Text(
                                            text = "Auto-renews",
                                            color = c.warnInk,
                                            style = SimvaneType.caption,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val drainLines = buildList {
                        if (sim.buckets.mainGb > 0.0 || sim.buckets.headlineGb == 0.0) add(Triple("Main 24h", sim.buckets.mainGb, c.barMain))
                        if (sim.buckets.rolloverGb > 0.0) add(Triple("Rollover", sim.buckets.rolloverGb, c.barRollover))
                        if (sim.buckets.fiveGGb > 0.0) add(Triple("5G", sim.buckets.fiveGGb, c.barFiveG))
                        if (sim.buckets.localGb > 0.0) add(Triple("Local", sim.buckets.localGb, c.barLocal))
                        if (sim.buckets.nightGb > 0.0) add(Triple("Night", sim.buckets.nightGb, c.barNight))
                        if (sim.buckets.appGb > 0.0) add(Triple("App-only", sim.buckets.appGb, c.barApp))
                        if (sim.buckets.fupGb > 0.0) add(Triple("FUP", sim.buckets.fupGb, c.barApp))
                    }
                    drainLines.forEachIndexed { idx, (label, gb, swatch) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(swatch),
                                )
                                Text(text = "${idx + 1}. $label", color = c.inkSoft, style = SimvaneType.body)
                            }
                            Text(text = "${formatGb(gb)} GB", color = c.ink, style = SimvaneType.bodySemiBold)
                        }
                    }
                }
            }

            if (sim.voiceSmsAllowances.isNotEmpty()) {
                HorizontalDivider(thickness = 1.dp, color = c.line)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = "Calls & SMS", color = c.inkMuted, style = SimvaneType.caption)
                    sim.voiceSmsAllowances.forEach { al ->
                        SheetMetricRow(
                            label = al.name,
                            value = allowanceLabel(al.remainingText, al.totalText),
                        )
                    }
                }
            }

            if (usageSummary != null && usageSummary.snapshots.size >= 2) {
                HorizontalDivider(thickness = 1.dp, color = c.line)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = "Usage trend", color = c.inkMuted, style = SimvaneType.caption)
                        Text(
                            text = "${formatGb(usageSummary.usedGb)} GB tracked",
                            color = c.inkSoft,
                            style = SimvaneType.caption,
                        )
                    }
                    // Straight-line trend chart with square marks (deslop-ui chart rule)
                    val pts = usageSummary.snapshots
                    val minGb = pts.minOf { it.totalGb }
                    val maxGb = pts.maxOf { it.totalGb }.coerceAtLeast(minGb + 0.1)
                    val lineColor = c.accentInk
                    val gridColor = c.line
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    ) {
                        val pad = 6.dp.toPx()
                        val w = (size.width - pad * 2).coerceAtLeast(1f)
                        val h = (size.height - pad * 2).coerceAtLeast(1f)
                        drawLine(
                            color = gridColor,
                            start = Offset(pad, size.height - pad),
                            end = Offset(size.width - pad, size.height - pad),
                            strokeWidth = 1.dp.toPx(),
                        )
                        val coords = pts.mapIndexed { i, snap ->
                            val x = pad + w * (i.toFloat() / (pts.lastIndex).coerceAtLeast(1))
                            val normY = ((snap.totalGb - minGb) / (maxGb - minGb)).toFloat().coerceIn(0f, 1f)
                            val y = pad + h * (1f - normY)
                            Offset(x, y)
                        }
                        for (i in 0 until coords.lastIndex) {
                            drawLine(
                                color = lineColor,
                                start = coords[i],
                                end = coords[i + 1],
                                strokeWidth = 1.8.dp.toPx(),
                            )
                        }
                        val mark = 5.dp.toPx()
                        coords.forEach { pt ->
                            drawRect(
                                color = lineColor,
                                topLeft = Offset(pt.x - mark / 2f, pt.y - mark / 2f),
                                size = Size(mark, mark),
                            )
                        }
                    }
                }
            }

            if (sim.loyaltyPoints != null && sim.loyaltyLabel != null) {
                HorizontalDivider(thickness = 1.dp, color = c.line)
                val tier = sim.loyaltyTier?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                SheetMetricRow(
                    label = sim.loyaltyLabel.orEmpty(),
                    value = "${sim.loyaltyPoints}$tier",
                )
            }

            HorizontalDivider(thickness = 1.dp, color = c.line)

            // Per-SIM physical card finish & chip motif customizer
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Card finish & motif",
                    color = c.inkMuted,
                    style = SimvaneType.caption,
                )
                androidx.compose.foundation.layout.FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SimCardFinish.entries.forEach { finish ->
                        val selected = cardStyle.finish == finish
                        val ringColor = if (selected) c.ink else c.lineStrong
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    testTag = "card_finish_${finish.name.lowercase()}"
                                    contentDescription = "${finish.label} card finish"
                                    role = Role.RadioButton
                                    this.selected = selected
                                }
                                .springPressable(
                                    haptic = Feel.TICK,
                                    role = Role.RadioButton,
                                    focusShape = CircleShape,
                                    onClick = { onUpdateCardStyle(cardStyle.copy(finish = finish)) },
                                )
                                .padding(7.dp)
                                .clip(CircleShape)
                                .border(if (selected) 2.dp else 1.dp, ringColor, CircleShape)
                                .padding(3.dp)
                                .clip(CircleShape)
                                .background(finish.swatch(c.isDark)),
                        )
                    }
                }
                androidx.compose.foundation.layout.FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SimChipMotif.entries.forEach { motif ->
                        val selected = cardStyle.motif == motif
                        val chipShape = RoundedCornerShape(8.dp)
                        Box(
                            modifier = Modifier
                                .semantics {
                                    testTag = "card_motif_${motif.name.lowercase()}"
                                    contentDescription = "${motif.label} chip motif"
                                    role = Role.RadioButton
                                    this.selected = selected
                                }
                                .springPressable(
                                    haptic = Feel.TICK,
                                    role = Role.RadioButton,
                                    focusShape = chipShape,
                                    onClick = { onUpdateCardStyle(cardStyle.copy(motif = motif)) },
                                )
                                .minimumInteractiveComponentSize()
                                .clip(chipShape)
                                .background(if (selected) c.actionBg else c.surfaceAlt)
                                .border(1.dp, if (selected) c.actionBg else c.line, chipShape)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = motif.label,
                                color = if (selected) c.actionInk else c.inkSoft,
                                style = SimvaneType.caption,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = c.line)

            // Dual Validity + Pulsa-Safe
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = "Quota expiry", color = c.inkMuted, style = SimvaneType.caption)
                    Text(text = "${sim.quotaExpiryDays}d left", color = c.ink, style = SimvaneType.bodySemiBold)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = "SIM validity", color = c.inkMuted, style = SimvaneType.caption)
                    Text(text = sim.simMasaAktifLabel, color = c.ink, style = SimvaneType.bodySemiBold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SimvaneIcon(
                        glyph = SimvaneGlyph.Lock,
                        tint = if (sim.pulsaSafeLocked) c.okInk else c.warnInk,
                        size = 15.dp,
                    )
                    Text(
                        text = if (sim.pulsaSafeLocked) "Pulsa-Safe on" else "Pulsa-Safe off",
                        color = if (sim.pulsaSafeLocked) c.okInk else c.warnInk,
                        style = SimvaneType.bodySemiBold,
                    )
                }
                Text(
                    text = "Pulsa ${formatIdr(sim.pulsaIdr)}",
                    color = c.ink,
                    style = SimvaneType.bodySemiBold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sim.lastSyncedLabel,
                    color = c.inkMuted,
                    style = SimvaneType.caption,
                )
                Text(
                    text = "Token ${sim.tokenDaysRemaining}d",
                    color = c.inkMuted,
                    style = SimvaneType.caption,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (sim.isEsimOff) {
                    OutlinePillButton(
                        text = "eSIM Guide",
                        testTag = "btn_sheet_esim_guide",
                        onClick = { onOpenEsimGuide(sim.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                PrimaryPillButton(
                    text = "See Promos",
                    testTag = "btn_sheet_see_promos",
                    onClick = { onOpenPromos(sim.operator) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EsimSwitchGuideSheet(
    sim: SimAccount,
    isPreviewMode: Boolean,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = simvaneColors
    val context = LocalContext.current
    val operatorLabel = sim.operator.labelFor(isPreviewMode)

    SimvaneBottomSheet(
        onDismissRequest = onDismiss,
        testTag = "sheet_esim_guide",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SimvaneIcon(glyph = SimvaneGlyph.SignalOff, tint = c.warnInk, size = 18.dp)
                Column {
                    Text(
                        text = "Guided eSIM Switch",
                        color = c.ink,
                        style = SimvaneType.sectionTitle,
                        modifier = Modifier.semantics { heading() },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = operatorLabel,
                            color = c.inkMuted,
                            style = SimvaneType.caption,
                        )
                        Text(
                            text = sim.maskedMsisdn,
                            color = c.inkMuted,
                            style = SimvaneType.monoLabel,
                        )
                        Text(
                            text = "Token ${sim.tokenDaysRemaining}d",
                            color = c.warnInk,
                            style = SimvaneType.caption,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = c.line)

            GuideStepRow(
                step = 1,
                title = "Toggle $operatorLabel eSIM ON",
                detail = "Open Android SIM settings and enable the ${sim.roleLabel} eSIM profile while keeping your primary data SIM selected.",
            )
            GuideStepRow(
                step = 2,
                title = "Receive OTP & refresh session",
                detail = "Return to Simvane and tap Sync to renew the $operatorLabel token before it expires in ${sim.tokenDaysRemaining} days.",
            )
            GuideStepRow(
                step = 3,
                title = "Switch eSIM back OFF",
                detail = "Turn the standby eSIM back OFF once synced so idle radio drain stays zero and pulsa stays protected.",
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinePillButton(
                    text = "Later",
                    testTag = "btn_esim_later",
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.9f),
                )
                PrimaryPillButton(
                    text = "Open SIM Settings",
                    testTag = "btn_open_sim_settings",
                    onClick = {
                        val opened = launchSimSettingsIntent(context)
                        if (!opened) {
                            onToast("Open Android Settings → Network & internet → SIMs")
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                )
            }
        }
    }
}

private fun launchSimSettingsIntent(context: Context): Boolean {
    val candidates = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Intent(Settings.ACTION_MANAGE_ALL_SIM_PROFILES_SETTINGS))
        }
        add(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        add(Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS))
        add(Intent(Settings.ACTION_SETTINGS))
    }
    for (intent in candidates) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (launched) return true
    }
    return false
}

@Composable
private fun GuideStepRow(
    step: Int,
    title: String,
    detail: String,
) {
    val c = simvaneColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .border(1.dp, c.lineStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = step.toString(), color = c.ink, style = SimvaneType.monoLabel)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = title, color = c.ink, style = SimvaneType.bodySemiBold)
            Text(text = detail, color = c.inkSoft, style = SimvaneType.label)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutSheet(
    state: CheckoutUiState,
    targetSim: SimAccount?,
    isPreviewMode: Boolean,
    onDismiss: () -> Unit,
    onDispatch: (CheckoutEvent) -> Unit,
    onConfirmPulsa: () -> Unit,
    onSimulateQrisPaid: () -> Unit,
    onSimulateQrisTimeout: () -> Unit,
    onToast: (String) -> Unit,
) {
    val isDismissible = state !is CheckoutUiState.CreatingOrder && state !is CheckoutUiState.VerifyingCarrier

    SimvaneBottomSheet(
        onDismissRequest = onDismiss,
        testTag = "sheet_checkout",
        dismissible = isDismissible,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (state) {
                is CheckoutUiState.Review -> CheckoutReviewContent(
                    state = state,
                    isPreviewMode = isPreviewMode,
                    onDispatch = onDispatch,
                )

                is CheckoutUiState.PulsaFinalConfirm -> CheckoutPulsaConfirmContent(
                    state = state,
                    isPreviewMode = isPreviewMode,
                    onBack = { onDispatch(CheckoutEvent.BackToReview) },
                    onConfirmPulsa = onConfirmPulsa,
                )

                is CheckoutUiState.CreatingOrder -> CheckoutCreatingOrderContent(
                    state = state,
                    isPreviewMode = isPreviewMode,
                )

                is CheckoutUiState.QrAwaitingPayment -> CheckoutQrAwaitingContent(
                    state = state,
                    isPreviewMode = isPreviewMode,
                    onDispatch = onDispatch,
                    onSimulatePaid = onSimulateQrisPaid,
                    onSimulateTimeout = onSimulateQrisTimeout,
                    onToast = onToast,
                )

                is CheckoutUiState.VerifyingCarrier -> CheckoutVerifyingContent(
                    state = state,
                    isPreviewMode = isPreviewMode,
                )

                is CheckoutUiState.Activated -> CheckoutActivatedContent(
                    state = state,
                    targetSim = targetSim,
                    onDone = onDismiss,
                    onToast = onToast,
                )

                is CheckoutUiState.FailedOrExpired -> CheckoutFailedContent(
                    state = state,
                    onDispatch = onDispatch,
                    onClose = onDismiss,
                    onToast = onToast,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckoutReviewContent(
    state: CheckoutUiState.Review,
    isPreviewMode: Boolean,
    onDispatch: (CheckoutEvent) -> Unit,
) {
    val c = simvaneColors
    val offer = state.scoredOffer.offer
    val sim = state.targetSim
    val operatorLabel = sim.operator.labelFor(isPreviewMode)
    val hasOverwriteRisk = state.scoredOffer.requiresOverwriteWarning ||
        (offer.stackingRule == StackingRule.UNKNOWN && sim.buckets.mainGb > 0.0)
    val hasEsimOffRisk = sim.isEsimOff

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OperatorDot(operator = sim.operator)
                Text(
                    text = operatorLabel,
                    color = c.inkMuted,
                    style = SimvaneType.caption,
                )
            }
            Text(
                text = sim.maskedMsisdn,
                color = c.inkMuted,
                style = SimvaneType.monoLabel,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "${formatGb(state.scoredOffer.effectiveGb)} GB usable",
                color = c.ink,
                style = SimvaneType.sectionTitle,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = formatIdr(offer.priceIdr),
                color = c.ink,
                style = SimvaneType.sectionTitle,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = offer.title, color = c.inkSoft, style = SimvaneType.label)
            Text(
                text = formatIdrPerGb(state.scoredOffer.effectiveIdrPerGb),
                color = c.accentInk,
                style = SimvaneType.label,
            )
            Text(text = "${offer.validityDays}d", color = c.inkMuted, style = SimvaneType.label)
        }
    }

    HorizontalDivider(thickness = 1.dp, color = c.line)

    // Payment Method Selector (QRIS vs Pulsa)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "Payment method", color = c.inkMuted, style = SimvaneType.caption)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PaymentMethodPill(
                label = "QRIS",
                subtitle = "15m code",
                glyph = SimvaneGlyph.Qr,
                selected = state.paymentMethod == PaymentMethod.QRIS,
                enabled = true,
                testTag = "pay_method_qris",
                onClick = { onDispatch(CheckoutEvent.SelectPaymentMethod(PaymentMethod.QRIS)) },
                modifier = Modifier.weight(1f),
            )
            PaymentMethodPill(
                label = "Pulsa",
                subtitle = if (state.canPayWithPulsa) {
                    formatIdr(sim.pulsaIdr)
                } else {
                    "${formatIdr(sim.pulsaIdr)} (low)"
                },
                glyph = SimvaneGlyph.Lock,
                selected = state.paymentMethod == PaymentMethod.PULSA,
                enabled = state.canPayWithPulsa,
                testTag = "pay_method_pulsa",
                onClick = { onDispatch(CheckoutEvent.SelectPaymentMethod(PaymentMethod.PULSA)) },
                modifier = Modifier.weight(1f),
            )
        }
    }

    // System 2 Positive Friction Gate (dashed amber perimeter, tailored copy & a11y)
    if (state.requiresFrictionGate) {
        val gateHeading = when {
            hasOverwriteRisk && hasEsimOffRisk -> "Confirm quota overwrite & eSIM OFF"
            hasOverwriteRisk -> "Confirm main quota overwrite"
            else -> "Confirm eSIM radio is OFF"
        }
        val checkboxA11y = when {
            hasOverwriteRisk && hasEsimOffRisk -> "I understand this overwrites remaining main quota and the eSIM radio is off"
            hasOverwriteRisk -> "I understand this overwrites remaining main quota"
            else -> "I understand the target eSIM radio is currently off"
        }
        val checkboxShape = RoundedCornerShape(10.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dashedRoundedBorder(color = c.warnInk, cornerRadius = SimvanePalette.ContainerRadius)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 16.dp)
                Text(
                    text = gateHeading,
                    color = c.warnInk,
                    style = SimvaneType.bodySemiBold,
                )
            }

            if (hasOverwriteRisk) {
                val overwriteMessage = if (offer.stackingRule == StackingRule.UNKNOWN) {
                    "Stacking behavior is unverified and may overwrite ${formatGb(sim.buckets.mainGb)} GB of active main quota on $operatorLabel."
                } else {
                    "Buying this package overwrites ${formatGb(sim.buckets.mainGb)} GB of active main quota on $operatorLabel."
                }
                Text(
                    text = overwriteMessage,
                    color = c.inkSoft,
                    style = SimvaneType.label,
                )
            }
            if (hasEsimOffRisk) {
                Text(
                    text = "$operatorLabel eSIM radio is currently OFF. Balance updates will apply when the profile is toggled ON.",
                    color = c.inkSoft,
                    style = SimvaneType.label,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .minimumInteractiveComponentSize()
                    .semantics {
                        testTag = "checkbox_overwrite_ack"
                        contentDescription = checkboxA11y
                        role = Role.Checkbox
                        toggleableState = ToggleableState(state.overwriteAcknowledged)
                        stateDescription = if (state.overwriteAcknowledged) "Checked" else "Unchecked"
                    }
                    .springPressable(
                        haptic = Feel.TOGGLE,
                        role = Role.Checkbox,
                        focusShape = checkboxShape,
                        onClick = {
                            onDispatch(CheckoutEvent.SetOverwriteAcknowledged(!state.overwriteAcknowledged))
                        },
                    )
                    .clip(checkboxShape)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (state.overwriteAcknowledged) c.actionBg else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (state.overwriteAcknowledged) c.actionBg else c.warnInk,
                            shape = RoundedCornerShape(6.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.overwriteAcknowledged) {
                        SimvaneIcon(glyph = SimvaneGlyph.Check, tint = c.actionInk, size = 14.dp)
                    }
                }
                Text(
                    text = "I understand and want to continue",
                    color = c.ink,
                    style = SimvaneType.bodySemiBold,
                )
            }
        }
    }

    val ctaLabel = if (state.paymentMethod == PaymentMethod.PULSA) {
        "Review pulsa deduction"
    } else {
        "Generate QRIS (${formatIdr(offer.priceIdr)})"
    }
    PrimaryPillButton(
        text = ctaLabel,
        testTag = "btn_checkout_proceed",
        enabled = state.canProceed,
        onClick = { onDispatch(CheckoutEvent.ProceedFromReview) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PaymentMethodPill(
    label: String,
    subtitle: String,
    glyph: SimvaneGlyph,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = simvaneColors
    val shape = RoundedCornerShape(SimvanePalette.ContainerRadius)
    val bg = when {
        selected -> c.actionBg
        else -> c.surfaceAlt
    }
    val borderColor = when {
        selected -> c.actionBg
        enabled -> c.lineStrong
        else -> c.line
    }
    val fg = when {
        selected -> c.actionInk
        enabled -> c.ink
        else -> c.inkMuted
    }
    val subFg = when {
        selected -> c.actionInk.copy(alpha = 0.85f)
        else -> c.inkMuted
    }

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.selected = selected
                this.stateDescription = if (selected) "Selected" else "Not selected"
                this.role = Role.RadioButton
                this.contentDescription = "$label, $subtitle"
            }
            .springPressable(
                enabled = enabled,
                haptic = Feel.TICK,
                role = Role.RadioButton,
                focusShape = shape,
                onClick = onClick,
            )
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SimvaneIcon(glyph = glyph, tint = fg, size = 16.dp)
        Column {
            Text(
                text = label,
                color = fg,
                style = SimvaneType.bodySemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = subFg,
                style = SimvaneType.monoLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CheckoutPulsaConfirmContent(
    state: CheckoutUiState.PulsaFinalConfirm,
    isPreviewMode: Boolean,
    onBack: () -> Unit,
    onConfirmPulsa: () -> Unit,
) {
    val c = simvaneColors
    val offer = state.scoredOffer.offer
    val operatorLabel = state.targetSim.operator.labelFor(isPreviewMode)
    val remaining = (state.targetSim.pulsaIdr - offer.priceIdr).coerceAtLeast(0L)

    BackHandler(onBack = onBack)

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SimvaneIcon(glyph = SimvaneGlyph.Lock, tint = c.warnInk, size = 18.dp)
        Text(
            text = "Final Pulsa Deduction",
            color = c.ink,
            style = SimvaneType.sectionTitle,
            modifier = Modifier.semantics { heading() },
        )
    }

    Text(
        text = "Pulsa deductions are irreversible once submitted to $operatorLabel.",
        color = c.inkSoft,
        style = SimvaneType.body,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .dashedRoundedBorder(color = c.lineStrong, cornerRadius = SimvanePalette.ContainerRadius)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SheetMetricRow("Package", offer.title)
        SheetMetricRow("Current pulsa", formatIdr(state.targetSim.pulsaIdr))
        SheetMetricRow("Deduction", "-${formatIdr(offer.priceIdr)}")
        HorizontalDivider(thickness = 1.dp, color = c.line)
        SheetMetricRow("Pulsa after purchase", formatIdr(remaining))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinePillButton(
            text = "Back",
            testTag = "btn_pulsa_back",
            onClick = onBack,
            modifier = Modifier.weight(0.8f),
        )
        PrimaryPillButton(
            text = "Deduct ${formatIdr(offer.priceIdr)}",
            testTag = "btn_pulsa_confirm",
            onClick = onConfirmPulsa,
            modifier = Modifier.weight(1.4f),
        )
    }
}

@Composable
private fun CheckoutCreatingOrderContent(
    state: CheckoutUiState.CreatingOrder,
    isPreviewMode: Boolean,
) {
    val c = simvaneColors
    val operatorLabel = state.targetSim.operator.labelFor(isPreviewMode)
    CheckoutStageBar(activeStage = 1)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(
            color = c.actionBg,
            trackColor = c.track,
            strokeWidth = 3.dp,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = "Submitting ${state.paymentMethod.name} order…",
            color = c.ink,
            style = SimvaneType.sectionTitle,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        Text(
            text = "Contacting $operatorLabel for ${state.scoredOffer.offer.title}. Please wait.",
            color = c.inkMuted,
            style = SimvaneType.label,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CheckoutQrAwaitingContent(
    state: CheckoutUiState.QrAwaitingPayment,
    isPreviewMode: Boolean,
    onDispatch: (CheckoutEvent) -> Unit,
    onSimulatePaid: () -> Unit,
    onSimulateTimeout: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = simvaneColors
    val context = LocalContext.current
    val deadlineMs = rememberSaveable(state.order.orderId) {
        System.currentTimeMillis() + state.order.expiresInSeconds * 1000L
    }
    var secondsLeft by remember(state.order.orderId) { mutableIntStateOf(state.order.expiresInSeconds) }
    var payloadCopied by remember(state.order.orderId) { mutableStateOf(false) }

    LaunchedEffect(state.order.orderId, deadlineMs) {
        while (true) {
            val remaining = ((deadlineMs - System.currentTimeMillis() + 999L) / 1000L)
                .coerceAtLeast(0L)
                .toInt()
            secondsLeft = remaining
            if (remaining <= 0) {
                onDispatch(
                    CheckoutEvent.StatusUpdated(
                        status = OrderStatus.EXPIRED,
                        message = "QRIS code expired before payment was completed.",
                    ),
                )
                break
            }
            delay(500L)
        }
    }

    LaunchedEffect(payloadCopied) {
        if (payloadCopied) {
            delay(2000L)
            payloadCopied = false
        }
    }

    CheckoutStageBar(activeStage = 1)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Scan QRIS (${formatIdr(state.order.amountIdr)})",
            color = c.ink,
            style = SimvaneType.sectionTitle,
            modifier = Modifier.semantics { heading() },
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.order.orderId,
                color = c.inkMuted,
                style = SimvaneType.monoLabel,
            )
            Text(
                text = "Expires in ${formatCountdown(secondsLeft)}",
                color = c.inkMuted,
                style = SimvaneType.caption,
            )
        }

        val payload = state.order.qrPayload
        if (payload != null) {
            QrCodeRenderer(
                qrPayload = payload,
                size = 212.dp,
                isPreviewMode = isPreviewMode,
            )

            OutlinePillButton(
                text = if (payloadCopied) "Copied" else "Copy QRIS Payload",
                testTag = "btn_copy_qris",
                haptic = Feel.CONFIRM,
                leadingGlyph = if (payloadCopied) SimvaneGlyph.Check else null,
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Simvane QRIS", payload))
                        payloadCopied = true
                        onToast("QRIS payload copied")
                    } else {
                        onToast("Clipboard unavailable")
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dashedRoundedBorder(color = c.lineStrong, cornerRadius = SimvanePalette.ContainerRadius)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "QR payload unavailable",
                    color = c.ink,
                    style = SimvaneType.bodySemiBold,
                )
                Text(
                    text = "Complete payment via your carrier checkout link for order ${state.order.orderId}.",
                    color = c.inkMuted,
                    style = SimvaneType.label,
                    textAlign = TextAlign.Center,
                )
            }
        }

        if (isPreviewMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinePillButton(
                    text = "Simulate Timeout",
                    testTag = "btn_qris_timeout",
                    onClick = onSimulateTimeout,
                    modifier = Modifier.weight(1f),
                )
                PrimaryPillButton(
                    text = "Mark Paid & Verify",
                    testTag = "btn_qris_verify",
                    onClick = onSimulatePaid,
                    modifier = Modifier.weight(1.2f),
                )
            }
        }
    }
}

@Composable
private fun CheckoutVerifyingContent(
    state: CheckoutUiState.VerifyingCarrier,
    isPreviewMode: Boolean,
) {
    val c = simvaneColors
    val operatorLabel = state.order.operator.labelFor(isPreviewMode)
    CheckoutStageBar(activeStage = 2)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(
            color = c.actionBg,
            trackColor = c.track,
            strokeWidth = 3.dp,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = "Verifying carrier fulfillment…",
            color = c.ink,
            style = SimvaneType.sectionTitle,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        Text(
            text = state.order.orderId,
            color = c.inkMuted,
            style = SimvaneType.monoLabel,
        )
        Text(
            text = "Checking $operatorLabel. Do not retry while verification is active.",
            color = c.inkMuted,
            style = SimvaneType.label,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CheckoutActivatedContent(
    state: CheckoutUiState.Activated,
    targetSim: SimAccount?,
    onDone: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = simvaneColors
    val context = LocalContext.current
    CheckoutStageBar(activeStage = 3)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .border(1.5.dp, c.okInk, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            SimvaneIcon(glyph = SimvaneGlyph.Check, tint = c.okInk, size = 22.dp)
        }
        Text(
            text = "+${formatGb(state.scoredOffer.effectiveGb)} GB usable active",
            color = c.ink,
            style = SimvaneType.sectionTitle,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        Text(
            text = state.order.orderId,
            color = c.inkMuted,
            style = SimvaneType.monoLabel,
        )
        Text(
            text = "${formatIdr(state.order.amountIdr)} via ${state.order.paymentMethod.name}",
            color = c.inkMuted,
            style = SimvaneType.caption,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        if (targetSim?.isEsimOff == true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinePillButton(
                    text = "Open SIM Settings",
                    testTag = "btn_activated_sim_settings",
                    onClick = {
                        val opened = launchSimSettingsIntent(context)
                        if (!opened) {
                            onToast("Open Android Settings → Network & internet → SIMs")
                        }
                    },
                    modifier = Modifier.weight(1.2f),
                )
                PrimaryPillButton(
                    text = "Done",
                    testTag = "btn_checkout_done",
                    onClick = onDone,
                    modifier = Modifier.weight(0.9f),
                )
            }
        } else {
            PrimaryPillButton(
                text = "Done",
                testTag = "btn_checkout_done",
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CheckoutFailedContent(
    state: CheckoutUiState.FailedOrExpired,
    onDispatch: (CheckoutEvent) -> Unit,
    onClose: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = simvaneColors
    val context = LocalContext.current
    var refCopied by remember(state.order?.orderId) { mutableStateOf(false) }

    LaunchedEffect(refCopied) {
        if (refCopied) {
            delay(2000L)
            refCopied = false
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 18.dp)
            Text(
                text = if (state.isTimeoutNoAutoRetry) "Order Timed Out (No Auto-Retry)" else "Order Not Completed",
                color = c.warnInk,
                style = SimvaneType.sectionTitle,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        Text(
            text = state.reason,
            color = c.inkSoft,
            style = SimvaneType.body,
        )
        val ord = state.order
        if (ord != null) {
            Text(
                text = "Reference: ${ord.orderId}",
                color = c.inkMuted,
                style = SimvaneType.monoLabel,
            )
        }

        if (state.isTimeoutNoAutoRetry && ord != null) {
            PrimaryPillButton(
                text = "Check Order Status",
                testTag = "btn_checkout_recheck",
                onClick = { onDispatch(CheckoutEvent.ManualStatusCheck) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinePillButton(
                    text = if (refCopied) "Copied" else "Copy Reference ID",
                    testTag = "btn_copy_order_ref",
                    haptic = Feel.CONFIRM,
                    leadingGlyph = if (refCopied) SimvaneGlyph.Check else null,
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Simvane Order Reference", ord.orderId))
                            refCopied = true
                            onToast("Reference ID copied")
                        } else {
                            onToast("Clipboard unavailable")
                        }
                    },
                    modifier = Modifier
                        .weight(1.2f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                OutlinePillButton(
                    text = "Close",
                    testTag = "btn_checkout_close",
                    onClick = onClose,
                    modifier = Modifier.weight(0.8f),
                )
            }
        } else {
            OutlinePillButton(
                text = "Close",
                testTag = "btn_checkout_close",
                onClick = onClose,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CheckoutStageBar(activeStage: Int) {
    val c = simvaneColors
    val labels = listOf("1. Pay", "2. Verify", "3. Active")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val stepNum = idx + 1
            val isDone = stepNum < activeStage
            val isCurrent = stepNum == activeStage
            val ink = when {
                isDone -> c.okInk
                isCurrent -> c.ink
                else -> c.inkMuted
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isDone -> c.okInk
                                isCurrent -> c.actionBg
                                else -> c.track
                            },
                        ),
                )
                Text(text = label, color = ink, style = SimvaneType.caption)
            }
        }
    }
}

@Composable
private fun SheetMetricRow(label: String, value: String) {
    val c = simvaneColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = c.inkSoft, style = SimvaneType.body)
        Text(text = value, color = c.ink, style = SimvaneType.bodySemiBold)
    }
}

private fun formatCountdown(seconds: Int): String {
    val mins = (seconds / 60).coerceAtLeast(0)
    val secs = (seconds % 60).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LinkLineSheet(
    state: LinkLineSheetState,
    detectedSims: List<DetectedDeviceSim>,
    hasPhonePermission: Boolean,
    onDismiss: () -> Unit,
    onRequestPhonePermission: () -> Unit,
    onSelectDetectedSim: (DetectedDeviceSim) -> Unit,
    onSelectOperator: (Operator) -> Unit,
    onPhoneChange: (String) -> Unit,
    onRequestOtp: () -> Unit,
    onVerifyOtp: (String) -> Unit,
    onResetToPhone: () -> Unit,
) {
    val c = simvaneColors
    val isBusy = state.step is LinkLineStep.RequestingOtp || state.step is LinkLineStep.VerifyingOtp
    var otpCode by remember(state.phoneInput, state.selectedOperator) { mutableStateOf("") }
    LaunchedEffect(state.step is LinkLineStep.EnterPhone) {
        if (state.step is LinkLineStep.EnterPhone) {
            otpCode = ""
        }
    }

    SimvaneBottomSheet(
        onDismissRequest = onDismiss,
        dismissible = !isBusy,
        testTag = "sheet_link_line",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (state.step) {
                        is LinkLineStep.EnterOtp, is LinkLineStep.VerifyingOtp -> "Enter SMS code"
                        else -> "Link live SIM"
                    },
                    color = c.ink,
                    style = SimvaneType.sectionTitle,
                    modifier = Modifier.semantics { heading() },
                )
                if (!hasPhonePermission && state.step is LinkLineStep.EnterPhone) {
                    OutlinePillButton(
                        text = "Detect SIMs",
                        testTag = "btn_sheet_detect_sims",
                        onClick = onRequestPhonePermission,
                    )
                }
            }

            if (detectedSims.isNotEmpty() && state.step is LinkLineStep.EnterPhone) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    detectedSims.forEach { sim ->
                        val isChosen = sim.slotIndex == state.detectedSlotIndex &&
                            (sim.operator == null || sim.operator == state.selectedOperator)
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .minimumInteractiveComponentSize()
                                .semantics {
                                    testTag = "chip_detected_sim_${sim.slotIndex}"
                                    selected = isChosen
                                    role = Role.RadioButton
                                }
                                .springPressable(
                                    haptic = Feel.TICK,
                                    role = Role.RadioButton,
                                    focusShape = CircleShape,
                                    onClick = { onSelectDetectedSim(sim) },
                                )
                                .clip(CircleShape)
                                .background(if (isChosen) c.actionBg else c.surfaceAlt)
                                .border(1.dp, if (isChosen) c.actionBg else c.lineStrong, CircleShape)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (sim.operator != null) {
                                OperatorDot(operator = sim.operator, inverted = isChosen)
                            }
                            Text(
                                text = "${sim.carrierLabel} (${sim.slotLabel})",
                                color = if (isChosen) c.actionInk else c.inkSoft,
                                style = SimvaneType.label,
                            )
                        }
                    }
                }
            }

            when (state.step) {
                is LinkLineStep.EnterPhone, is LinkLineStep.RequestingOtp -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = "Carrier", color = c.inkMuted, style = SimvaneType.caption)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Operator.entries.forEach { op ->
                                val isSel = state.selectedOperator == op
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .minimumInteractiveComponentSize()
                                        .semantics {
                                            testTag = "link_op_${op.code}"
                                            selected = isSel
                                            role = Role.RadioButton
                                        }
                                        .springPressable(
                                            haptic = Feel.TICK,
                                            role = Role.RadioButton,
                                            focusShape = CircleShape,
                                            enabled = !isBusy,
                                            onClick = { onSelectOperator(op) },
                                        )
                                        .clip(CircleShape)
                                        .background(if (isSel) c.actionBg else c.surfaceAlt)
                                        .border(1.dp, if (isSel) c.actionBg else c.line, CircleShape)
                                        .padding(horizontal = 10.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OperatorDot(operator = op, inverted = isSel)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = op.displayName,
                                        color = if (isSel) c.actionInk else c.inkSoft,
                                        style = SimvaneType.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = state.phoneInput,
                        onValueChange = onPhoneChange,
                        enabled = !isBusy,
                        singleLine = true,
                        label = { Text("Phone number", style = SimvaneType.label) },
                        placeholder = { Text("0812xxxxxxxx", style = SimvaneType.monoLabel) },
                        textStyle = SimvaneType.body.copy(color = c.ink),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(SimvanePalette.ContainerRadius),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accentInk,
                            unfocusedBorderColor = c.lineStrong,
                            focusedLabelColor = c.accentInk,
                            unfocusedLabelColor = c.inkMuted,
                            cursorColor = c.accentInk,
                            focusedTextColor = c.ink,
                            unfocusedTextColor = c.ink,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = "input_link_phone" },
                    )

                    if (state.errorMessage != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 14.dp)
                            Text(
                                text = state.errorMessage,
                                color = c.warnInk,
                                style = SimvaneType.label,
                            )
                        }
                    }

                    PrimaryPillButton(
                        text = if (isBusy) "Sending OTP…" else "Send OTP",
                        testTag = "btn_link_send_otp",
                        enabled = !isBusy && state.phoneInput.count { it.isDigit() } >= 10,
                        onClick = onRequestOtp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                is LinkLineStep.EnterOtp, is LinkLineStep.VerifyingOtp -> {
                    val masked = PrefixRouter.maskMsisdn(PrefixRouter.normalizeMsisdn(state.phoneInput))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OperatorDot(operator = state.selectedOperator)
                        Text(
                            text = state.selectedOperator.displayName,
                            color = c.inkSoft,
                            style = SimvaneType.label,
                        )
                        Text(
                            text = masked,
                            color = c.inkMuted,
                            style = SimvaneType.monoLabel,
                        )
                    }

                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { next -> otpCode = next.filter { it.isDigit() }.take(8) },
                        enabled = !isBusy,
                        singleLine = true,
                        label = { Text("SMS OTP code", style = SimvaneType.label) },
                        placeholder = { Text("123456", style = SimvaneType.monoLabel) },
                        textStyle = SimvaneType.sectionTitle.copy(color = c.ink),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        shape = RoundedCornerShape(SimvanePalette.ContainerRadius),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accentInk,
                            unfocusedBorderColor = c.lineStrong,
                            focusedLabelColor = c.accentInk,
                            unfocusedLabelColor = c.inkMuted,
                            cursorColor = c.accentInk,
                            focusedTextColor = c.ink,
                            unfocusedTextColor = c.ink,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = "input_link_otp" },
                    )

                    if (state.errorMessage != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 14.dp)
                            Text(
                                text = state.errorMessage,
                                color = c.warnInk,
                                style = SimvaneType.label,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinePillButton(
                            text = "Back",
                            testTag = "btn_link_otp_back",
                            enabled = !isBusy,
                            onClick = onResetToPhone,
                            modifier = Modifier.weight(0.8f),
                        )
                        PrimaryPillButton(
                            text = if (isBusy) "Verifying…" else "Verify & sync",
                            testTag = "btn_link_verify_otp",
                            enabled = !isBusy && otpCode.length >= 4,
                            onClick = { onVerifyOtp(otpCode) },
                            modifier = Modifier.weight(1.2f),
                        )
                    }
                }
            }
        }
    }
}
