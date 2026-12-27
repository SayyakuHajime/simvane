package dev.simvane.app.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.simvane.app.data.DetectedDeviceSim
import dev.simvane.app.data.SimvaneUiState
import dev.simvane.app.data.SyncStatus
import dev.simvane.app.ui.components.GlassCircleButton
import dev.simvane.app.ui.components.OperatorDot
import dev.simvane.app.ui.components.OutlinePillButton
import dev.simvane.app.ui.components.PrimaryPillButton
import dev.simvane.app.ui.components.QuotaBreakdownRow
import dev.simvane.app.ui.components.SharedQuotaBar
import dev.simvane.app.ui.components.SimContactChipPlate
import dev.simvane.app.ui.components.SimvaneGlyph
import dev.simvane.app.ui.components.SimvaneIcon
import dev.simvane.app.ui.components.SimvaneLogoMark
import dev.simvane.app.ui.components.dashedSimCardBorder
import dev.simvane.app.ui.components.rememberSimCardShape
import dev.simvane.app.ui.components.simCardBorder
import dev.simvane.app.ui.components.springPressable
import dev.simvane.app.ui.theme.Feel
import dev.simvane.app.ui.theme.LocalMotionPreset
import dev.simvane.app.ui.theme.MotionPreset
import dev.simvane.app.ui.theme.SimCardStyle
import dev.simvane.app.ui.theme.SimvaneMotion
import dev.simvane.app.ui.theme.SimvanePalette
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.formatGb
import dev.simvane.app.ui.theme.formatIdr
import dev.simvane.app.ui.theme.formatIdrPerGb
import dev.simvane.app.ui.theme.rememberFeel
import dev.simvane.app.ui.theme.simvaneColors
import dev.simvane.core.scoring.BurnRateProjection
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.SimAccount

/**
 * Screen 1 — Deck (Mode B: Asymmetric Split Grid).
 * Strict 4dp/8dp spatial grid, zero pastel fills, zero nested clickables.
 */
@Composable
fun DeckScreen(
    state: SimvaneUiState,
    onSync: () -> Unit,
    onOpenSimDetail: (String) -> Unit,
    onOpenEsimGuide: (String) -> Unit,
    onCompareBest: () -> Unit,
    onRequestPhonePermission: () -> Unit = {},
    onOpenLinkLine: (DetectedDeviceSim?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val c = simvaneColors
    val motion = LocalMotionPreset.current
    val scrollState = rememberScrollState()

    val syncRotation = if (state.isSyncing && motion != MotionPreset.CALM) {
        val syncTransition = rememberInfiniteTransition(label = "syncSpin")
        val animated by syncTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "syncRotation",
        )
        animated
    } else {
        0f
    }

    val isStatusWarning = state.syncStatus == SyncStatus.OFFLINE_STALE || state.syncStatus == SyncStatus.PARTIAL_ERROR
    val statusText = when {
        state.isSyncing || state.syncStatus == SyncStatus.SYNCING -> "Syncing…"
        state.syncStatus == SyncStatus.LOADING -> "Loading deck…"
        state.syncStatus == SyncStatus.OFFLINE_STALE -> "Offline (cached)"
        state.syncStatus == SyncStatus.PARTIAL_ERROR -> "Partial sync"
        else -> state.lastSyncedLabel
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp)
            .navigationBarsPadding()
            .padding(bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header with bespoke Industrial Copper SIM-Vane mark
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SimvaneLogoMark(size = 34.dp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isStatusWarning) {
                            SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 13.dp)
                        }
                        Text(
                            text = statusText,
                            color = if (isStatusWarning) c.warnInk else c.inkMuted,
                            style = SimvaneType.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.isPreviewMode) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, c.lineStrong, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "Preview",
                                    color = c.inkSoft,
                                    style = SimvaneType.caption,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        text = "Simvane",
                        color = c.ink,
                        style = SimvaneType.screenTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            GlassCircleButton(
                glyph = SimvaneGlyph.Sync,
                contentDescription = if (state.isSyncing) "Syncing SIM balances" else "Sync SIM balances",
                testTag = "btn_sync",
                enabled = !state.isSyncing,
                rotationDegrees = syncRotation,
                onClick = onSync,
            )
        }

        // Hardware SIM detection & live line linking prompt
        if (state.isPreviewMode || state.unlinkedDetectedSims.isNotEmpty()) {
            DeviceSimConnectCard(
                hasPhonePermission = state.hasPhonePermission,
                unlinkedSims = state.unlinkedDetectedSims,
                isPreviewMode = state.isPreviewMode,
                onRequestPhonePermission = onRequestPhonePermission,
                onLinkSim = onOpenLinkLine,
            )
        }

        // Loading / Empty / Loaded content (never early-return inside an inline Compose Column)
        when {
            state.syncStatus == SyncStatus.LOADING && state.sims.isEmpty() -> {
                val shape = RoundedCornerShape(SimvanePalette.ContainerRadius)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { testTag = "deck_loading_state" }
                        .clip(shape)
                        .background(c.surface)
                        .border(1.dp, c.line, shape)
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = c.actionBg,
                        trackColor = c.track,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Loading SIM deck…",
                            color = c.ink,
                            style = SimvaneType.bodySemiBold,
                        )
                        Text(
                            text = "Reading cached quotas and renewal timelines.",
                            color = c.inkMuted,
                            style = SimvaneType.label,
                        )
                    }
                }
            }

            state.sims.isEmpty() -> {
                val shape = RoundedCornerShape(SimvanePalette.ContainerRadius)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { testTag = "deck_empty_state" }
                        .clip(shape)
                        .background(c.surface)
                        .border(1.dp, c.line, shape)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "No SIM profiles linked",
                        color = c.ink,
                        style = SimvaneType.sectionTitle,
                    )
                    Text(
                        text = "Refresh to load your SIM quotas, drain order, and burn-rate timeline.",
                        color = c.inkSoft,
                        style = SimvaneType.body,
                    )
                    PrimaryPillButton(
                        text = "Refresh Deck",
                        testTag = "btn_deck_empty_refresh",
                        onClick = onSync,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            else -> {
                // Slim start-aligned alert ticker pill (never a full-width pastel box)
                val alertSim = state.alertSim
                if (alertSim != null) {
                    val alertName = alertSim.operator.labelFor(state.isPreviewMode)
                    val tickerLabel = "$alertName token expires in ${alertSim.tokenDaysRemaining}d"
                    val tickerAction = if (alertSim.isEsimOff) "Switch guide" else "Renew"
                    val tickerA11y = if (alertSim.isEsimOff) {
                        "$alertName token expires in ${alertSim.tokenDaysRemaining} days, eSIM is off. Open switch guide."
                    } else {
                        "$alertName session token expires in ${alertSim.tokenDaysRemaining} days. Open SIM details."
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .minimumInteractiveComponentSize()
                            .semantics {
                                testTag = "ticker_esim_alert"
                                contentDescription = tickerA11y
                                role = Role.Button
                            }
                            .springPressable(
                                focusShape = CircleShape,
                                onClick = {
                                    if (alertSim.isEsimOff) {
                                        onOpenEsimGuide(alertSim.id)
                                    } else {
                                        onOpenSimDetail(alertSim.id)
                                    }
                                },
                            )
                            .clip(CircleShape)
                            .background(c.surface)
                            .border(1.dp, c.lineStrong, CircleShape)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 15.dp)
                        Text(
                            text = tickerLabel,
                            color = c.ink,
                            style = SimvaneType.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = tickerAction,
                            color = c.accentInk,
                            style = SimvaneType.label,
                            maxLines = 1,
                        )
                    }
                }

                // Flush hairline-ruled cross-SIM telemetry strip (zero nested boxes)
                val totalDeckGb = state.sims.sumOf { it.totalGb }
                val totalRolloverGb = state.sims.sumOf { it.buckets.rolloverGb }
                val totalPulsaIdr = state.sims.sumOf { it.pulsaIdr }
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 1.dp, color = c.lineStrong)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Total ${state.sims.size} ${if (state.sims.size == 1) "line" else "lines"}",
                                color = c.inkMuted,
                                style = SimvaneType.caption,
                            )
                            Text(
                                text = "${formatGb(totalDeckGb)} GB",
                                color = c.ink,
                                style = SimvaneType.sectionTitle,
                            )
                        }
                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight(),
                            thickness = 1.dp,
                            color = c.line,
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (totalRolloverGb > 0.0) "Rollover pool" else "Total pulsa",
                                color = c.inkMuted,
                                style = SimvaneType.caption,
                            )
                            Text(
                                text = if (totalRolloverGb > 0.0) "${formatGb(totalRolloverGb)} GB" else formatIdr(totalPulsaIdr),
                                color = if (totalRolloverGb > 0.0) c.barRollover else c.ink,
                                style = SimvaneType.sectionTitle,
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = c.line)
                }

                // Uniform equal-size SIM cards (active data first, then standby, then eSIM-off)
                val orderedSims = buildList {
                    state.primarySim?.let { add(it) }
                    addAll(state.secondarySims.filterNot { it.isEsimOff })
                    addAll(state.secondarySims.filter { it.isEsimOff })
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    orderedSims.forEach { sim ->
                        SimDeckCard(
                            sim = sim,
                            cardStyle = state.cardStylesBySimId[sim.id] ?: SimCardStyle(),
                            projection = state.projectionsBySimId[sim.id],
                            deckMaxGb = state.deckMaxGb,
                            isPreviewMode = state.isPreviewMode,
                            onOpenDetail = { onOpenSimDetail(sim.id) },
                        )
                    }
                }

                // Borderless Bottom Verdict Strip (1dp top hairline only)
                val best = state.bestOfferOverall
                if (best != null) {
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(thickness = 1.dp, color = c.line)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Best usable GB today",
                                color = c.inkMuted,
                                style = SimvaneType.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${best.offer.operatorName} ${formatGb(best.effectiveGb)} GB",
                                    color = c.ink,
                                    style = SimvaneType.bodySemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Text(
                                    text = formatIdrPerGb(best.effectiveIdrPerGb),
                                    color = c.accentInk,
                                    style = SimvaneType.label,
                                    maxLines = 1,
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        PrimaryPillButton(
                            text = "Compare promos",
                            testTag = "btn_verdict_compare",
                            contentDescription = "Compare best usable GB promos",
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            onClick = onCompareBest,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimDeckCard(
    sim: SimAccount,
    cardStyle: SimCardStyle,
    projection: BurnRateProjection?,
    deckMaxGb: Double,
    isPreviewMode: Boolean,
    onOpenDetail: () -> Unit,
) {
    val c = simvaneColors
    val motion = LocalMotionPreset.current
    val feel = rememberFeel()
    val simCornerRadius = 14.dp
    val simChamferCut = 28.dp
    val shape = rememberSimCardShape(cornerRadius = simCornerRadius, chamferCut = simChamferCut)
    val isOff = sim.isEsimOff
    val operatorLabel = sim.operator.labelFor(isPreviewMode)

    // Uniform physical SIM card: tapping opens the Detail modal directly so every SIM card
    // keeps identical height and proportions on the Deck.
    val summaryInteraction = remember { MutableInteractionSource() }
    val summaryPressed by summaryInteraction.collectIsPressedAsState()
    val summaryFocused by summaryInteraction.collectIsFocusedAsState()
    val cardScale by animateFloatAsState(
        targetValue = if (summaryPressed) SimvaneMotion.cardPressScale(motion) else 1f,
        animationSpec = if (summaryPressed) SimvaneMotion.settle() else SimvaneMotion.pop(motion),
        label = "simCardScale_${sim.id}",
    )
    val focusRingColor = c.accentInk

    val baseOuter = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = cardScale
            scaleY = cardScale
        }
        .drawWithContent {
            drawContent()
            if (summaryFocused) {
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = outline,
                    color = focusRingColor,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        .clip(shape)

    val usingRolloverNow = sim.isUsingRolloverNow
    val cardSurfaceColor = cardStyle.finish.surface(c.isDark)
    val cardHeaderColor = cardStyle.finish.header(c.isDark)
    val cardRimColor = if (usingRolloverNow) {
        c.barRollover.copy(alpha = 0.65f)
    } else {
        cardStyle.finish.rim(c.isDark)
    }

    val outerModifier = if (isOff) {
        baseOuter
            .background(Color.Transparent)
            .dashedSimCardBorder(
                color = c.lineStrong,
                cornerRadius = simCornerRadius,
                chamferCut = simChamferCut,
            )
    } else {
        baseOuter
            .background(cardSurfaceColor)
            .simCardBorder(
                color = cardRimColor,
                cornerRadius = simCornerRadius,
                chamferCut = simChamferCut,
                strokeWidth = if (usingRolloverNow) 1.35.dp else 1.dp,
            )
    }

    Column(
        modifier = outerModifier
            .semantics {
                testTag = "card_sim_${sim.id}"
                contentDescription = "$operatorLabel ${sim.roleLabel}, ${formatGb(sim.totalGb)} gigabytes remaining. Tap for details and card style."
                role = Role.Button
            }
            .clickable(
                interactionSource = summaryInteraction,
                indication = null,
                role = Role.Button,
                onClick = {
                    feel(Feel.TAP)
                    onOpenDetail()
                },
            ),
    ) {
        // Fixed-height header strip: hosts Rollover active pill inline so card height stays identical across all SIMs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(if (isOff) Color.Transparent else cardHeaderColor.copy(alpha = 0.82f))
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OperatorDot(operator = sim.operator)
                Text(
                    text = operatorLabel,
                    color = c.ink,
                    style = SimvaneType.sectionTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (usingRolloverNow) {
                    val badgeShape = RoundedCornerShape(6.dp)
                    Row(
                        modifier = Modifier
                            .semantics {
                                testTag = "badge_rollover_active_${sim.id}"
                                contentDescription = "Using rollover quota right now"
                            }
                            .clip(badgeShape)
                            .background(c.barRollover.copy(alpha = 0.16f))
                            .border(1.dp, c.barRollover.copy(alpha = 0.55f), badgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(c.barRollover),
                        )
                        Text(
                            text = "Rollover",
                            color = c.barRollover,
                            style = SimvaneType.caption,
                            maxLines = 1,
                        )
                    }
                } else {
                    Text(
                        text = sim.roleLabel,
                        color = c.inkMuted,
                        style = SimvaneType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sim.isEsimOff) {
                    SimvaneIcon(
                        glyph = SimvaneGlyph.SignalOff,
                        tint = c.warnInk,
                        size = 14.dp,
                    )
                    Text(
                        text = sim.radioBadge,
                        color = c.warnInk,
                        style = SimvaneType.caption,
                        maxLines = 1,
                    )
                } else {
                    Text(
                        text = sim.radioBadge,
                        color = c.inkSoft,
                        style = SimvaneType.monoLabel,
                        maxLines = 1,
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = c.line)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Fixed-height hero row: unobstructed metrics on left + ISO-7816 chip plate on right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = formatGb(sim.totalGb),
                            color = c.ink,
                            style = SimvaneType.displayMetric,
                        )
                        Text(
                            text = "GB",
                            color = c.inkSoft,
                            style = SimvaneType.sectionTitle,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                    Text(
                        text = sim.syncErrorMessage ?: projection?.summaryLabel ?: "${formatGb(sim.dailyBurnGb)} GB/d",
                        color = when {
                            sim.syncErrorMessage != null || projection?.isTightRunway == true -> c.warnInk
                            else -> c.okInk
                        },
                        style = SimvaneType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(12.dp))

                SimContactChipPlate(isEsimOff = isOff, motif = cardStyle.motif)
            }

            SharedQuotaBar(
                buckets = sim.buckets,
                deckMaxGb = deckMaxGb,
                idealRemainingFraction = projection?.idealRemainingFraction,
                gapColor = if (isOff) c.ground else cardSurfaceColor,
                showScaleRuler = true,
                highlightRolloverActive = usingRolloverNow,
            )
            QuotaBreakdownRow(
                buckets = sim.buckets,
                highlightRolloverActive = usingRolloverNow,
                singleLine = true,
            )
        }

        // Flush hairline-ruled 3-column instrument spec strip (first cell indented past 28dp bottom-left SIM chamfer)
        HorizontalDivider(thickness = 1.dp, color = c.line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SimSpecCell(
                label = "Expiry",
                value = "${sim.quotaExpiryDays}d",
                valueColor = c.ink,
                startPadding = 32.dp,
                modifier = Modifier.weight(1.15f),
            )
            VerticalDivider(modifier = Modifier.fillMaxHeight(), thickness = 1.dp, color = c.line)
            SimSpecCell(
                label = "Pulsa",
                value = formatIdr(sim.pulsaIdr),
                valueColor = c.ink,
                modifier = Modifier.weight(1.18f),
            )
            VerticalDivider(modifier = Modifier.fillMaxHeight(), thickness = 1.dp, color = c.line)
            val thirdLabel = if (sim.loyaltyPoints != null) "Points" else "Pulsa-Safe"
            val thirdValue = sim.loyaltyPoints?.toString() ?: if (sim.pulsaSafeLocked) "On" else "Off"
            val thirdColor = if (sim.loyaltyPoints != null) c.ink else if (sim.pulsaSafeLocked) c.okInk else c.warnInk
            SimSpecCell(
                label = thirdLabel,
                value = thirdValue,
                valueColor = thirdColor,
                modifier = Modifier.weight(0.92f),
            )
        }
    }
}

@Composable
private fun DeviceSimConnectCard(
    hasPhonePermission: Boolean,
    unlinkedSims: List<DetectedDeviceSim>,
    isPreviewMode: Boolean,
    onRequestPhonePermission: () -> Unit,
    onLinkSim: (DetectedDeviceSim?) -> Unit,
) {
    val c = simvaneColors
    val shape = RoundedCornerShape(SimvanePalette.ContainerRadius)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { testTag = "card_device_sim_connect" }
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!hasPhonePermission) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Connect active SIMs",
                    color = c.ink,
                    style = SimvaneType.bodySemiBold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinePillButton(
                        text = "Enter number",
                        testTag = "btn_deck_enter_number",
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        onClick = { onLinkSim(null) },
                    )
                    PrimaryPillButton(
                        text = "Detect SIMs",
                        testTag = "btn_deck_detect_sims",
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        onClick = onRequestPhonePermission,
                    )
                }
            }
        } else if (unlinkedSims.isNotEmpty()) {
            Text(
                text = if (isPreviewMode) "Detected on this device" else "Unlinked device SIMs",
                color = c.inkMuted,
                style = SimvaneType.caption,
            )
            unlinkedSims.forEachIndexed { idx, sim ->
                if (idx > 0) {
                    HorizontalDivider(thickness = 1.dp, color = c.line)
                }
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
                        if (sim.operator != null) {
                            OperatorDot(operator = sim.operator)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = sim.carrierLabel,
                                color = c.ink,
                                style = SimvaneType.bodySemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = sim.slotLabel,
                                    color = c.inkMuted,
                                    style = SimvaneType.caption,
                                )
                                Text(
                                    text = sim.roleLabel,
                                    color = if (sim.isDefaultData) c.accentInk else c.inkMuted,
                                    style = SimvaneType.caption,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val linkLabel = "Link ${sim.carrierLabel} (${sim.slotLabel})"
                    if (idx == 0 && isPreviewMode) {
                        PrimaryPillButton(
                            text = "Link",
                            testTag = "btn_link_detected_${sim.slotIndex}",
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            onClick = { onLinkSim(sim) },
                            modifier = Modifier.semantics { contentDescription = linkLabel },
                        )
                    } else {
                        OutlinePillButton(
                            text = "Link",
                            testTag = "btn_link_detected_${sim.slotIndex}",
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            onClick = { onLinkSim(sim) },
                            modifier = Modifier.semantics { contentDescription = linkLabel },
                        )
                    }
                }
            }
        } else if (isPreviewMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "No active SIM detected",
                    color = c.inkSoft,
                    style = SimvaneType.body,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                OutlinePillButton(
                    text = "Link manually",
                    testTag = "btn_deck_link_manual",
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    onClick = { onLinkSim(null) },
                )
            }
        }
    }
}

@Composable
private fun SimSpecCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    startPadding: androidx.compose.ui.unit.Dp = 12.dp,
) {
    val c = simvaneColors
    Column(
        modifier = modifier.padding(start = startPadding, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = c.inkMuted,
            style = SimvaneType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = valueColor,
            style = SimvaneType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
