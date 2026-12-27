package dev.simvane.app

import dev.simvane.app.data.CachedLiveSnapshot
import dev.simvane.app.data.DetectedDeviceSim
import dev.simvane.app.data.DeviceSimScanResult
import dev.simvane.app.data.InMemoryLinkedSessionStore
import dev.simvane.app.data.InMemoryLiveSnapshotCache
import dev.simvane.app.data.InMemorySimvanePrefs
import dev.simvane.app.data.LinkLineStep
import dev.simvane.app.data.LinkedSimRecord
import dev.simvane.app.data.SimHardwareDetector
import dev.simvane.app.data.SimvaneRepository
import dev.simvane.app.data.SimvaneUiState
import dev.simvane.app.data.SyncStatus
import dev.simvane.app.ui.theme.SimCardFinish
import dev.simvane.app.ui.theme.SimCardStyle
import dev.simvane.app.ui.theme.SimChipMotif
import dev.simvane.app.ui.theme.formatGb
import dev.simvane.app.ui.theme.formatIdr
import dev.simvane.app.ui.theme.formatIdrPerGb
import dev.simvane.core.scoring.PromoCategory
import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.scoring.PromoScorer
import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.StackingRule
import dev.simvane.core.telco.AuthStepResult
import dev.simvane.core.telco.BalanceSyncResult
import dev.simvane.core.telco.CheckoutEvent
import dev.simvane.core.telco.CheckoutOrder
import dev.simvane.core.telco.CheckoutUiState
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.OperatorDriver
import dev.simvane.core.telco.OrderStatus
import dev.simvane.core.telco.PaymentMethod
import dev.simvane.core.telco.QuotaCategory
import dev.simvane.core.telco.QuotaDetailItem
import dev.simvane.core.telco.RolloverUsageState
import dev.simvane.core.telco.SessionToken
import dev.simvane.core.telco.SimAccount
import dev.simvane.core.telco.SimRadioState
import dev.simvane.core.telco.SimSyncSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SimvaneUiLogicTest {

    private fun createRepo(): SimvaneRepository = SimvaneRepository(
        prefs = InMemorySimvanePrefs(includeLocalQuota = true),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        prefsDispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun previewFixturesContainZeroBannedCarrierOrCityTerms() {
        val repo = createRepo()
        val state = repo.uiState.value

        // Trigger QRIS preview order generation so orderId & qrPayload are inspected too
        val regionalOffer = state.rankedOffers.first { it.offer.id == "offer_red_regional_20" }
        repo.startCheckout(regionalOffer)
        repo.dispatchCheckout(CheckoutEvent.SetOverwriteAcknowledged(true))
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)
        val qrState = repo.uiState.value.checkoutState as CheckoutUiState.QrAwaitingPayment

        // Also test Line Amber QRIS orderId neutralization
        val amberOffer = state.rankedOffers.first { it.offer.id == "offer_amber_12" }
        repo.startCheckout(amberOffer)
        repo.dispatchCheckout(CheckoutEvent.SetOverwriteAcknowledged(true))
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)
        val amberQrState = repo.uiState.value.checkoutState as CheckoutUiState.QrAwaitingPayment

        val allPublicStrings = buildList {
            add(state.lastSyncedLabel)
            state.sims.forEach { sim ->
                add(sim.id)
                add(sim.operator.labelFor(state.isPreviewMode))
                add(sim.roleLabel)
                add(sim.radioBadge)
                add(sim.simMasaAktifLabel)
                add(sim.lastSyncedLabel)
                add(sim.authProtocolNote)
                sim.syncErrorMessage?.let { add(it) }
            }
            state.allOffers.forEach { offer ->
                add(offer.id)
                add(offer.simId)
                add(offer.operatorName)
                add(offer.title)
                offer.localAreaLabel?.let { add(it) }
                add(offer.fupLabel)
            }
            state.rankedOffers.forEach { scored ->
                add(scored.plainReason)
                add(scored.zoneLabel)
                add(scored.ruleLabel)
            }
            add(qrState.order.orderId)
            qrState.order.qrPayload?.let { add(it) }
            add(amberQrState.order.orderId)
            amberQrState.order.qrPayload?.let { add(it) }
        }

        // Banned real-world carrier, product, and city terms (encoded to verify output surface)
        val bannedTerms = listOf(
            "telkomsel",
            "by.u",
            "im3",
            "indosat",
            "bandung",
            "super seru",
            "yang bikin",
            "freedom",
            "combo sakti",
        )

        val violations = mutableListOf<String>()
        for (value in allPublicStrings) {
            val lower = value.lowercase()
            for (term in bannedTerms) {
                if (lower.contains(term)) {
                    violations.add("Found '$term' in '$value'")
                }
            }
        }
        assertTrue("Censorship violations detected: $violations", violations.isEmpty())
    }

    @Test
    fun localQuotaToggleReRanksRegionalOffer() {
        val repo = createRepo()

        // With local weight ON (0.5x), Regional Plus (15.0 GB @ Rp 22k -> Rp 1.467/GB) ranks ahead of National 12 GB
        val rankedWithLocal = repo.uiState.value.rankedOffers.map { it.offer.id }
        val regionalWithLocal = rankedWithLocal.indexOf("offer_red_regional_20")
        val nationalWithLocal = rankedWithLocal.indexOf("offer_amber_12")
        assertTrue(
            "Expected regional offer to rank ahead of national offer when local weight is ON",
            regionalWithLocal in 0 until nationalWithLocal,
        )

        // Turning local weight OFF drops local quota to 0x (10.0 GB @ Rp 22k -> Rp 2.200/GB)
        repo.toggleIncludeLocal(false)
        assertFalse(repo.uiState.value.includeLocalQuota)

        val rankedWithoutLocal = repo.uiState.value.rankedOffers.map { it.offer.id }
        val regionalWithoutLocal = rankedWithoutLocal.indexOf("offer_red_regional_20")
        val nationalWithoutLocal = rankedWithoutLocal.indexOf("offer_amber_12")
        assertTrue(
            "Expected regional offer to drop below national offer when local weight is OFF",
            regionalWithoutLocal > nationalWithoutLocal,
        )
    }

    @Test
    fun overwriteGateBlocksCheckoutUntilAcknowledgedAndPreservesLocalGbOnActivation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(includeLocalQuota = true),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val initialRedSim = repo.uiState.value.sims.first { it.id == "sim_line_red" }
        val initialLocalGb = initialRedSim.buckets.localGb // 0.9 GB

        val overwriteOffer = repo.uiState.value.rankedOffers.first { it.offer.id == "offer_red_regional_20" }
        assertTrue(overwriteOffer.requiresOverwriteWarning)

        repo.startCheckout(overwriteOffer)
        val initial = repo.uiState.value.checkoutState as CheckoutUiState.Review
        assertTrue(initial.requiresFrictionGate)
        assertFalse(initial.overwriteAcknowledged)
        assertFalse(initial.canProceed)

        // Attempting to proceed before acknowledgement stays blocked in Review
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)
        assertTrue(repo.uiState.value.checkoutState is CheckoutUiState.Review)

        // Acknowledging enables proceed and transitions QRIS checkout into QrAwaitingPayment
        repo.dispatchCheckout(CheckoutEvent.SetOverwriteAcknowledged(true))
        val acked = repo.uiState.value.checkoutState as CheckoutUiState.Review
        assertTrue(acked.canProceed)

        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)
        assertTrue(
            "Expected QrAwaitingPayment after acknowledging QRIS checkout",
            repo.uiState.value.checkoutState is CheckoutUiState.QrAwaitingPayment,
        )

        // Completing payment overwrites mainGb (10.0) while preserving existing localGb (0.9 + 10.0 = 10.9)
        repo.simulateQrisPaymentConfirmed()
        advanceUntilIdle()

        assertTrue(repo.uiState.value.checkoutState is CheckoutUiState.Activated)
        val updatedRedSim = repo.uiState.value.sims.first { it.id == "sim_line_red" }
        assertEquals(10.0, updatedRedSim.buckets.mainGb, 0.001)
        assertEquals(initialLocalGb + 10.0, updatedRedSim.buckets.localGb, 0.001)

        repo.close()
    }

    @Test
    fun manualStatusCheckRecoversTimedOutOrderWithoutCreatingDuplicateOrder() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(includeLocalQuota = true),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val offer = repo.uiState.value.rankedOffers.first { it.offer.id == "offer_blue_18" }
        repo.startCheckout(offer)
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)

        val qrState = repo.uiState.value.checkoutState as CheckoutUiState.QrAwaitingPayment
        val originalOrderId = qrState.order.orderId

        // Simulate timeout -> FailedOrExpired with isTimeoutNoAutoRetry = true
        repo.simulateQrisTimeout()
        val failed = repo.uiState.value.checkoutState as CheckoutUiState.FailedOrExpired
        assertTrue(failed.isTimeoutNoAutoRetry)
        assertEquals(originalOrderId, failed.order?.orderId)

        // Dispatch ManualStatusCheck -> VerifyingCarrier on the exact same orderId
        repo.dispatchCheckout(CheckoutEvent.ManualStatusCheck)
        val verifying = repo.uiState.value.checkoutState as CheckoutUiState.VerifyingCarrier
        assertEquals(originalOrderId, verifying.order.orderId)

        // Verification completes and activates the same order
        advanceUntilIdle()
        val activated = repo.uiState.value.checkoutState as CheckoutUiState.Activated
        assertEquals(originalOrderId, activated.order.orderId)

        repo.close()
    }

    @Test
    fun pulsaRouteSeparatesFromQrisAndSubmitsThroughCreatingOrder() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(includeLocalQuota = true),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
        )
        advanceUntilIdle()

        // Line Amber has Rp 32.000 pulsa and National 12 GB costs Rp 21.000 -> Pulsa eligible
        val amberOffer = repo.uiState.value.rankedOffers.first { it.offer.id == "offer_amber_12" }

        repo.startCheckout(amberOffer)
        val initial = repo.uiState.value.checkoutState as CheckoutUiState.Review
        assertTrue(initial.canPayWithPulsa)

        repo.dispatchCheckout(CheckoutEvent.SelectPaymentMethod(PaymentMethod.PULSA))
        repo.dispatchCheckout(CheckoutEvent.SetOverwriteAcknowledged(true))
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)

        val confirm = repo.uiState.value.checkoutState
        assertTrue(
            "Pulsa checkout must route to PulsaFinalConfirm, never QrAwaitingPayment",
            confirm is CheckoutUiState.PulsaFinalConfirm,
        )

        // Back returns to Review
        repo.dispatchCheckout(CheckoutEvent.BackToReview)
        assertTrue(repo.uiState.value.checkoutState is CheckoutUiState.Review)

        // Re-proceed and confirm Pulsa purchase -> enters CreatingOrder then Activated
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)
        repo.confirmPulsaPurchase()
        assertTrue(
            "Pulsa submission must enter CreatingOrder before carrier verification",
            repo.uiState.value.checkoutState is CheckoutUiState.CreatingOrder,
        )

        advanceUntilIdle()
        val activated = repo.uiState.value.checkoutState as CheckoutUiState.Activated
        assertEquals(PaymentMethod.PULSA, activated.order.paymentMethod)
        val updatedAmber = repo.uiState.value.sims.first { it.id == "sim_line_amber" }
        assertEquals(11_000L, updatedAmber.pulsaIdr)

        repo.close()
    }

    @Test
    fun concurrentSyncNowGuardsAgainstDuplicateSyncsAndResetsCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
        )
        advanceUntilIdle()

        repo.syncNow()
        assertTrue(repo.uiState.value.isSyncing)
        assertEquals(SyncStatus.SYNCING, repo.uiState.value.syncStatus)

        // Second immediate call must be ignored by atomic guard
        repo.syncNow()
        assertTrue(repo.uiState.value.isSyncing)

        advanceTimeBy(600L)
        advanceUntilIdle()

        assertFalse(repo.uiState.value.isSyncing)
        assertEquals(SyncStatus.FRESH, repo.uiState.value.syncStatus)
        assertNotNull(repo.uiState.value.sims.firstOrNull { it.lastSyncedLabel == "Synced just now" })

        repo.close()
    }

    @Test
    fun formattingHelpersProduceCleanIdrGbAndSafePerGbStrings() {
        assertEquals("Rp 25.000", formatIdr(25_000L))
        assertEquals("Rp 0", formatIdr(0L))
        assertEquals("Rp 1.389", formatIdr(1_389L))
        assertEquals("-Rp 9.223.372.036.854.775.808", formatIdr(Long.MIN_VALUE))
        assertEquals("3.2", formatGb(3.2))
        assertEquals("18.0", formatGb(18.0))
        assertEquals("100", formatGb(99.96))
        assertEquals("Rp 1.389/GB", formatIdrPerGb(1388.88))
        assertEquals("—/GB", formatIdrPerGb(1e300))
        assertEquals("—/GB", formatIdrPerGb(Double.POSITIVE_INFINITY))
        assertEquals("—/GB", formatIdrPerGb(Double.NaN))
    }

    @Test
    fun liveSimDetectionOtpLinkSyncReadOnlyGuardAndUnlinkWorkEndToEnd() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryLinkedSessionStore()
        val fakeDetector = object : SimHardwareDetector {
            override fun scan(): DeviceSimScanResult = DeviceSimScanResult(
                permissionGranted = true,
                sims = listOf(
                    DetectedDeviceSim(
                        subscriptionId = 1,
                        slotIndex = 0,
                        isEmbedded = false,
                        isDefaultData = true,
                        carrierLabel = "Line A",
                        operator = Operator.TELKOMSEL,
                        phoneNumberHint = null,
                    ),
                    DetectedDeviceSim(
                        subscriptionId = 2,
                        slotIndex = 1,
                        isEmbedded = true,
                        isDefaultData = false,
                        carrierLabel = "Line B",
                        operator = Operator.IM3,
                        phoneNumberHint = null,
                    ),
                ),
            )
        }

        val fakeDriver = object : OperatorDriver {
            override val operator: Operator = Operator.TELKOMSEL
            override suspend fun requestOtp(msisdn: String): AuthStepResult =
                AuthStepResult.OtpChallengeSent(operator = Operator.TELKOMSEL, referenceId = "auth-1")

            override suspend fun verifyOtp(
                msisdn: String,
                otpCode: String,
                challenge: AuthStepResult.OtpChallengeSent,
            ): AuthStepResult = AuthStepResult.Authenticated(
                SessionToken(
                    simId = msisdn,
                    operator = Operator.TELKOMSEL,
                    accessToken = "live_tok",
                    issuedAtEpochMs = 1_700_000_000_000L,
                    expiresAtEpochMs = 1_700_000_000_000L + 86_400_000L * 14,
                ),
            )

            override suspend fun syncAccount(
                simId: String,
                msisdn: String,
                token: SessionToken,
                radioState: SimRadioState,
                roleLabel: String,
            ): SimSyncSnapshot = SimSyncSnapshot(
                account = SimAccount(
                    id = simId,
                    operator = Operator.TELKOMSEL,
                    roleLabel = roleLabel,
                    msisdn = msisdn,
                    maskedMsisdn = "0812 •••• 7788",
                    radioState = radioState,
                    radioBadge = "SIM 1",
                    buckets = QuotaBuckets(mainGb = 24.5),
                    quotaExpiryDays = 19,
                    simMasaAktifLabel = "2027-02-01",
                    dailyBurnGb = 0.8,
                    cycleProgressFraction = null,
                    pulsaIdr = 35_000L,
                    pulsaSafeLocked = true,
                    tokenDaysRemaining = 14,
                    lastSyncedLabel = "Just now",
                    authProtocolNote = "Live test",
                ),
                offers = listOf(
                    PromoOffer(
                        id = "live-offer-1",
                        simId = simId,
                        operatorCode = Operator.TELKOMSEL.code,
                        operatorName = Operator.TELKOMSEL.displayName,
                        maskedMsisdn = "0812 •••• 7788",
                        title = "Live Offer 20 GB",
                        buckets = QuotaBuckets(mainGb = 20.0),
                        validityDays = 30,
                        priceIdr = 45_000L,
                        stackingRule = StackingRule.STACKS,
                    ),
                ),
            )

            override suspend fun createCheckoutOrder(
                token: SessionToken,
                offerId: String,
                paymentMethod: PaymentMethod,
            ): CheckoutOrder = error("Read-only mode must not invoke live checkout")

            override suspend fun pollOrderStatus(token: SessionToken, order: CheckoutOrder): OrderStatus =
                OrderStatus.ACTIVATED
        }

        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
            hardwareDetector = fakeDetector,
            sessionStore = store,
            drivers = mapOf(Operator.TELKOMSEL to fakeDriver),
        )
        advanceUntilIdle()

        assertTrue(repo.uiState.value.hasPhonePermission)
        assertEquals(2, repo.uiState.value.detectedSims.size)
        assertTrue(repo.uiState.value.isPreviewMode)

        repo.openLinkLineSheet(repo.uiState.value.detectedSims.first())
        repo.updateLinkPhoneInput("081234567788")
        repo.requestLiveOtp()
        advanceUntilIdle()
        assertTrue(repo.uiState.value.linkLineSheet?.step is LinkLineStep.EnterOtp)

        repo.verifyLiveOtp("123456")
        advanceUntilIdle()

        assertFalse(repo.uiState.value.isPreviewMode)
        assertEquals(1, store.loadAll().size)
        assertEquals(1, repo.uiState.value.sims.size)
        assertEquals(24.5, repo.uiState.value.sims.single().buckets.mainGb, 0.001)
        assertEquals(35_000L, repo.uiState.value.sims.single().pulsaIdr)
        assertEquals(1, repo.uiState.value.unlinkedDetectedSims.size)

        // Read-only safety rail in Live Mode must block ProceedFromReview
        repo.startCheckout(repo.uiState.value.rankedOffers.single())
        repo.dispatchCheckout(CheckoutEvent.ProceedFromReview)
        assertTrue(repo.uiState.value.checkoutState is CheckoutUiState.Review)

        // Unlinking the last line restores Preview Mode
        repo.unlinkSim(repo.uiState.value.sims.single().id)
        advanceUntilIdle()
        assertTrue(repo.uiState.value.isPreviewMode)
        assertTrue(store.loadAll().isEmpty())

        repo.close()
    }

    @Test
    fun promoCategoriesFilterRolloverFiveGShortAndPreserveAcrossLocalToggle() {
        val repo = createRepo()

        repo.setPromoCategory(PromoCategory.ROLLOVER)
        val rolloverOffers = repo.uiState.value.filteredOffers
        assertTrue("Expected rollover offers", rolloverOffers.isNotEmpty())
        assertTrue(rolloverOffers.all { PromoCategory.ROLLOVER in it.offer.resolvedCategories() })

        // Toggling local weight must preserve active Rollover category filter
        repo.toggleIncludeLocal(false)
        assertEquals(PromoCategory.ROLLOVER, repo.uiState.value.selectedPromoCategory)
        assertTrue(repo.uiState.value.filteredOffers.all { PromoCategory.ROLLOVER in it.offer.resolvedCategories() })

        // Search by category label ("5g") finds 5G offers
        repo.resetPromoFilters()
        repo.setPromoSearchQuery("5g")
        assertTrue(repo.uiState.value.filteredOffers.any { PromoCategory.FIVE_G in it.offer.resolvedCategories() })

        // Short category returns only < 25d packages
        repo.resetPromoFilters()
        repo.setPromoCategory(PromoCategory.SHORT_BOOST)
        val shortOffers = repo.uiState.value.filteredOffers
        assertTrue(shortOffers.isNotEmpty())
        assertTrue(shortOffers.all { it.offer.validityDays < 25 })

        repo.close()
    }

    @Test
    fun rolloverUsageStateHighlightsActiveDrainReserveAndNoneAccurately() {
        val repo = createRepo()
        val activeRed = repo.uiState.value.sims.first { it.id == "sim_line_red" }
        assertTrue(activeRed.isUsingRolloverNow)
        assertEquals(RolloverUsageState.ACTIVE_NOW, activeRed.rolloverUsageState)

        val untouchedReserve = activeRed.copy(
            operator = Operator.TELKOMSEL,
            quotaDetails = listOf(
                QuotaDetailItem(
                    name = "Rollover Reserve",
                    category = QuotaCategory.ROLLOVER,
                    remainingGb = 4.0,
                    totalGb = 4.0,
                ),
            ),
        )
        assertFalse(untouchedReserve.isUsingRolloverNow)
        assertEquals(RolloverUsageState.IN_RESERVE, untouchedReserve.rolloverUsageState)

        val depletedMain = untouchedReserve.copy(
            buckets = QuotaBuckets(mainGb = 0.0, rolloverGb = 2.5),
        )
        assertTrue(depletedMain.isUsingRolloverNow)

        val noRollover = activeRed.copy(
            buckets = QuotaBuckets(mainGb = 5.0, rolloverGb = 0.0),
            quotaDetails = emptyList(),
        )
        assertEquals(RolloverUsageState.NONE, noRollover.rolloverUsageState)

        // Per-SIM card finish & motif customization persists through SimvanePrefs
        val customPrefs = InMemorySimvanePrefs()
        val styledRepo = SimvaneRepository(
            prefs = customPrefs,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            prefsDispatcher = Dispatchers.Unconfined,
        )
        val customStyle = SimCardStyle(finish = SimCardFinish.SAFFRON, motif = SimChipMotif.COPPER_PCB)
        styledRepo.setSimCardStyle("sim_line_red", customStyle)
        assertEquals(customStyle, styledRepo.uiState.value.cardStylesBySimId["sim_line_red"])
        assertEquals(customStyle, customPrefs.loadCardStyles()["sim_line_red"])
        styledRepo.close()

        repo.close()
    }

    @Test
    fun coldStartHydratesCachedSnapshotAndStreamsFastSimBeforeSlowSimAndOffers() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val now = System.currentTimeMillis()
        val fastToken = SessionToken(
            simId = "6285712345678",
            operator = Operator.IM3,
            accessToken = "im3_tok",
            issuedAtEpochMs = now,
            expiresAtEpochMs = now + 86_400_000L * 10,
        )
        val slowToken = SessionToken(
            simId = "6281234567890",
            operator = Operator.TELKOMSEL,
            accessToken = "tsel_tok",
            issuedAtEpochMs = now,
            expiresAtEpochMs = now + 86_400_000L * 10,
        )
        val records = listOf(
            LinkedSimRecord("6285712345678", Operator.IM3.code, "6285712345678", "Main Data", 1, true, fastToken),
            LinkedSimRecord("6281234567890", Operator.TELKOMSEL.code, "6281234567890", "Backup SIM", 0, false, slowToken),
        )
        val cachedSim = SimAccount(
            id = "6285712345678",
            operator = Operator.IM3,
            roleLabel = "Main Data",
            msisdn = "6285712345678",
            maskedMsisdn = "0857 •••• 5678",
            radioState = SimRadioState.ACTIVE_DATA,
            radioBadge = "eSIM",
            buckets = QuotaBuckets(mainGb = 99.0),
            quotaExpiryDays = 14,
            simMasaAktifLabel = "2027-02-01",
            dailyBurnGb = 0.6,
            cycleProgressFraction = null,
            pulsaIdr = 4_000L,
            pulsaSafeLocked = true,
            tokenDaysRemaining = 10,
            lastSyncedLabel = "Cached",
            authProtocolNote = "Live",
        )
        val cache = InMemoryLiveSnapshotCache(
            CachedLiveSnapshot(
                sims = listOf(cachedSim),
                offers = emptyList(),
                savedAtEpochMs = now - 60_000L,
            ),
        )

        val fastBalanceGate = CompletableDeferred<Unit>()
        val slowBalanceGate = CompletableDeferred<Unit>()
        val slowOffersGate = CompletableDeferred<Unit>()

        val fastDriver = object : OperatorDriver {
            override val operator = Operator.IM3
            override val supportsSplitSync = true
            override suspend fun requestOtp(msisdn: String) = error("unused")
            override suspend fun verifyOtp(msisdn: String, otpCode: String, challenge: AuthStepResult.OtpChallengeSent) = error("unused")
            override suspend fun syncAccount(simId: String, msisdn: String, token: SessionToken, radioState: SimRadioState, roleLabel: String) = error("unused")
            override suspend fun syncBalance(simId: String, msisdn: String, token: SessionToken, radioState: SimRadioState, roleLabel: String): BalanceSyncResult {
                fastBalanceGate.await()
                return BalanceSyncResult(account = cachedSim.copy(buckets = QuotaBuckets(mainGb = 123.4)))
            }
            override suspend fun fetchOffers(simId: String, msisdn: String, token: SessionToken, cookies: Map<String, String>): List<PromoOffer> {
                slowOffersGate.await()
                return listOf(
                    PromoOffer(
                        id = "bg-offer-1",
                        simId = simId,
                        operatorCode = Operator.IM3.code,
                        operatorName = Operator.IM3.displayName,
                        maskedMsisdn = "0857 •••• 5678",
                        title = "Background Offer 50 GB",
                        buckets = QuotaBuckets(mainGb = 50.0),
                        validityDays = 30,
                        priceIdr = 50_000L,
                        stackingRule = StackingRule.STACKS,
                    ),
                )
            }
            override suspend fun createCheckoutOrder(token: SessionToken, offerId: String, paymentMethod: PaymentMethod) = error("unused")
            override suspend fun pollOrderStatus(token: SessionToken, order: CheckoutOrder) = OrderStatus.ACTIVATED
        }

        val slowDriver = object : OperatorDriver {
            override val operator = Operator.TELKOMSEL
            override val supportsSplitSync = true
            override suspend fun requestOtp(msisdn: String) = error("unused")
            override suspend fun verifyOtp(msisdn: String, otpCode: String, challenge: AuthStepResult.OtpChallengeSent) = error("unused")
            override suspend fun syncAccount(simId: String, msisdn: String, token: SessionToken, radioState: SimRadioState, roleLabel: String) = error("unused")
            override suspend fun syncBalance(simId: String, msisdn: String, token: SessionToken, radioState: SimRadioState, roleLabel: String): BalanceSyncResult {
                slowBalanceGate.await()
                return BalanceSyncResult(
                    account = cachedSim.copy(
                        id = simId,
                        operator = Operator.TELKOMSEL,
                        msisdn = msisdn,
                        buckets = QuotaBuckets(mainGb = 15.0),
                    ),
                )
            }
            override suspend fun fetchOffers(simId: String, msisdn: String, token: SessionToken, cookies: Map<String, String>): List<PromoOffer> = emptyList()
            override suspend fun createCheckoutOrder(token: SessionToken, offerId: String, paymentMethod: PaymentMethod) = error("unused")
            override suspend fun pollOrderStatus(token: SessionToken, order: CheckoutOrder) = OrderStatus.ACTIVATED
        }

        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
            sessionStore = InMemoryLinkedSessionStore(records),
            snapshotCache = cache,
            drivers = mapOf(Operator.IM3 to fastDriver, Operator.TELKOMSEL to slowDriver),
        )
        runCurrent()

        // 1. Cold start immediately renders cached 99.0 GB balance before any network call completes!
        assertFalse(repo.uiState.value.isPreviewMode)
        assertEquals(99.0, repo.uiState.value.sims.first { it.id == "6285712345678" }.buckets.mainGb, 0.001)
        assertTrue(repo.uiState.value.isSyncing)

        // 2. Fast SIM streams its updated 123.4 GB balance while slow SIM is still blocked!
        fastBalanceGate.complete(Unit)
        runCurrent()
        assertEquals(123.4, repo.uiState.value.sims.first { it.id == "6285712345678" }.buckets.mainGb, 0.001)
        assertTrue(repo.uiState.value.isSyncing)

        // 3. Once all SIM balances complete, Deck stops syncing even while background offers are still in flight!
        slowBalanceGate.complete(Unit)
        runCurrent()
        assertFalse(repo.uiState.value.isSyncing)
        assertEquals(SyncStatus.FRESH, repo.uiState.value.syncStatus)
        assertEquals(15.0, repo.uiState.value.sims.first { it.id == "6281234567890" }.buckets.mainGb, 0.001)
        assertTrue(repo.uiState.value.allOffers.isEmpty())

        // 4. Background offers merge seamlessly and persist into snapshot cache
        slowOffersGate.complete(Unit)
        runCurrent()
        assertEquals(1, repo.uiState.value.allOffers.size)
        assertEquals("bg-offer-1", cache.load()?.offers?.single()?.id)

        repo.close()
    }

    @Test
    fun qrMatrixEncodesAndDecodesRealQrisPayloadRoundTrip() {
        val payload = "00020101021226660014ID.CO.QRIS.WWW01189360091430000000010215ID10200000000010303UMI5204481453033605405250005802ID5912SIMVANE TEST6009LOCALCITY6304ABCD"
        val matrix = dev.simvane.app.ui.components.buildQrMatrix(payload)
        val n = matrix.size
        assertTrue(n >= 29)
        assertEquals(n, matrix[0].size)

        // Render matrix with 4-module quiet zone and decode back using ZXing QRCodeReader
        val quiet = 4
        val scale = 2
        val dim = (n + quiet * 2) * scale
        val pixels = IntArray(dim * dim) { 0xFFFFFFFF.toInt() }
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (matrix[r][c]) {
                    for (dy in 0 until scale) {
                        for (dx in 0 until scale) {
                            val y = (r + quiet) * scale + dy
                            val x = (c + quiet) * scale + dx
                            pixels[y * dim + x] = 0xFF000000.toInt()
                        }
                    }
                }
            }
        }
        val source = com.google.zxing.RGBLuminanceSource(dim, dim, pixels)
        val bitmap = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source))
        val decoded = com.google.zxing.qrcode.QRCodeReader().decode(bitmap)
        assertEquals(payload, decoded.text)
    }

    @Test
    fun unlinkedDetectedSimsMatchesOneToOneWithoutCrossOperatorCollision() {
        val tselRecord = LinkedSimRecord(
            simId = "6281234567890",
            operatorCode = Operator.TELKOMSEL.code,
            msisdn = "6281234567890",
            roleLabel = "Main Data",
            slotIndex = 0,
            isEmbedded = false,
            token = SessionToken("6281234567890", Operator.TELKOMSEL, "tok", issuedAtEpochMs = 1L, expiresAtEpochMs = 9_999_999_999_999L),
        )
        // Case A: manually linked Telkomsel (slot 0) must NOT hide detected IM3 in slot 0
        val stateCrossOp = SimvaneUiState(
            linkedRecords = listOf(tselRecord),
            detectedSims = listOf(
                DetectedDeviceSim(1, slotIndex = 0, isEmbedded = false, isDefaultData = true, carrierLabel = "IM3", operator = Operator.IM3, phoneNumberHint = null),
            ),
        )
        assertEquals(1, stateCrossOp.unlinkedDetectedSims.size)
        assertEquals(Operator.IM3, stateCrossOp.unlinkedDetectedSims.single().operator)

        // Case B: two detected Telkomsel SIMs (slot 0 & slot 1) with one linked at slot 0 must leave slot 1 unlinked
        val stateDualSameOp = SimvaneUiState(
            linkedRecords = listOf(tselRecord),
            detectedSims = listOf(
                DetectedDeviceSim(1, slotIndex = 0, isEmbedded = false, isDefaultData = true, carrierLabel = "Telkomsel 1", operator = Operator.TELKOMSEL, phoneNumberHint = null),
                DetectedDeviceSim(2, slotIndex = 1, isEmbedded = false, isDefaultData = false, carrierLabel = "Telkomsel 2", operator = Operator.TELKOMSEL, phoneNumberHint = null),
            ),
        )
        assertEquals(1, stateDualSameOp.unlinkedDetectedSims.size)
        assertEquals(1, stateDualSameOp.unlinkedDetectedSims.single().slotIndex)
    }

    @Test
    fun liveReadOnlyGuardBlocksDirectOrderCreatedAndSimulateQrisPayment() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sim = SimAccount(
            id = "6281234567890",
            operator = Operator.TELKOMSEL,
            roleLabel = "Main Data",
            msisdn = "6281234567890",
            maskedMsisdn = "0812 •••• 7890",
            radioState = SimRadioState.ACTIVE_DATA,
            radioBadge = "SIM 1",
            buckets = QuotaBuckets(mainGb = 10.0),
            quotaExpiryDays = 14,
            simMasaAktifLabel = "2027-01-15",
            dailyBurnGb = 0.5,
            cycleProgressFraction = null,
            pulsaIdr = 50_000L,
            pulsaSafeLocked = true,
            tokenDaysRemaining = 20,
            lastSyncedLabel = "Just now",
            authProtocolNote = "Live",
        )
        val offer = PromoOffer(
            id = "live-offer-1",
            simId = sim.id,
            operatorCode = Operator.TELKOMSEL.code,
            operatorName = Operator.TELKOMSEL.displayName,
            maskedMsisdn = sim.maskedMsisdn,
            title = "Live 10 GB",
            buckets = QuotaBuckets(mainGb = 10.0),
            validityDays = 30,
            priceIdr = 25_000L,
            stackingRule = StackingRule.STACKS,
        )
        val scored = PromoScorer.score(offer)
        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            initialState = SimvaneUiState(
                isPreviewMode = false,
                sims = listOf(sim),
                allOffers = listOf(offer),
                rankedOffers = listOf(scored),
                filteredOffers = listOf(scored),
            ),
            prefsDispatcher = dispatcher,
        )

        repo.startCheckout(scored)
        val directOrder = CheckoutOrder(
            orderId = "LIVE-BYPASS",
            operator = Operator.TELKOMSEL,
            offerId = offer.id,
            paymentMethod = PaymentMethod.QRIS,
            status = OrderStatus.AWAITING_PAYMENT,
            amountIdr = 25_000L,
        )
        repo.dispatchCheckout(CheckoutEvent.OrderCreated(directOrder))
        assertTrue(repo.uiState.value.checkoutState is CheckoutUiState.Review)
        repo.simulateQrisPaymentConfirmed()
        advanceUntilIdle()
        assertEquals(10.0, repo.uiState.value.sims.single().buckets.mainGb, 0.001)
        repo.close()
    }

    @Test
    fun unlinkDuringInFlightSyncDoesNotRestoreUnlinkedAccountAndConcurrentLiveSyncCoalesces() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var balanceCalls = 0
        val record = LinkedSimRecord(
            simId = "6281234567890",
            operatorCode = Operator.TELKOMSEL.code,
            msisdn = "6281234567890",
            roleLabel = "Main Data",
            slotIndex = 0,
            isEmbedded = false,
            token = SessionToken("6281234567890", Operator.TELKOMSEL, "tok", issuedAtEpochMs = 1L, expiresAtEpochMs = 9_999_999_999_999L),
        )
        val store = InMemoryLinkedSessionStore(listOf(record))
        val fakeDriver = object : OperatorDriver {
            override val operator: Operator = Operator.TELKOMSEL
            override suspend fun requestOtp(msisdn: String) = error("unused")
            override suspend fun verifyOtp(msisdn: String, otpCode: String, challenge: AuthStepResult.OtpChallengeSent) = error("unused")
            override suspend fun syncAccount(simId: String, msisdn: String, token: SessionToken, radioState: SimRadioState, roleLabel: String) = error("unused")
            override suspend fun syncBalance(
                simId: String,
                msisdn: String,
                token: SessionToken,
                radioState: SimRadioState,
                roleLabel: String,
            ): BalanceSyncResult {
                balanceCalls++
                gate.await()
                return BalanceSyncResult(
                    account = SimAccount(
                        id = simId,
                        operator = Operator.TELKOMSEL,
                        roleLabel = roleLabel,
                        msisdn = msisdn,
                        maskedMsisdn = "0812 •••• 7890",
                        radioState = radioState,
                        radioBadge = "SIM 1",
                        buckets = QuotaBuckets(mainGb = 25.0),
                        quotaExpiryDays = 14,
                        simMasaAktifLabel = "2027-01-15",
                        dailyBurnGb = 0.5,
                        cycleProgressFraction = null,
                        pulsaIdr = 50_000L,
                        pulsaSafeLocked = true,
                        tokenDaysRemaining = 20,
                        lastSyncedLabel = "Just now",
                        authProtocolNote = "Live",
                    ),
                )
            }
            override suspend fun createCheckoutOrder(token: SessionToken, offerId: String, paymentMethod: PaymentMethod) = error("unused")
            override suspend fun pollOrderStatus(token: SessionToken, order: CheckoutOrder) = error("unused")
        }

        val repo = SimvaneRepository(
            prefs = InMemorySimvanePrefs(),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            prefsDispatcher = dispatcher,
            sessionStore = store,
            drivers = mapOf(Operator.TELKOMSEL to fakeDriver),
        )
        runCurrent()
        // Duplicate syncNow() while live sync is in flight must coalesce to 1 driver call
        repo.syncNow()
        runCurrent()
        assertEquals(1, balanceCalls)

        // Unlinking while sync is in flight must switch to preview mode and NOT be overwritten when gate completes
        repo.unlinkSim(record.simId)
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(repo.uiState.value.isPreviewMode)
        assertTrue(repo.uiState.value.linkedRecords.isEmpty())
        assertTrue(repo.uiState.value.sims.none { it.id == record.simId })
        repo.close()
    }
}
