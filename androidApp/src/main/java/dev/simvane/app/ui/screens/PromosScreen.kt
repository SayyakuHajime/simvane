package dev.simvane.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.simvane.app.data.SimvaneUiState
import dev.simvane.app.ui.components.OperatorDot
import dev.simvane.app.ui.components.OutlinePillButton
import dev.simvane.app.ui.components.PrimaryPillButton
import dev.simvane.app.ui.components.QuotaBreakdownRow
import dev.simvane.app.ui.components.SimvaneGlyph
import dev.simvane.app.ui.components.SimvaneIcon
import dev.simvane.app.ui.components.springPressable
import dev.simvane.app.ui.theme.DarkSkyColors
import dev.simvane.app.ui.theme.Feel
import dev.simvane.app.ui.theme.LightSkyColors
import dev.simvane.app.ui.theme.SimvaneMotion
import dev.simvane.app.ui.theme.SimvanePalette
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.formatGb
import dev.simvane.app.ui.theme.formatIdr
import dev.simvane.app.ui.theme.formatIdrPerGb
import dev.simvane.app.ui.theme.rememberFeel
import dev.simvane.app.ui.theme.simvaneColors
import dev.simvane.core.scoring.PromoCategory
import dev.simvane.core.scoring.ScoredOffer
import dev.simvane.core.telco.Operator

/**
 * Screen 2 — Promos (Mode D: Unified Sheet with Progressive Disclosure).
 * Clean resting visual hierarchy: leads strictly with Usable GB, Rp/effective GB, title, and Buy CTA;
 * extra breakdown (headline vs usable, stacking rule, FUP, plain reason, target number) lives inside
 * an inline detail dropdown per row.
 */
@Composable
fun PromosScreen(
    state: SimvaneUiState,
    onSelectFilter: (Operator?) -> Unit,
    onSearchQueryChange: (String) -> Unit = {},
    onSelectCategory: (PromoCategory?) -> Unit = {},
    onResetFilters: () -> Unit = { onSelectFilter(null) },
    onToggleIncludeLocal: (Boolean) -> Unit,
    onToggleOfferExpand: (String) -> Unit = {},
    onStartCheckout: (ScoredOffer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = simvaneColors
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp)
            .navigationBarsPadding()
            .padding(bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header + Buy Again pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Promos",
                color = c.ink,
                style = SimvaneType.screenTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )

            val buyAgain = state.buyAgainOffer
            if (buyAgain != null) {
                Spacer(Modifier.width(12.dp))
                OutlinePillButton(
                    text = "Buy ${formatGb(buyAgain.effectiveGb)} GB",
                    testTag = "btn_buy_again",
                    contentDescription = "Buy again ${buyAgain.offer.title}",
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    onClick = { onStartCheckout(buyAgain) },
                )
            }
        }

        // Compact Search
        OutlinedTextField(
            value = state.promoSearchQuery,
            onValueChange = onSearchQueryChange,
            singleLine = true,
            placeholder = { Text("Search rollover, 5G, packages…", style = SimvaneType.body, color = c.inkMuted) },
            textStyle = SimvaneType.body.copy(color = c.ink),
            shape = RoundedCornerShape(SimvanePalette.ContainerRadius),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = c.accentInk,
                unfocusedBorderColor = c.lineStrong,
                cursorColor = c.accentInk,
                focusedTextColor = c.ink,
                unfocusedTextColor = c.ink,
                focusedContainerColor = c.surface,
                unfocusedContainerColor = c.surface,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { testTag = "input_promo_search" },
        )

        // Category rail (primary filter: Rollover, 5G, Stacks, 30d, Short + present extras)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChipPill(
                label = "All",
                operator = null,
                accentDot = null,
                isSelected = state.selectedPromoCategory == null,
                testTag = "category_filter_all",
                onClick = { onSelectCategory(null) },
            )
            state.visiblePromoCategories.forEach { cat ->
                val isSelected = state.selectedPromoCategory == cat
                val dotPalette = if (isSelected) {
                    if (c.isDark) LightSkyColors else DarkSkyColors
                } else {
                    c
                }
                val dotColor = when (cat) {
                    PromoCategory.ROLLOVER -> dotPalette.barRollover
                    PromoCategory.FIVE_G -> dotPalette.barFiveG
                    PromoCategory.LOCAL_DEAL -> dotPalette.barLocal
                    PromoCategory.APP_STREAM -> dotPalette.barApp
                    PromoCategory.NIGHT -> dotPalette.barNight
                    else -> null
                }
                FilterChipPill(
                    label = cat.label,
                    operator = null,
                    accentDot = dotColor,
                    isSelected = isSelected,
                    testTag = "category_filter_${cat.name.lowercase()}",
                    onClick = { onSelectCategory(cat) },
                )
            }
        }

        // Secondary compact strip: Line filter + inline Local 50% toggle chip (eliminates bulky extra row)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChipPill(
                label = "All lines",
                operator = null,
                accentDot = null,
                isSelected = state.selectedOperatorFilter == null,
                testTag = "filter_all",
                compact = true,
                onClick = { onSelectFilter(null) },
            )
            Operator.entries.filter { op ->
                state.isPreviewMode || state.linkedRecords.any { it.operator == op } ||
                    state.allOffers.any { it.operatorCode == op.code }
            }.forEach { op ->
                FilterChipPill(
                    label = op.labelFor(state.isPreviewMode),
                    operator = op,
                    accentDot = null,
                    isSelected = state.selectedOperatorFilter == op,
                    testTag = "filter_${op.code}",
                    compact = true,
                    onClick = { onSelectFilter(op) },
                )
            }
            // Inline Local quota 50% weight toggle pill
            FilterChipPill(
                label = if (state.includeLocalQuota) "Local 50%" else "Local off",
                operator = null,
                accentDot = if (state.includeLocalQuota) c.barLocal else null,
                isSelected = false,
                isToggle = true,
                isChecked = state.includeLocalQuota,
                testTag = "switch_local_weight",
                compact = true,
                onClick = { onToggleIncludeLocal(!state.includeLocalQuota) },
            )
        }

        // Unified Grouped Offer Sheet (clean 2-line resting rows + tap-to-expand inline detail dropdown)
        val sheetShape = RoundedCornerShape(SimvanePalette.ContainerRadius)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(c.surface)
                .border(1.dp, c.line, sheetShape),
        ) {
            if (state.filteredOffers.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val isColdSyncing = state.isSyncing && state.allOffers.isEmpty()
                    Text(
                        text = if (isColdSyncing) "Syncing offers…" else "No offers match this filter.",
                        color = c.inkMuted,
                        style = SimvaneType.body,
                    )
                    val hasActiveFilters = state.selectedOperatorFilter != null ||
                        state.promoSearchQuery.isNotBlank() ||
                        state.selectedPromoCategory != null
                    if (hasActiveFilters) {
                        OutlinePillButton(
                            text = "Reset filters",
                            testTag = "btn_reset_filter",
                            onClick = onResetFilters,
                        )
                    }
                }
            } else {
                state.filteredOffers.forEachIndexed { index, scored ->
                    val isTopInView = index == 0
                    val isExpanded = scored.offer.id in state.expandedOfferIds
                    PromoOfferRow(
                        scored = scored,
                        isPreviewMode = state.isPreviewMode,
                        isTopPick = isTopInView,
                        expanded = isExpanded,
                        onToggleExpand = { onToggleOfferExpand(scored.offer.id) },
                        onBuy = { onStartCheckout(scored) },
                    )
                    if (index < state.filteredOffers.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = c.line,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    operator: Operator?,
    accentDot: Color? = null,
    isSelected: Boolean,
    testTag: String,
    compact: Boolean = false,
    isToggle: Boolean = false,
    isChecked: Boolean = false,
    onClick: () -> Unit,
) {
    val c = simvaneColors
    val bg = if (isSelected) c.actionBg else c.surface
    val fg = if (isSelected) c.actionInk else c.inkSoft
    val borderColor = if (isSelected) c.actionBg else c.lineStrong
    val vPad = if (compact) 7.dp else 10.dp
    val hPad = if (compact) 11.dp else 14.dp
    val pillRole = if (isToggle) Role.Switch else Role.Tab

    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = if (compact) 36.dp else 44.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.role = pillRole
                if (isToggle) {
                    this.toggleableState = androidx.compose.ui.state.ToggleableState(isChecked)
                    this.stateDescription = if (isChecked) "On" else "Off"
                    this.contentDescription = "Include local quota at 50 percent weight"
                } else {
                    this.selected = isSelected
                    this.stateDescription = if (isSelected) "Selected" else "Not selected"
                    this.contentDescription = "Filter promos by $label"
                }
            }
            .springPressable(haptic = Feel.TICK, role = pillRole, focusShape = CircleShape, onClick = onClick)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = hPad, vertical = vPad),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (operator != null) {
            OperatorDot(operator = operator, inverted = isSelected)
        } else if (accentDot != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(accentDot),
            )
        }
        Text(
            text = label,
            color = fg,
            style = if (compact) SimvaneType.caption else SimvaneType.label,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromoOfferRow(
    scored: ScoredOffer,
    isPreviewMode: Boolean,
    isTopPick: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onBuy: () -> Unit,
) {
    val c = simvaneColors
    val feel = rememberFeel()
    val offer = scored.offer
    val operator = Operator.entries.firstOrNull { it.code == offer.operatorCode } ?: Operator.TELKOMSEL
    val operatorLabel = operator.labelFor(isPreviewMode)
    val resolvedCategories = offer.resolvedCategories()
    val headlineDiffers = kotlin.math.abs(offer.buckets.headlineGb - scored.effectiveGb) > 0.05

    Column(modifier = Modifier.fillMaxWidth()) {
        // Resting row: strict 2-level hierarchy (left = expandable summary, right = Buy pill; zero nested clickables)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        testTag = "promo_row_${offer.id}"
                        stateDescription = if (expanded) "Details expanded" else "Details collapsed"
                        role = Role.Button
                        contentDescription = "${offer.title}, ${formatGb(scored.effectiveGb)} gigabytes usable, ${formatIdrPerGb(scored.effectiveIdrPerGb)}. Tap for details."
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            feel(Feel.TAP)
                            onToggleExpand()
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                // Level 1 (Hero): Usable GB + Rp/GB + optional Best tag
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${formatGb(scored.effectiveGb)} GB",
                        color = c.ink,
                        style = SimvaneType.sectionTitle,
                    )
                    Text(
                        text = formatIdrPerGb(scored.effectiveIdrPerGb),
                        color = c.accentInk,
                        style = SimvaneType.bodySemiBold,
                    )
                    if (isTopPick) {
                        Text(
                            text = "Best",
                            color = c.okInk,
                            style = SimvaneType.caption,
                        )
                    }
                }

                // Level 2 (Quiet context): Line dot + title + duration + exception-only Rollover/Warning + expand chevron
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OperatorDot(operator = operator)
                    Text(
                        text = offer.title,
                        color = c.inkSoft,
                        style = SimvaneType.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = "${offer.validityDays}d",
                        color = c.inkMuted,
                        style = SimvaneType.caption,
                        maxLines = 1,
                    )
                    if (PromoCategory.ROLLOVER in resolvedCategories) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(c.barRollover),
                        )
                    }
                    if (scored.requiresOverwriteWarning) {
                        SimvaneIcon(glyph = SimvaneGlyph.Warning, tint = c.warnInk, size = 12.dp)
                    }
                    SimvaneIcon(
                        glyph = if (expanded) SimvaneGlyph.ChevronUp else SimvaneGlyph.ChevronDown,
                        tint = c.inkMuted,
                        size = 14.dp,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            if (isTopPick) {
                PrimaryPillButton(
                    text = formatIdr(offer.priceIdr),
                    testTag = "btn_buy_${offer.id}",
                    contentDescription = "Buy ${offer.title} for ${formatIdr(offer.priceIdr)}",
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    onClick = onBuy,
                )
            } else {
                OutlinePillButton(
                    text = formatIdr(offer.priceIdr),
                    testTag = "btn_buy_${offer.id}",
                    contentDescription = "Buy ${offer.title} for ${formatIdr(offer.priceIdr)}",
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    onClick = onBuy,
                )
            }
        }

        // Progressive-disclosure inline detail dropdown (keeps comparison list visible)
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = SimvaneMotion.settle()) + fadeIn(SimvaneMotion.settle()),
            exit = shrinkVertically(animationSpec = SimvaneMotion.settle()) + fadeOut(SimvaneMotion.settle()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.surfaceAlt)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuotaBreakdownRow(buckets = offer.buckets)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = operatorLabel,
                        color = c.ink,
                        style = SimvaneType.caption,
                    )
                    if (PromoCategory.ROLLOVER in resolvedCategories) {
                        Text(
                            text = "Rollover",
                            color = c.barRollover,
                            style = SimvaneType.caption,
                        )
                    }
                    if (PromoCategory.FIVE_G in resolvedCategories) {
                        Text(
                            text = "5G",
                            color = c.barFiveG,
                            style = SimvaneType.caption,
                        )
                    }
                    Text(
                        text = scored.ruleLabel,
                        color = if (scored.requiresOverwriteWarning) c.warnInk else c.inkSoft,
                        style = SimvaneType.caption,
                    )
                    Text(
                        text = scored.zoneLabel,
                        color = c.inkSoft,
                        style = SimvaneType.caption,
                    )
                    Text(
                        text = offer.fupLabel,
                        color = c.inkSoft,
                        style = SimvaneType.caption,
                    )
                }

                Text(
                    text = scored.plainReason,
                    color = c.inkMuted,
                    style = SimvaneType.caption,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val reg = offer.regularPriceIdr
                    val savings = scored.savingsPercent
                    val priceNote = when {
                        reg != null && savings != null && savings > 0 ->
                            "Was ${formatIdr(reg)} (-$savings%)"
                        headlineDiffers ->
                            "Headline ${formatGb(offer.buckets.headlineGb)} GB"
                        else ->
                            "${offer.validityDays} days validity"
                    }
                    Text(
                        text = priceNote,
                        color = if (savings != null && savings > 0) c.okInk else c.inkMuted,
                        style = SimvaneType.caption,
                    )
                    Text(
                        text = offer.maskedMsisdn,
                        color = c.inkMuted,
                        style = SimvaneType.monoLabel,
                    )
                }
            }
        }
    }
}
