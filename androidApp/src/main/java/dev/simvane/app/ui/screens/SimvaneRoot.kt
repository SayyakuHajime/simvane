package dev.simvane.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import dev.simvane.app.data.SimvaneRepository
import dev.simvane.app.data.SimvaneTab
import dev.simvane.app.data.SimvaneUiState
import dev.simvane.app.ui.components.GlassTabItem
import dev.simvane.app.ui.components.GlassTabs
import dev.simvane.app.ui.components.SimvaneGlyph
import dev.simvane.app.ui.theme.SimCardStyle
import dev.simvane.app.ui.theme.SimvaneMotion
import dev.simvane.app.ui.theme.SimvaneTheme
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.simvaneColors
import dev.simvane.core.telco.CheckoutUiState

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SimvaneRoot(
    state: SimvaneUiState,
    repository: SimvaneRepository,
    onRequestPhonePermission: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tabItems = remember {
        listOf(
            GlassTabItem(id = SimvaneTab.DECK.id, label = SimvaneTab.DECK.label, glyph = SimvaneGlyph.Deck),
            GlassTabItem(id = SimvaneTab.PROMOS.id, label = SimvaneTab.PROMOS.label, glyph = SimvaneGlyph.Promos),
            GlassTabItem(id = SimvaneTab.FEEL.id, label = SimvaneTab.FEEL.label, glyph = SimvaneGlyph.Feel),
        )
    }

    BackHandler(enabled = state.activeTab != SimvaneTab.DECK) {
        repository.selectTab(SimvaneTab.DECK)
    }

    SimvaneTheme(
        themeMode = state.skyTheme,
        motionPreset = state.motionPreset,
        solidDock = state.solidDock,
        hapticsEnabled = state.hapticsEnabled,
    ) {
        val c = simvaneColors
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        Box(
            modifier = modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .background(c.ground)
                .statusBarsPadding(),
        ) {
            AnimatedContent(
                targetState = state.activeTab,
                transitionSpec = {
                    fadeIn(animationSpec = SimvaneMotion.settle()) togetherWith
                        fadeOut(animationSpec = SimvaneMotion.settle())
                },
                label = "tabTransition",
                modifier = Modifier.fillMaxSize(),
            ) { tab ->
                when (tab) {
                    SimvaneTab.DECK -> DeckScreen(
                        state = state,
                        onSync = repository::syncNow,
                        onOpenSimDetail = repository::openSimDetail,
                        onOpenEsimGuide = repository::openEsimGuide,
                        onCompareBest = { repository.openPromosForOperator(null) },
                        onRequestPhonePermission = onRequestPhonePermission,
                        onOpenLinkLine = repository::openLinkLineSheet,
                    )

                    SimvaneTab.PROMOS -> PromosScreen(
                        state = state,
                        onSelectFilter = repository::setPromoFilter,
                        onSearchQueryChange = repository::setPromoSearchQuery,
                        onSelectCategory = repository::setPromoCategory,
                        onResetFilters = repository::resetPromoFilters,
                        onToggleIncludeLocal = repository::toggleIncludeLocal,
                        onToggleOfferExpand = repository::toggleOfferExpanded,
                        onStartCheckout = repository::startCheckout,
                    )

                    SimvaneTab.FEEL -> FeelScreen(
                        state = state,
                        onSelectMotion = repository::setMotionPreset,
                        onSelectTheme = repository::setSkyTheme,
                        onToggleSolidDock = repository::setSolidDock,
                        onToggleHaptics = repository::setHapticsEnabled,
                        onRequestPhonePermission = onRequestPhonePermission,
                        onOpenLinkLine = { repository.openLinkLineSheet(null) },
                        onUnlinkSim = repository::unlinkSim,
                    )
                }
            }

            // Eased 4-stop bottom gradient scrim sized to 88dp + navBottom
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(88.dp + navBottom)
                    .background(
                        Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.35f to c.ground.copy(alpha = 0.55f),
                            0.72f to c.ground.copy(alpha = 0.92f),
                            1.00f to c.ground,
                        ),
                    ),
            )

            // Floating toast pill above dock with Polite liveRegion announcement
            val lastToast = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            if (state.toastMessage != null) {
                lastToast.value = state.toastMessage
            }
            AnimatedVisibility(
                visible = state.toastMessage != null,
                enter = fadeIn(SimvaneMotion.settle()) + slideInVertically(SimvaneMotion.settle()) { it / 2 },
                exit = fadeOut(SimvaneMotion.settle()) + slideOutVertically(SimvaneMotion.settle()) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 82.dp, start = 20.dp, end = 20.dp),
            ) {
                val msg = state.toastMessage ?: lastToast.value
                Box(
                    modifier = Modifier
                        .semantics {
                            testTag = "simvane_toast"
                            liveRegion = LiveRegionMode.Polite
                        }
                        .clip(CircleShape)
                        .background(c.surface)
                        .border(1.dp, c.lineStrong, CircleShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = msg,
                        color = c.ink,
                        style = SimvaneType.label,
                    )
                }
            }

            // Material 3 Expressive Icon-Only Floating Navigation Bar
            GlassTabs(
                items = tabItems,
                selectedIndex = state.activeTab.ordinal,
                onSelect = { idx ->
                    val target = SimvaneTab.entries.getOrNull(idx) ?: SimvaneTab.DECK
                    repository.selectTab(target)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp),
            )
        }

        // Modal Bottom Sheets
        val detailSim = state.detailSim
        if (detailSim != null) {
            SecondarySimDetailSheet(
                sim = detailSim,
                cardStyle = state.cardStylesBySimId[detailSim.id] ?: SimCardStyle(),
                projection = state.projectionsBySimId[detailSim.id],
                usageSummary = state.usageBySimId[detailSim.id],
                deckMaxGb = state.deckMaxGb,
                isPreviewMode = state.isPreviewMode,
                onDismiss = repository::dismissSimDetail,
                onRelink = { repository.relinkLine(detailSim) },
                onUpdateCardStyle = { style -> repository.setSimCardStyle(detailSim.id, style) },
                onOpenPromos = { op -> repository.openPromosForOperator(op) },
                onOpenEsimGuide = repository::openEsimGuide,
            )
        }

        val esimGuideSim = state.esimGuideSim
        if (esimGuideSim != null) {
            EsimSwitchGuideSheet(
                sim = esimGuideSim,
                isPreviewMode = state.isPreviewMode,
                onDismiss = repository::dismissEsimGuide,
                onToast = repository::showToast,
            )
        }

        val checkout = state.checkoutState
        if (checkout != null) {
            val checkoutSimId = when (checkout) {
                is CheckoutUiState.Review -> checkout.targetSim.id
                is CheckoutUiState.PulsaFinalConfirm -> checkout.targetSim.id
                is CheckoutUiState.CreatingOrder -> checkout.targetSim.id
                is CheckoutUiState.QrAwaitingPayment -> checkout.scoredOffer.offer.simId
                is CheckoutUiState.VerifyingCarrier -> checkout.scoredOffer.offer.simId
                is CheckoutUiState.Activated -> checkout.scoredOffer.offer.simId
                is CheckoutUiState.FailedOrExpired -> checkout.scoredOffer.offer.simId
            }
            val checkoutTargetSim = state.sims.firstOrNull { it.id == checkoutSimId }

            CheckoutSheet(
                state = checkout,
                targetSim = checkoutTargetSim,
                isPreviewMode = state.isPreviewMode,
                onDismiss = repository::dismissCheckout,
                onDispatch = repository::dispatchCheckout,
                onConfirmPulsa = repository::confirmPulsaPurchase,
                onSimulateQrisPaid = repository::simulateQrisPaymentConfirmed,
                onSimulateQrisTimeout = repository::simulateQrisTimeout,
                onToast = repository::showToast,
            )
        }

        val linkSheet = state.linkLineSheet
        if (linkSheet != null) {
            LinkLineSheet(
                state = linkSheet,
                detectedSims = state.detectedSims,
                hasPhonePermission = state.hasPhonePermission,
                onDismiss = repository::dismissLinkLineSheet,
                onRequestPhonePermission = onRequestPhonePermission,
                onSelectDetectedSim = repository::selectDetectedSimForLink,
                onSelectOperator = repository::selectLinkOperator,
                onPhoneChange = repository::updateLinkPhoneInput,
                onRequestOtp = repository::requestLiveOtp,
                onVerifyOtp = repository::verifyLiveOtp,
                onResetToPhone = repository::resetLinkToPhoneStep,
            )
        }
    }
}
