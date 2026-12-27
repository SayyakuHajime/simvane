package dev.simvane.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.simvane.app.data.SimvaneUiState
import dev.simvane.app.ui.components.OperatorDot
import dev.simvane.app.ui.components.OutlinePillButton
import dev.simvane.app.ui.components.PrimaryPillButton
import dev.simvane.app.ui.components.SemanticSwitch
import dev.simvane.app.ui.components.springPressable
import dev.simvane.core.telco.PrefixRouter
import dev.simvane.app.ui.theme.Feel
import dev.simvane.app.ui.theme.LocalMotionPreset
import dev.simvane.app.ui.theme.MotionPreset
import dev.simvane.app.ui.theme.SimvaneMotion
import dev.simvane.app.ui.theme.SimvanePalette
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.SkyThemeMode
import dev.simvane.app.ui.theme.simvaneColors

/**
 * Screen 3 — Feel & Settings (Mode D: Unified Sheet).
 * Single 14dp neutral grouped sheet for motion, Sky theme, high-contrast dock, and haptic feedback.
 */
@Composable
fun FeelScreen(
    state: SimvaneUiState,
    onSelectMotion: (MotionPreset) -> Unit,
    onSelectTheme: (SkyThemeMode) -> Unit,
    onToggleSolidDock: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onRequestPhonePermission: () -> Unit = {},
    onOpenLinkLine: () -> Unit = {},
    onUnlinkSim: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val c = simvaneColors
    val effectiveMotion = LocalMotionPreset.current
    val systemDark = isSystemInDarkTheme()
    val scrollState = rememberScrollState()
    val sheetShape = RoundedCornerShape(SimvanePalette.ContainerRadius)

    val resolvedSystemThemeLabel = if (systemDark) "Carbon" else "Ceramic"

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
        Text(
            text = "Feel",
            color = c.ink,
            style = SimvaneType.screenTitle,
            modifier = Modifier.semantics { heading() },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(c.surface)
                .border(1.dp, c.line, sheetShape),
        ) {
            // 1. Button & dock motion
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Button & dock motion",
                    color = c.ink,
                    style = SimvaneType.sectionTitle,
                )
                if (effectiveMotion == MotionPreset.CALM && state.motionPreset != MotionPreset.CALM) {
                    Text(
                        text = "System animations off, using Calm",
                        color = c.inkMuted,
                        style = SimvaneType.caption,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MotionPreset.entries.forEach { preset ->
                        SegmentedOptionPill(
                            label = preset.label,
                            isSelected = state.motionPreset == preset,
                            testTag = "motion_${preset.name.lowercase()}",
                            onClick = { onSelectMotion(preset) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = c.line)

            // 2. Sky theme
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Theme",
                    color = c.ink,
                    style = SimvaneType.sectionTitle,
                )
                if (state.skyTheme == SkyThemeMode.SYSTEM) {
                    Text(
                        text = "Following system ($resolvedSystemThemeLabel)",
                        color = c.inkMuted,
                        style = SimvaneType.caption,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SkyThemeMode.entries.forEach { mode ->
                        SegmentedOptionPill(
                            label = mode.label,
                            isSelected = state.skyTheme == mode,
                            testTag = "theme_${mode.name.lowercase()}",
                            onClick = { onSelectTheme(mode) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = c.line)

            // 3. High-contrast dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "High-contrast dock",
                    color = c.ink,
                    style = SimvaneType.sectionTitle,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                SemanticSwitch(
                    checked = state.solidDock,
                    onCheckedChange = onToggleSolidDock,
                    contentDescription = "High-contrast bottom dock",
                    testTag = "switch_solid_dock",
                )
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = c.line)

            // 4. Haptic feedback
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Haptic feedback",
                        color = c.ink,
                        style = SimvaneType.sectionTitle,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    SemanticSwitch(
                        checked = state.hapticsEnabled,
                        onCheckedChange = onToggleHaptics,
                        contentDescription = "Enable haptic feedback",
                        testTag = "switch_haptics",
                    )
                }

                AnimatedVisibility(
                    visible = state.hapticsEnabled,
                    enter = expandVertically(animationSpec = SimvaneMotion.settle()) + fadeIn(SimvaneMotion.settle()),
                    exit = shrinkVertically(animationSpec = SimvaneMotion.settle()) + fadeOut(SimvaneMotion.settle()),
                ) {
                    // 2x2 grid so CONFIRM never wraps or truncates on 360dp / large fonts
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Feel.entries.chunked(2).forEach { rowDetents ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowDetents.forEach { detent ->
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .minimumInteractiveComponentSize()
                                            .semantics {
                                                testTag = "haptic_${detent.name.lowercase()}"
                                                contentDescription = "Test ${detent.name.lowercase()} haptic"
                                                role = Role.Button
                                            }
                                            // `springPressable` fires `detent` once; empty onClick prevents double buzz
                                            .springPressable(
                                                haptic = detent,
                                                focusShape = CircleShape,
                                                onClick = {},
                                            )
                                            .clip(CircleShape)
                                            .border(1.dp, c.lineStrong, CircleShape)
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = detent.name.lowercase().replaceFirstChar { it.uppercase() },
                                            color = c.inkSoft,
                                            style = SimvaneType.label,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = c.line)

            // 5. Connected lines
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Connected lines",
                        color = c.ink,
                        style = SimvaneType.sectionTitle,
                    )
                    Text(
                        text = if (state.isPreviewMode) "Preview" else "${state.linkedRecords.size} live",
                        color = if (state.isPreviewMode) c.inkMuted else c.okInk,
                        style = SimvaneType.caption,
                    )
                }

                if (state.linkedRecords.isEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!state.hasPhonePermission) {
                            OutlinePillButton(
                                text = "Detect SIMs",
                                testTag = "btn_feel_detect_sims",
                                onClick = onRequestPhonePermission,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        PrimaryPillButton(
                            text = "Link SIM",
                            testTag = "btn_feel_link_sim",
                            onClick = onOpenLinkLine,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    state.linkedRecords.forEach { rec ->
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
                                OperatorDot(operator = rec.operator)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = rec.operator.displayName,
                                        color = c.ink,
                                        style = SimvaneType.bodySemiBold,
                                    )
                                    Text(
                                        text = PrefixRouter.maskMsisdn(rec.msisdn),
                                        color = c.inkMuted,
                                        style = SimvaneType.monoLabel,
                                    )
                                }
                            }
                            OutlinePillButton(
                                text = "Unlink",
                                testTag = "btn_unlink_${rec.simId}",
                                onClick = { onUnlinkSim(rec.simId) },
                                modifier = Modifier.semantics {
                                    contentDescription = "Unlink ${rec.operator.displayName} ${PrefixRouter.maskMsisdn(rec.msisdn)}"
                                },
                            )
                        }
                    }
                    OutlinePillButton(
                        text = "Link another line",
                        testTag = "btn_feel_add_line",
                        onClick = onOpenLinkLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedOptionPill(
    label: String,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = simvaneColors
    val bg by animateColorAsState(
        targetValue = if (isSelected) c.navIndicatorBg else c.surfaceAlt,
        animationSpec = SimvaneMotion.settle(),
        label = "segBg",
    )
    val fg by animateColorAsState(
        targetValue = if (isSelected) c.navIndicatorInk else c.inkSoft,
        animationSpec = SimvaneMotion.settle(),
        label = "segFg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) c.accentInk.copy(alpha = 0.55f) else c.line,
        animationSpec = SimvaneMotion.settle(),
        label = "segBorder",
    )

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                this.testTag = testTag
                this.selected = isSelected
                this.stateDescription = if (isSelected) "Selected" else "Not selected"
                this.role = Role.RadioButton
                this.contentDescription = label
            }
            .springPressable(haptic = Feel.TICK, role = Role.RadioButton, focusShape = CircleShape, onClick = onClick)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = fg,
            style = SimvaneType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
