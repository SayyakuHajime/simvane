package dev.simvane.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.simvane.app.ui.theme.MotionPreset
import dev.simvane.app.ui.theme.SimCardStyle
import dev.simvane.app.ui.theme.SkyThemeMode
import dev.simvane.core.scoring.BurnRateCalculator
import dev.simvane.core.scoring.BurnRateProjection
import dev.simvane.core.scoring.PromoCategory
import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.scoring.PromoScorer
import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.ScoredOffer
import dev.simvane.core.scoring.ScoringWeights
import dev.simvane.core.scoring.StackingRule
import dev.simvane.core.telco.AuthStepResult
import dev.simvane.core.telco.ByuDriver
import dev.simvane.core.telco.CheckoutEvent
import dev.simvane.core.telco.CheckoutOrder
import dev.simvane.core.telco.CheckoutStateMachine
import dev.simvane.core.telco.CheckoutUiState
import dev.simvane.core.telco.HttpTransport
import dev.simvane.core.telco.IndosatDriver
import dev.simvane.core.telco.OkHttpTransport
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.OperatorDriver
import dev.simvane.core.telco.OrderStatus
import dev.simvane.core.telco.PaymentMethod
import dev.simvane.core.telco.PrefixRouter
import dev.simvane.core.telco.QuotaCategory
import dev.simvane.core.telco.QuotaDetailItem
import dev.simvane.core.telco.SessionVault
import dev.simvane.core.telco.SimAccount
import dev.simvane.core.telco.SimRadioState
import dev.simvane.core.telco.TelcoAuthExpiredException
import dev.simvane.core.telco.TelkomselDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class SimvaneTab(val id: String, val label: String) {
    DECK("deck", "Deck"),
    PROMOS("promos", "Promos"),
    FEEL("feel", "Feel"),
}

enum class SyncStatus {
    LOADING,
    FRESH,
    SYNCING,
    OFFLINE_STALE,
    PARTIAL_ERROR,
}

interface SimvanePrefs {
    var skyTheme: SkyThemeMode
    var motionPreset: MotionPreset
    var solidDock: Boolean
    var hapticsEnabled: Boolean
    var includeLocalQuota: Boolean
    fun loadCardStyles(): Map<String, SimCardStyle> = emptyMap()
    fun saveCardStyle(simId: String, style: SimCardStyle) {}
}

/**
 * Lazy SharedPreferences wrapper — opening the underlying XML file is deferred until
 * the first IO-dispatched read/write so `MainActivity.onCreate` performs zero disk I/O.
 */
class AndroidSimvanePrefs private constructor(
    private val appContext: Context,
) : SimvanePrefs {
    private val prefs: SharedPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override var skyTheme: SkyThemeMode
        get() = runCatching {
            SkyThemeMode.valueOf(prefs.getString(KEY_SKY_THEME, SkyThemeMode.DARK.name) ?: SkyThemeMode.DARK.name)
        }.getOrDefault(SkyThemeMode.DARK)
        set(value) {
            prefs.edit { putString(KEY_SKY_THEME, value.name) }
        }

    override var motionPreset: MotionPreset
        get() = runCatching {
            MotionPreset.valueOf(prefs.getString(KEY_MOTION_PRESET, MotionPreset.BOUNCY.name) ?: MotionPreset.BOUNCY.name)
        }.getOrDefault(MotionPreset.BOUNCY)
        set(value) {
            prefs.edit { putString(KEY_MOTION_PRESET, value.name) }
        }

    override var solidDock: Boolean
        get() = prefs.getBoolean(KEY_SOLID_DOCK, false)
        set(value) {
            prefs.edit { putBoolean(KEY_SOLID_DOCK, value) }
        }

    override var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)
        set(value) {
            prefs.edit { putBoolean(KEY_HAPTICS_ENABLED, value) }
        }

    override var includeLocalQuota: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_LOCAL, true)
        set(value) {
            prefs.edit { putBoolean(KEY_INCLUDE_LOCAL, value) }
        }

    override fun loadCardStyles(): Map<String, SimCardStyle> = buildMap {
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(KEY_CARD_STYLE_PREFIX) && v is String) {
                put(k.removePrefix(KEY_CARD_STYLE_PREFIX), SimCardStyle.decode(v))
            }
        }
    }

    override fun saveCardStyle(simId: String, style: SimCardStyle) {
        prefs.edit { putString("$KEY_CARD_STYLE_PREFIX$simId", style.encode()) }
    }

    companion object {
        private const val PREFS_NAME = "simvane_prefs"
        private const val KEY_SKY_THEME = "skyTheme"
        private const val KEY_MOTION_PRESET = "motionPreset"
        private const val KEY_SOLID_DOCK = "solidDock"
        private const val KEY_HAPTICS_ENABLED = "hapticsEnabled"
        private const val KEY_INCLUDE_LOCAL = "includeLocalQuota"
        private const val KEY_CARD_STYLE_PREFIX = "cardStyle_"

        fun from(context: Context): AndroidSimvanePrefs =
            AndroidSimvanePrefs(context.applicationContext)
    }
}

class InMemorySimvanePrefs(
    override var skyTheme: SkyThemeMode = SkyThemeMode.DARK,
    override var motionPreset: MotionPreset = MotionPreset.BOUNCY,
    override var solidDock: Boolean = false,
    override var hapticsEnabled: Boolean = true,
    override var includeLocalQuota: Boolean = true,
    private val styles: MutableMap<String, SimCardStyle> = linkedMapOf(),
) : SimvanePrefs {
    override fun loadCardStyles(): Map<String, SimCardStyle> = styles.toMap()
    override fun saveCardStyle(simId: String, style: SimCardStyle) {
        styles[simId] = style
    }
}

sealed interface LinkLineStep {
    data object EnterPhone : LinkLineStep
    data object RequestingOtp : LinkLineStep
    data class EnterOtp(val challenge: AuthStepResult.OtpChallengeSent) : LinkLineStep
    data object VerifyingOtp : LinkLineStep
}

data class LinkLineSheetState(
    val phoneInput: String = "",
    val selectedOperator: Operator = Operator.TELKOMSEL,
    val detectedSlotIndex: Int = 0,
    val detectedIsEmbedded: Boolean = false,
    val detectedRoleLabel: String = "Main Data",
    val step: LinkLineStep = LinkLineStep.EnterPhone,
    val errorMessage: String? = null,
)

data class SimvaneUiState(
    val isPreviewMode: Boolean = true,
    val hasPhonePermission: Boolean = false,
    val detectedSims: List<DetectedDeviceSim> = emptyList(),
    val linkedRecords: List<LinkedSimRecord> = emptyList(),
    val linkLineSheet: LinkLineSheetState? = null,
    val activeTab: SimvaneTab = SimvaneTab.DECK,
    val syncStatus: SyncStatus = SyncStatus.FRESH,
    val isSyncing: Boolean = false,
    val lastSyncedLabel: String = "Synced 2m ago",
    val sims: List<SimAccount> = emptyList(),
    val projectionsBySimId: Map<String, BurnRateProjection> = emptyMap(),
    val usageBySimId: Map<String, ObservedUsageSummary> = emptyMap(),
    val deckMaxGb: Double = 12.0,
    val expandedOfferIds: Set<String> = emptySet(),
    val cardStylesBySimId: Map<String, SimCardStyle> = emptyMap(),
    val selectedOperatorFilter: Operator? = null,
    val promoSearchQuery: String = "",
    val selectedPromoCategory: PromoCategory? = null,
    val includeLocalQuota: Boolean = true,
    val allOffers: List<PromoOffer> = emptyList(),
    val rankedOffers: List<ScoredOffer> = emptyList(),
    val filteredOffers: List<ScoredOffer> = emptyList(),
    val bestOfferOverall: ScoredOffer? = null,
    val buyAgainOffer: ScoredOffer? = null,
    val detailSimId: String? = null,
    val esimGuideSimId: String? = null,
    val checkoutState: CheckoutUiState? = null,
    val skyTheme: SkyThemeMode = SkyThemeMode.DARK,
    val motionPreset: MotionPreset = MotionPreset.BOUNCY,
    val solidDock: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val toastMessage: String? = null,
) {
    val primarySim: SimAccount? get() = sims.firstOrNull { it.radioState == SimRadioState.ACTIVE_DATA } ?: sims.firstOrNull()
    val secondarySims: List<SimAccount> get() = sims.filter { it.id != primarySim?.id }
    val alertSim: SimAccount? get() = sims.firstOrNull { it.tokenDaysRemaining <= 3 }
    val detailSim: SimAccount? get() = detailSimId?.let { id -> sims.firstOrNull { it.id == id } }
    val esimGuideSim: SimAccount? get() = esimGuideSimId?.let { id -> sims.firstOrNull { it.id == id } }

    /**
     * Core promo categories are always surfaced so Rollover, 5G, Stacks, 30d, and Short are
     * one tap away; specialized categories (Local, App & Video, Night, Calls & SMS, Roaming)
     * appear whenever at least one loaded offer matches them (or while selected).
     */
    val visiblePromoCategories: List<PromoCategory>
        get() {
            val core = listOf(
                PromoCategory.ROLLOVER,
                PromoCategory.FIVE_G,
                PromoCategory.STACKS,
                PromoCategory.MONTHLY_30D,
                PromoCategory.SHORT_BOOST,
            )
            val present = rankedOffers.flatMap { it.offer.resolvedCategories() }.toSet()
            val extras = listOf(
                PromoCategory.LOCAL_DEAL,
                PromoCategory.APP_STREAM,
                PromoCategory.NIGHT,
                PromoCategory.VOICE_SMS,
                PromoCategory.ROAMING,
            ).filter { it in present || it == selectedPromoCategory }
            return core + extras
        }

    /** Detected hardware SIM slots whose operator/slot is not yet matched 1-to-1 to a linked session. */
    val unlinkedDetectedSims: List<DetectedDeviceSim>
        get() {
            if (linkedRecords.isEmpty()) return detectedSims
            val remainingRecords = linkedRecords.toMutableList()
            val unmatched = mutableListOf<DetectedDeviceSim>()

            // Pass 1: exact phone number match or (operator + slot + embedded) match
            val pass1Remaining = mutableListOf<DetectedDeviceSim>()
            for (det in detectedSims) {
                val exactIdx = remainingRecords.indexOfFirst { rec ->
                    val phoneMatch = det.phoneNumberHint != null &&
                        PrefixRouter.normalizeMsisdn(det.phoneNumberHint) == rec.msisdn
                    val slotAndOpMatch = det.operator != null &&
                        det.operator == rec.operator &&
                        det.slotIndex == rec.slotIndex &&
                        det.isEmbedded == rec.isEmbedded
                    phoneMatch || slotAndOpMatch
                }
                if (exactIdx >= 0) {
                    remainingRecords.removeAt(exactIdx)
                } else {
                    pass1Remaining += det
                }
            }

            // Pass 2: 1-to-1 operator fallback for manually linked lines whose slot index was guessed
            for (det in pass1Remaining) {
                val opIdx = if (det.operator != null) {
                    remainingRecords.indexOfFirst { rec -> rec.operator == det.operator }
                } else {
                    -1
                }
                if (opIdx >= 0) {
                    remainingRecords.removeAt(opIdx)
                } else {
                    unmatched += det
                }
            }
            return unmatched
        }
}

/**
 * Unidirectional MVI state holder backed by CoroutineScope(SupervisorJob() + Dispatchers.IO),
 * Android Keystore encrypted session vault, hardware SIM detector, and live Wave 1 drivers.
 */
class SimvaneRepository(
    private val prefs: SimvanePrefs,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    initialState: SimvaneUiState? = null,
    private val prefsDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val hardwareDetector: SimHardwareDetector = NoOpSimHardwareDetector,
    private val sessionStore: LinkedSessionStore = InMemoryLinkedSessionStore(),
    private val usageHistoryStore: UsageHistoryStore = InMemoryUsageHistoryStore(),
    private val snapshotCache: LiveSnapshotCache = NoOpLiveSnapshotCache,
    private val httpTransport: HttpTransport = OkHttpTransport(),
    private val drivers: Map<Operator, OperatorDriver> = mapOf(
        Operator.TELKOMSEL to TelkomselDriver(httpTransport),
        Operator.BYU to ByuDriver(httpTransport),
        Operator.IM3 to IndosatDriver(httpTransport),
    ),
    private val syncLogger: (String) -> Unit = {},
) {
    private val _uiState = MutableStateFlow(initialState ?: buildInitialState())
    val uiState: StateFlow<SimvaneUiState> = _uiState.asStateFlow()

    private val sessionVault = SessionVault()
    private val syncInFlight = AtomicBoolean(false)
    private val mutationGeneration = AtomicLong(0L)
    private val pendingResyncRequested = AtomicBoolean(false)
    private val pendingResyncForceOffers = AtomicBoolean(false)
    private val orderCounter = AtomicInteger(100)
    private val userTouchedPrefs = AtomicBoolean(false)
    private val offersUpdatedAtBySimId = ConcurrentHashMap<String, Long>()

    private var syncJob: Job? = null
    private var toastJob: Job? = null
    private var checkoutJob: Job? = null
    private var authJob: Job? = null
    private var offersRefreshJob: Job? = null

    init {
        if (initialState == null) {
            scope.launch(prefsDispatcher) {
                val hydrateGen = mutationGeneration.get()
                val initStartMs = System.currentTimeMillis()
                val loadedPrefsDeferred = async {
                    Triple(
                        Triple(prefs.skyTheme, prefs.motionPreset, prefs.solidDock),
                        Pair(prefs.hapticsEnabled, prefs.includeLocalQuota),
                        prefs.loadCardStyles(),
                    )
                }
                val scanDeferred = async { hardwareDetector.scan() }
                val recordsDeferred = async {
                    runCatching { sessionStore.loadAll() }
                        .onFailure { if (it is CancellationException) throw it }
                }
                val cacheDeferred = async { snapshotCache.load() }

                val (themeMotionDock, hapticsLocal, loadedCardStyles) = loadedPrefsDeferred.await()
                val (loadedTheme, loadedMotion, loadedSolidDock) = themeMotionDock
                val (loadedHaptics, loadedIncludeLocal) = hapticsLocal
                val scanResult = scanDeferred.await()
                val recordsResult = recordsDeferred.await()
                val storedRecords = recordsResult.getOrDefault(emptyList())
                val cachedSnapshot = cacheDeferred.await()

                val mutatedDuringHydrate = mutationGeneration.get() != hydrateGen

                if (!mutatedDuringHydrate && storedRecords.isNotEmpty()) {
                    sessionVault.importSnapshot(storedRecords.map { it.token })
                }

                val cachedOffersBySim = cachedSnapshot?.offersUpdatedAtBySimId.orEmpty()
                if (!mutatedDuringHydrate && cachedOffersBySim.isNotEmpty()) {
                    offersUpdatedAtBySimId.putAll(cachedOffersBySim)
                }

                _uiState.update { state ->
                    val useTheme = if (userTouchedPrefs.get()) state.skyTheme else loadedTheme
                    val useMotion = if (userTouchedPrefs.get()) state.motionPreset else loadedMotion
                    val useSolid = if (userTouchedPrefs.get()) state.solidDock else loadedSolidDock
                    val useHaptics = if (userTouchedPrefs.get()) state.hapticsEnabled else loadedHaptics
                    val useLocal = if (userTouchedPrefs.get()) state.includeLocalQuota else loadedIncludeLocal

                    if (mutationGeneration.get() != hydrateGen) {
                        val ranked = if (useLocal != state.includeLocalQuota) {
                            rankOffers(state.allOffers, state.sims, useLocal)
                        } else {
                            state.rankedOffers
                        }
                        val filtered = filterOffers(
                            ranked = ranked,
                            operator = state.selectedOperatorFilter,
                            query = state.promoSearchQuery,
                            category = state.selectedPromoCategory,
                        )
                        state.copy(
                            hasPhonePermission = scanResult.permissionGranted,
                            detectedSims = scanResult.sims,
                            includeLocalQuota = useLocal,
                            rankedOffers = ranked,
                            filteredOffers = filtered,
                            bestOfferOverall = ranked.firstOrNull(),
                            buyAgainOffer = ranked.firstOrNull { it.offer.id == BUY_AGAIN_OFFER_ID } ?: ranked.firstOrNull(),
                            skyTheme = useTheme,
                            motionPreset = useMotion,
                            solidDock = useSolid,
                            hapticsEnabled = useHaptics,
                            cardStylesBySimId = if (state.cardStylesBySimId.isEmpty()) loadedCardStyles else state.cardStylesBySimId,
                        )
                    } else if (storedRecords.isNotEmpty()) {
                        val cachedSimsById = cachedSnapshot?.sims?.associateBy { it.id }.orEmpty()
                        val initialSims = storedRecords.map { rec ->
                            val cachedSim = cachedSimsById[rec.simId]
                            if (cachedSim != null) {
                                val radioState = resolveRadioState(rec, scanResult.sims)
                                cachedSim.copy(
                                    radioState = radioState,
                                    radioBadge = lineBadge(rec, radioState),
                                    roleLabel = resolveRoleLabel(rec, scanResult.sims),
                                    tokenDaysRemaining = rec.token.daysRemaining(System.currentTimeMillis()),
                                )
                            } else {
                                placeholderAccountForRecord(rec, scanResult.sims)
                            }
                        }
                        val hasCachedData = storedRecords.any { it.simId in cachedSimsById }
                        val recordIds = storedRecords.map { it.simId }.toSet()
                        val cachedOffers = cachedSnapshot?.offers
                            ?.filter { it.simId in recordIds }
                            .orEmpty()
                        val usageMap = initialSims.associate { it.id to usageHistoryStore.summaryFor(it.id) }
                        val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(initialSims.map { it.totalGb })
                        val ranked = rankOffers(cachedOffers, initialSims, useLocal)
                        val filtered = filterOffers(
                            ranked = ranked,
                            operator = state.selectedOperatorFilter,
                            query = state.promoSearchQuery,
                            category = state.selectedPromoCategory,
                        )
                        state.copy(
                            isPreviewMode = false,
                            hasPhonePermission = scanResult.permissionGranted,
                            detectedSims = scanResult.sims,
                            linkedRecords = storedRecords,
                            syncStatus = if (hasCachedData) SyncStatus.SYNCING else SyncStatus.LOADING,
                            lastSyncedLabel = if (hasCachedData) {
                                formatCacheAgeLabel(cachedSnapshot?.savedAtEpochMs ?: 0L)
                            } else {
                                "Connecting…"
                            },
                            sims = initialSims,
                            projectionsBySimId = buildProjections(initialSims, deckMaxGb),
                            usageBySimId = usageMap,
                            deckMaxGb = deckMaxGb,
                            allOffers = cachedOffers,
                            rankedOffers = ranked,
                            filteredOffers = filtered,
                            bestOfferOverall = ranked.firstOrNull(),
                            buyAgainOffer = ranked.firstOrNull(),
                            includeLocalQuota = useLocal,
                            skyTheme = useTheme,
                            motionPreset = useMotion,
                            solidDock = useSolid,
                            hapticsEnabled = useHaptics,
                            cardStylesBySimId = if (state.cardStylesBySimId.isEmpty()) loadedCardStyles else state.cardStylesBySimId,
                        )
                    } else {
                        val ranked = if (useLocal != state.includeLocalQuota) {
                            rankOffers(state.allOffers, state.sims, useLocal)
                        } else {
                            state.rankedOffers
                        }
                        val filtered = filterOffers(
                            ranked = ranked,
                            operator = state.selectedOperatorFilter,
                            query = state.promoSearchQuery,
                            category = state.selectedPromoCategory,
                        )
                        state.copy(
                            hasPhonePermission = scanResult.permissionGranted,
                            detectedSims = scanResult.sims,
                            includeLocalQuota = useLocal,
                            rankedOffers = ranked,
                            filteredOffers = filtered,
                            bestOfferOverall = ranked.firstOrNull(),
                            buyAgainOffer = ranked.firstOrNull { it.offer.id == BUY_AGAIN_OFFER_ID } ?: ranked.firstOrNull(),
                            skyTheme = useTheme,
                            motionPreset = useMotion,
                            solidDock = useSolid,
                            hapticsEnabled = useHaptics,
                            cardStylesBySimId = if (state.cardStylesBySimId.isEmpty()) loadedCardStyles else state.cardStylesBySimId,
                        )
                    }
                }
                syncLogger("phase=cold_hydrate cached=${cachedSnapshot != null} ms=${System.currentTimeMillis() - initStartMs}")

                if (recordsResult.isFailure) {
                    showToast("Saved sessions could not be unlocked; please re-link your SIM")
                } else if (mutationGeneration.get() == hydrateGen && storedRecords.isNotEmpty()) {
                    syncNow(forceOffers = false)
                }
            }
        }
    }

    fun close() {
        scope.cancel()
    }

    fun refreshDetectedSims(notifyOnResult: Boolean = false) {
        scope.launch(prefsDispatcher) {
            val scanResult = hardwareDetector.scan()
            _uiState.update { state ->
                val updatedSims = if (!state.isPreviewMode && state.linkedRecords.isNotEmpty()) {
                    val recordsById = state.linkedRecords.associateBy { it.simId }
                    state.sims.map { sim ->
                        val rec = recordsById[sim.id] ?: return@map sim
                        val radioState = resolveRadioState(rec, scanResult.sims)
                        sim.copy(
                            radioState = radioState,
                            radioBadge = lineBadge(rec, radioState),
                            roleLabel = resolveRoleLabel(rec, scanResult.sims),
                        )
                    }
                } else {
                    state.sims
                }
                state.copy(
                    hasPhonePermission = scanResult.permissionGranted,
                    detectedSims = scanResult.sims,
                    sims = updatedSims,
                )
            }
            if (notifyOnResult) {
                if (scanResult.sims.isNotEmpty()) {
                    showToast("SIM slots detected")
                } else {
                    showToast("No active SIM slots detected")
                }
            }
        }
    }

    fun relinkLine(sim: SimAccount) {
        authJob?.cancel()
        _uiState.update { state ->
            val record = state.linkedRecords.firstOrNull { it.simId == sim.id } ?: return@update state
            state.copy(
                detailSimId = null,
                linkLineSheet = LinkLineSheetState(
                    phoneInput = record.msisdn,
                    selectedOperator = record.operator,
                    detectedSlotIndex = record.slotIndex,
                    detectedIsEmbedded = record.isEmbedded,
                    detectedRoleLabel = record.roleLabel,
                ),
            )
        }
    }

    fun openLinkLineSheet(detectedSim: DetectedDeviceSim? = null) {
        authJob?.cancel()
        val target = detectedSim ?: _uiState.value.unlinkedDetectedSims.firstOrNull()
        val initialOp = target?.operator ?: Operator.TELKOMSEL
        val initialPhone = target?.phoneNumberHint.orEmpty()
        _uiState.update { state ->
            state.copy(
                linkLineSheet = LinkLineSheetState(
                    phoneInput = initialPhone,
                    selectedOperator = initialOp,
                    detectedSlotIndex = target?.slotIndex ?: state.linkedRecords.size,
                    detectedIsEmbedded = target?.isEmbedded ?: false,
                    detectedRoleLabel = target?.roleLabel ?: if (state.linkedRecords.isEmpty()) "Main Data" else "Backup SIM",
                ),
            )
        }
    }

    fun dismissLinkLineSheet() {
        val current = _uiState.value.linkLineSheet ?: return
        if (current.step is LinkLineStep.RequestingOtp || current.step is LinkLineStep.VerifyingOtp) return
        authJob?.cancel()
        _uiState.update { it.copy(linkLineSheet = null) }
    }

    fun updateLinkPhoneInput(value: String) {
        val cleaned = value.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }.take(18)
        val detectedOp = PrefixRouter.detectOperator(cleaned)
        _uiState.update { state ->
            val sheet = state.linkLineSheet ?: return@update state
            state.copy(
                linkLineSheet = sheet.copy(
                    phoneInput = cleaned,
                    selectedOperator = detectedOp ?: sheet.selectedOperator,
                    errorMessage = null,
                ),
            )
        }
    }

    fun selectLinkOperator(operator: Operator) {
        _uiState.update { state ->
            val sheet = state.linkLineSheet ?: return@update state
            state.copy(
                linkLineSheet = sheet.copy(
                    selectedOperator = operator,
                    errorMessage = null,
                ),
            )
        }
    }

    fun selectDetectedSimForLink(sim: DetectedDeviceSim) {
        _uiState.update { state ->
            val sheet = state.linkLineSheet ?: return@update state
            state.copy(
                linkLineSheet = sheet.copy(
                    selectedOperator = sim.operator ?: sheet.selectedOperator,
                    phoneInput = sim.phoneNumberHint ?: sheet.phoneInput,
                    detectedSlotIndex = sim.slotIndex,
                    detectedIsEmbedded = sim.isEmbedded,
                    detectedRoleLabel = sim.roleLabel,
                    step = LinkLineStep.EnterPhone,
                    errorMessage = null,
                ),
            )
        }
    }

    fun resetLinkToPhoneStep() {
        authJob?.cancel()
        _uiState.update { state ->
            val sheet = state.linkLineSheet ?: return@update state
            state.copy(
                linkLineSheet = sheet.copy(
                    step = LinkLineStep.EnterPhone,
                    errorMessage = null,
                ),
            )
        }
    }

    fun requestLiveOtp() {
        val sheet = _uiState.value.linkLineSheet ?: return
        if (sheet.step !is LinkLineStep.EnterPhone) return
        val normalized = PrefixRouter.normalizeMsisdn(sheet.phoneInput)
        if (normalized.length < 11) {
            _uiState.update { s ->
                s.copy(linkLineSheet = sheet.copy(errorMessage = "Enter a valid Indonesian mobile number (08...)."))
            }
            return
        }
        val driver = drivers[sheet.selectedOperator]
        if (driver == null) {
            _uiState.update { s ->
                s.copy(linkLineSheet = sheet.copy(errorMessage = "Driver unavailable for ${sheet.selectedOperator.displayName}."))
            }
            return
        }

        _uiState.update { s ->
            s.copy(linkLineSheet = sheet.copy(step = LinkLineStep.RequestingOtp, errorMessage = null))
        }

        authJob?.cancel()
        authJob = scope.launch(prefsDispatcher) {
            try {
                when (val result = driver.requestOtp(normalized)) {
                    is AuthStepResult.OtpChallengeSent -> {
                        _uiState.update { s ->
                            val cur = s.linkLineSheet ?: return@update s
                            s.copy(
                                linkLineSheet = cur.copy(
                                    step = LinkLineStep.EnterOtp(result),
                                    errorMessage = null,
                                ),
                            )
                        }
                        showToast("OTP sent via SMS to ${PrefixRouter.maskMsisdn(normalized)}")
                    }

                    is AuthStepResult.WebViewLoginRequired -> {
                        _uiState.update { s ->
                            val cur = s.linkLineSheet ?: return@update s
                            s.copy(
                                linkLineSheet = cur.copy(
                                    step = LinkLineStep.EnterPhone,
                                    errorMessage = "${cur.selectedOperator.displayName} requires web login. Telkomsel and IM3 SMS OTP are active now.",
                                ),
                            )
                        }
                    }

                    is AuthStepResult.Failure -> {
                        _uiState.update { s ->
                            val cur = s.linkLineSheet ?: return@update s
                            s.copy(
                                linkLineSheet = cur.copy(
                                    step = LinkLineStep.EnterPhone,
                                    errorMessage = result.reason,
                                ),
                            )
                        }
                    }

                    is AuthStepResult.Authenticated -> {
                        persistLinkedSession(sheet, normalized, result.token)
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update { s ->
                    val cur = s.linkLineSheet ?: return@update s
                    s.copy(
                        linkLineSheet = cur.copy(
                            step = LinkLineStep.EnterPhone,
                            errorMessage = t.message ?: "Network error while requesting OTP.",
                        ),
                    )
                }
            }
        }
    }

    fun verifyLiveOtp(rawOtp: String) {
        val sheet = _uiState.value.linkLineSheet ?: return
        val otpStep = sheet.step as? LinkLineStep.EnterOtp ?: return
        val code = rawOtp.filter { it.isDigit() }
        if (code.length < 4) {
            _uiState.update { s ->
                s.copy(linkLineSheet = sheet.copy(errorMessage = "Enter the OTP code from your SMS."))
            }
            return
        }
        val normalized = PrefixRouter.normalizeMsisdn(sheet.phoneInput)
        val driver = drivers[sheet.selectedOperator] ?: return

        _uiState.update { s ->
            s.copy(linkLineSheet = sheet.copy(step = LinkLineStep.VerifyingOtp, errorMessage = null))
        }

        authJob?.cancel()
        authJob = scope.launch(prefsDispatcher) {
            try {
                when (val result = driver.verifyOtp(normalized, code, otpStep.challenge)) {
                    is AuthStepResult.Authenticated -> {
                        persistLinkedSession(sheet, normalized, result.token)
                    }

                    is AuthStepResult.Failure -> {
                        _uiState.update { s ->
                            val cur = s.linkLineSheet ?: return@update s
                            s.copy(
                                linkLineSheet = cur.copy(
                                    step = otpStep,
                                    errorMessage = result.reason,
                                ),
                            )
                        }
                    }

                    else -> {
                        _uiState.update { s ->
                            val cur = s.linkLineSheet ?: return@update s
                            s.copy(
                                linkLineSheet = cur.copy(
                                    step = otpStep,
                                    errorMessage = "Unexpected response verifying OTP.",
                                ),
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update { s ->
                    val cur = s.linkLineSheet ?: return@update s
                    s.copy(
                        linkLineSheet = cur.copy(
                            step = otpStep,
                            errorMessage = t.message ?: "Network error while verifying OTP.",
                        ),
                    )
                }
            }
        }
    }

    private suspend fun persistLinkedSession(
        sheet: LinkLineSheetState,
        normalizedMsisdn: String,
        token: dev.simvane.core.telco.SessionToken,
    ) {
        val record = LinkedSimRecord(
            simId = normalizedMsisdn,
            operatorCode = sheet.selectedOperator.code,
            msisdn = normalizedMsisdn,
            roleLabel = sheet.detectedRoleLabel,
            slotIndex = sheet.detectedSlotIndex,
            isEmbedded = sheet.detectedIsEmbedded,
            token = token.copy(simId = normalizedMsisdn),
        )
        val currentRecords = _uiState.value.linkedRecords
        val updatedRecords = currentRecords.filterNot { it.simId == record.simId } + record
        val saved = runCatching { sessionStore.saveAll(updatedRecords) }
            .onFailure { if (it is CancellationException) throw it }
        if (saved.isFailure) {
            _uiState.update { state ->
                val cur = state.linkLineSheet ?: return@update state
                state.copy(
                    linkLineSheet = cur.copy(
                        step = LinkLineStep.EnterPhone,
                        errorMessage = "Could not save session to secure storage. Please try again.",
                    ),
                )
            }
            return
        }

        mutationGeneration.incrementAndGet()
        offersRefreshJob?.cancel()
        sessionVault.put(record.token)

        val scanResult = hardwareDetector.scan()
        _uiState.update { state ->
            val mergedRecords = state.linkedRecords.filterNot { it.simId == record.simId } + record
            val existingById = if (state.isPreviewMode) emptyMap() else state.sims.associateBy { it.id }
            val nextSims = mergedRecords.map { rec ->
                existingById[rec.simId] ?: placeholderAccountForRecord(rec, scanResult.sims)
            }
            val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(nextSims.map { it.totalGb })
            state.copy(
                isPreviewMode = false,
                hasPhonePermission = scanResult.permissionGranted,
                detectedSims = scanResult.sims,
                linkedRecords = mergedRecords,
                linkLineSheet = null,
                sims = nextSims,
                projectionsBySimId = buildProjections(nextSims, deckMaxGb),
                deckMaxGb = deckMaxGb,
                allOffers = if (state.isPreviewMode) emptyList() else state.allOffers,
                rankedOffers = if (state.isPreviewMode) emptyList() else state.rankedOffers,
                filteredOffers = if (state.isPreviewMode) emptyList() else state.filteredOffers,
                bestOfferOverall = if (state.isPreviewMode) null else state.bestOfferOverall,
                buyAgainOffer = if (state.isPreviewMode) null else state.buyAgainOffer,
            )
        }
        showToast("${sheet.selectedOperator.displayName} linked, syncing…")
        offersUpdatedAtBySimId.remove(record.simId)
        syncNow(forceOffers = true, queueIfBusy = true)
    }

    fun unlinkSim(simId: String) {
        scope.launch(prefsDispatcher) {
            val remaining = _uiState.value.linkedRecords.filterNot { it.simId == simId }
            val saved = runCatching { sessionStore.saveAll(remaining) }
                .onFailure { if (it is CancellationException) throw it }
            if (saved.isFailure) {
                showToast("Could not update secure storage; line was not unlinked")
                return@launch
            }

            mutationGeneration.incrementAndGet()
            offersRefreshJob?.cancel()
            sessionVault.remove(simId)
            offersUpdatedAtBySimId.remove(simId)

            if (remaining.isEmpty()) {
                syncJob?.cancel()
                pendingResyncRequested.set(false)
                pendingResyncForceOffers.set(false)
                snapshotCache.clear()
                val preview = buildInitialState()
                _uiState.update { state ->
                    preview.copy(
                        hasPhonePermission = state.hasPhonePermission,
                        detectedSims = state.detectedSims,
                        activeTab = state.activeTab,
                        skyTheme = state.skyTheme,
                        motionPreset = state.motionPreset,
                        solidDock = state.solidDock,
                        hapticsEnabled = state.hapticsEnabled,
                        includeLocalQuota = state.includeLocalQuota,
                    )
                }
                showToast("Switched back to Preview mode")
            } else {
                _uiState.update { state ->
                    val nextRecords = state.linkedRecords.filterNot { it.simId == simId }
                    val nextSims = state.sims.filterNot { it.id == simId }
                    val nextOffers = state.allOffers.filterNot { it.simId == simId }
                    val ranked = rankOffers(nextOffers, nextSims, state.includeLocalQuota)
                    val filtered = filterOffers(
                        ranked = ranked,
                        operator = state.selectedOperatorFilter,
                        query = state.promoSearchQuery,
                        category = state.selectedPromoCategory,
                    )
                    val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(nextSims.map { it.totalGb })
                    state.copy(
                        linkedRecords = nextRecords,
                        sims = nextSims,
                        projectionsBySimId = buildProjections(nextSims, deckMaxGb),
                        deckMaxGb = deckMaxGb,
                        allOffers = nextOffers,
                        rankedOffers = ranked,
                        filteredOffers = filtered,
                        bestOfferOverall = ranked.firstOrNull(),
                        buyAgainOffer = ranked.firstOrNull(),
                    )
                }
                persistCurrentSnapshot()
                showToast("Line unlinked")
            }
        }
    }

    private fun placeholderAccountForRecord(
        record: LinkedSimRecord,
        detectedSims: List<DetectedDeviceSim>,
    ): SimAccount {
        val radioState = resolveRadioState(record, detectedSims)
        return SimAccount(
            id = record.simId,
            operator = record.operator,
            roleLabel = resolveRoleLabel(record, detectedSims),
            msisdn = record.msisdn,
            maskedMsisdn = PrefixRouter.maskMsisdn(record.msisdn),
            radioState = radioState,
            radioBadge = lineBadge(record, radioState),
            buckets = QuotaBuckets(mainGb = 0.0),
            quotaExpiryDays = 0,
            simMasaAktifLabel = "Syncing…",
            dailyBurnGb = 0.0,
            cycleProgressFraction = null,
            pulsaIdr = 0L,
            pulsaSafeLocked = true,
            tokenDaysRemaining = record.token.daysRemaining(System.currentTimeMillis()),
            lastSyncedLabel = "Connecting…",
            authProtocolNote = "Live session",
        )
    }

    private fun lineBadge(record: LinkedSimRecord, state: SimRadioState) = when {
        state == SimRadioState.ESIM_OFF -> "eSIM off"
        record.isEmbedded -> "eSIM"
        else -> "SIM ${record.slotIndex + 1}"
    }

    private fun matchDetectedSim(
        record: LinkedSimRecord,
        detectedSims: List<DetectedDeviceSim>,
    ): DetectedDeviceSim? {
        detectedSims.firstOrNull { det ->
            det.phoneNumberHint != null && PrefixRouter.normalizeMsisdn(det.phoneNumberHint) == record.msisdn
        }?.let { return it }
        detectedSims.firstOrNull { det ->
            det.operator == record.operator &&
                det.slotIndex == record.slotIndex &&
                det.isEmbedded == record.isEmbedded
        }?.let { return it }
        return detectedSims.firstOrNull { det ->
            det.operator != null && det.operator == record.operator
        }
    }

    private fun resolveRadioState(
        record: LinkedSimRecord,
        detectedSims: List<DetectedDeviceSim>,
    ): SimRadioState {
        if (detectedSims.isEmpty()) {
            return if (record.slotIndex == 0) SimRadioState.ACTIVE_DATA else SimRadioState.STANDBY_ON
        }
        val matched = matchDetectedSim(record, detectedSims)
        return when {
            matched == null && record.isEmbedded -> SimRadioState.ESIM_OFF
            matched?.isDefaultData == true -> SimRadioState.ACTIVE_DATA
            else -> SimRadioState.STANDBY_ON
        }
    }

    private fun resolveRoleLabel(
        record: LinkedSimRecord,
        detectedSims: List<DetectedDeviceSim>,
    ): String = matchDetectedSim(record, detectedSims)?.roleLabel ?: record.roleLabel

    private fun buildInitialState(): SimvaneUiState {
        val sims = previewSims()
        val offers = previewOffers()
        val includeLocal = true
        val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(sims.map { it.totalGb })
        val projections = buildProjections(sims, deckMaxGb)
        val ranked = rankOffers(offers, sims, includeLocal)
        return SimvaneUiState(
            sims = sims,
            projectionsBySimId = projections,
            deckMaxGb = deckMaxGb,
            includeLocalQuota = includeLocal,
            allOffers = offers,
            rankedOffers = ranked,
            filteredOffers = ranked,
            bestOfferOverall = ranked.firstOrNull(),
            buyAgainOffer = ranked.firstOrNull { it.offer.id == BUY_AGAIN_OFFER_ID } ?: ranked.firstOrNull(),
        )
    }

    private fun buildProjections(
        sims: List<SimAccount>,
        deckMaxGb: Double,
    ): Map<String, BurnRateProjection> = sims.associate { sim ->
        sim.id to BurnRateCalculator.project(
            totalGb = sim.totalGb,
            dailyBurnGb = sim.dailyBurnGb,
            calendarExpiryDays = sim.quotaExpiryDays,
            cycleProgressFraction = sim.cycleProgressFraction,
            deckMaxGb = deckMaxGb,
            isEsimOff = sim.isEsimOff,
            cachedAgeLabel = sim.lastSyncedLabel,
            tokenDaysRemaining = sim.tokenDaysRemaining,
        )
    }

    private fun rankOffers(
        offers: List<PromoOffer>,
        sims: List<SimAccount>,
        includeLocalQuota: Boolean,
    ): List<ScoredOffer> {
        val weights = ScoringWeights(includeLocalQuota = includeLocalQuota)
        val burnBySimId = sims.associate { it.id to it.dailyBurnGb }
        return PromoScorer.rank(
            offers = offers,
            weights = weights,
            burnBySimId = burnBySimId,
        ).distinctBy { scored ->
            val offer = scored.offer
            val title = offer.title.trim().lowercase().replace(MULTI_SPACE_REGEX, " ")
            listOf(offer.operatorCode, title, offer.validityDays, offer.priceIdr, scored.effectiveGb)
        }
    }

    fun selectTab(tab: SimvaneTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleOfferExpanded(offerId: String) {
        _uiState.update { state ->
            val next = if (offerId in state.expandedOfferIds) {
                state.expandedOfferIds - offerId
            } else {
                state.expandedOfferIds + offerId
            }
            state.copy(expandedOfferIds = next)
        }
    }

    /**
     * Non-blocking progressive stale-while-revalidate sync:
     * - In Live Mode: runs hardware SIM detection and every linked SIM's fast balance call in parallel,
     *   streaming each SIM's updated balance into UI state immediately as it arrives without waiting
     *   on slower SIMs or promo catalog searches. Offers refresh concurrently in the background when
     *   empty, stale (> 3m), or explicitly requested on the Promos tab.
     * - In Preview Mode: simulates a snappy refresh while preserving eSIM-OFF cached state.
     */
    fun syncNow(forceOffers: Boolean? = null, queueIfBusy: Boolean = false) {
        val shouldForceOffers = forceOffers ?: (_uiState.value.activeTab == SimvaneTab.PROMOS)
        if (!syncInFlight.compareAndSet(false, true)) {
            if (queueIfBusy) {
                if (shouldForceOffers) pendingResyncForceOffers.set(true)
                pendingResyncRequested.set(true)
            }
            return
        }
        val syncGen = mutationGeneration.get()
        _uiState.update { it.copy(isSyncing = true, syncStatus = SyncStatus.SYNCING) }
        syncJob = scope.launch(prefsDispatcher) {
            var failedExceptionally = false
            try {
                val snapshot = _uiState.value
                if (!snapshot.isPreviewMode && snapshot.linkedRecords.isNotEmpty()) {
                    syncLiveAccounts(snapshot, forceOffers = shouldForceOffers, syncGen = syncGen)
                } else {
                    delay(150L)
                    val scanResult = hardwareDetector.scan()
                    if (mutationGeneration.get() != syncGen) return@launch
                    var offLineLabel: String? = null
                    _uiState.update { state ->
                        if (mutationGeneration.get() != syncGen || !state.isPreviewMode) return@update state
                        val updatedSims = state.sims.map { sim ->
                            if (sim.isEsimOff) {
                                if (offLineLabel == null) {
                                    offLineLabel = sim.operator.labelFor(state.isPreviewMode)
                                }
                                sim
                            } else {
                                sim.copy(lastSyncedLabel = "Synced just now", syncErrorMessage = null)
                            }
                        }
                        val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(updatedSims.map { it.totalGb })
                        val hasAnyError = updatedSims.any { it.syncErrorMessage != null }
                        state.copy(
                            hasPhonePermission = scanResult.permissionGranted,
                            detectedSims = scanResult.sims,
                            isSyncing = false,
                            syncStatus = if (hasAnyError) SyncStatus.PARTIAL_ERROR else SyncStatus.FRESH,
                            lastSyncedLabel = "Synced just now",
                            sims = updatedSims,
                            projectionsBySimId = buildProjections(updatedSims, deckMaxGb),
                            deckMaxGb = deckMaxGb,
                        )
                    }
                    val toast = offLineLabel?.let { label ->
                        "Balances refreshed ($label radio off)"
                    } ?: "Preview balances refreshed"
                    showToast(toast)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                failedExceptionally = true
            } finally {
                syncInFlight.set(false)
                val shouldResync = pendingResyncRequested.getAndSet(false)
                val nextForceOffers = pendingResyncForceOffers.getAndSet(false)
                _uiState.update { state ->
                    if (state.isSyncing && !shouldResync) {
                        state.copy(
                            isSyncing = false,
                            syncStatus = if (failedExceptionally) SyncStatus.OFFLINE_STALE else state.syncStatus,
                        )
                    } else {
                        state
                    }
                }
                if (shouldResync && !_uiState.value.isPreviewMode && _uiState.value.linkedRecords.isNotEmpty()) {
                    syncNow(forceOffers = nextForceOffers)
                }
            }
        }
    }

    private suspend fun syncLiveAccounts(
        snapshot: SimvaneUiState,
        forceOffers: Boolean,
        syncGen: Long,
    ) {
        val syncStartMs = System.currentTimeMillis()
        val existingById = snapshot.sims.associateBy { it.id }
        val existingOffersBySimId = snapshot.allOffers.groupBy { it.simId }
        val priorDetectedSims = snapshot.detectedSims

        // Cancel any previous background offers refresh so stale results cannot overwrite newer syncs.
        offersRefreshJob?.cancel()

        // Track background offer tasks launched concurrently with balances so Deck balances finish in 1 RTT.
        val pendingOfferTasks = mutableListOf<Triple<LinkedSimRecord, dev.simvane.core.telco.SessionToken, kotlinx.coroutines.Deferred<List<PromoOffer>>>>()

        data class BalanceOutcome(
            val record: LinkedSimRecord,
            val account: SimAccount,
            val failed: Boolean,
            val authExpired: Boolean,
            val updatedCookies: Map<String, String>,
        )

        var scanResult = DeviceSimScanResult(snapshot.hasPhonePermission, priorDetectedSims)
        val balanceOutcomes: List<BalanceOutcome> = coroutineScope {
            val scanDeferred = async { hardwareDetector.scan() }

            val perSimDeferreds = snapshot.linkedRecords.map { record ->
                async {
                    val driver = drivers[record.operator]
                    val token = sessionVault.get(record.simId) ?: record.token
                    val initialRadio = resolveRadioState(record, priorDetectedSims)
                    val initialRole = resolveRoleLabel(record, priorDetectedSims)
                    val simStartMs = System.currentTimeMillis()

                    if (driver == null) {
                        val fallback = (existingById[record.simId] ?: placeholderAccountForRecord(record, priorDetectedSims))
                            .copy(syncErrorMessage = "No driver for ${record.operator.displayName}")
                        applyStreamingSimUpdate(fallback, null, syncGen)
                        return@async BalanceOutcome(record, fallback, failed = true, authExpired = false, updatedCookies = emptyMap())
                    }

                    // Start offers fetch concurrently on scope if driver supports split sync and cache is empty/stale/forced.
                    val lastOffersAt = offersUpdatedAtBySimId[record.simId] ?: 0L
                    val hasExistingOffers = !existingOffersBySimId[record.simId].isNullOrEmpty()
                    val offersStale = forceOffers || !hasExistingOffers || (syncStartMs - lastOffersAt >= OFFERS_CACHE_TTL_MS)
                    val offersDeferred = if (driver.supportsSplitSync && offersStale) {
                        scope.async(prefsDispatcher) {
                            val offersStartMs = System.currentTimeMillis()
                            val fetched = runCatching {
                                driver.fetchOffers(
                                    simId = record.simId,
                                    msisdn = record.msisdn,
                                    token = token,
                                    cookies = token.cookies,
                                )
                            }.onFailure { if (it is CancellationException) throw it }
                                .getOrDefault(emptyList())
                            syncLogger("op=${record.operator.code} phase=offers count=${fetched.size} ms=${System.currentTimeMillis() - offersStartMs}")
                            fetched
                        }
                    } else {
                        null
                    }

                    try {
                        val balanceRes = driver.syncBalance(
                            simId = record.simId,
                            msisdn = record.msisdn,
                            token = token,
                            radioState = initialRadio,
                            roleLabel = initialRole,
                        )
                        val latestScan = runCatching { scanDeferred.await() }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrDefault(scanResult)
                        val resolvedRadio = resolveRadioState(record, latestScan.sims)
                        val resolvedRole = resolveRoleLabel(record, latestScan.sims)

                        usageHistoryStore.record(
                            simId = record.simId,
                            totalGb = balanceRes.account.totalGb,
                            pulsaIdr = balanceRes.account.pulsaIdr,
                        )
                        val usage = usageHistoryStore.summaryFor(record.simId)
                        val enriched = balanceRes.account.copy(
                            radioState = resolvedRadio,
                            radioBadge = lineBadge(record, resolvedRadio),
                            roleLabel = resolvedRole,
                            dailyBurnGb = usage.observedDailyBurnGb ?: balanceRes.account.dailyBurnGb,
                            syncErrorMessage = null,
                        )
                        syncLogger("op=${record.operator.code} phase=balance ok=true ms=${System.currentTimeMillis() - simStartMs}")
                        // Stream this SIM's live balance into UI immediately without waiting for other SIMs!
                        applyStreamingSimUpdate(enriched, usage, syncGen)
                        val inlineOffers = balanceRes.inlineOffers
                        if (!inlineOffers.isNullOrEmpty()) {
                            offersUpdatedAtBySimId[record.simId] = System.currentTimeMillis()
                            mergeLiveOffersForSim(record.simId, inlineOffers, syncGen)
                        }
                        if (offersDeferred != null) {
                            synchronized(pendingOfferTasks) {
                                pendingOfferTasks += Triple(record, token.copy(cookies = balanceRes.updatedCookies), offersDeferred)
                            }
                        }
                        BalanceOutcome(
                            record = record,
                            account = enriched,
                            failed = false,
                            authExpired = false,
                            updatedCookies = balanceRes.updatedCookies,
                        )
                    } catch (authErr: TelcoAuthExpiredException) {
                        offersDeferred?.cancel()
                        syncLogger("op=${record.operator.code} phase=balance ok=false err=auth_expired ms=${System.currentTimeMillis() - simStartMs}")
                        val latestScan = runCatching { scanDeferred.await() }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrDefault(scanResult)
                        val resolvedRadio = resolveRadioState(record, latestScan.sims)
                        val resolvedRole = resolveRoleLabel(record, latestScan.sims)
                        val fallback = (existingById[record.simId] ?: placeholderAccountForRecord(record, latestScan.sims))
                            .copy(
                                radioState = resolvedRadio,
                                radioBadge = lineBadge(record, resolvedRadio),
                                roleLabel = resolvedRole,
                                syncErrorMessage = "Session expired, link again",
                            )
                        applyStreamingSimUpdate(fallback, null, syncGen)
                        BalanceOutcome(record, fallback, failed = true, authExpired = true, updatedCookies = emptyMap())
                    } catch (t: Throwable) {
                        if (t is CancellationException) {
                            offersDeferred?.cancel()
                            throw t
                        }
                        offersDeferred?.cancel()
                        syncLogger("op=${record.operator.code} phase=balance ok=false err=${t::class.simpleName} ms=${System.currentTimeMillis() - simStartMs}")
                        val latestScan = runCatching { scanDeferred.await() }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrDefault(scanResult)
                        val resolvedRadio = resolveRadioState(record, latestScan.sims)
                        val resolvedRole = resolveRoleLabel(record, latestScan.sims)
                        val reason = (t.message ?: "Sync failed").take(52)
                        val fallback = (existingById[record.simId] ?: placeholderAccountForRecord(record, latestScan.sims))
                            .copy(
                                radioState = resolvedRadio,
                                radioBadge = lineBadge(record, resolvedRadio),
                                roleLabel = resolvedRole,
                                syncErrorMessage = reason,
                            )
                        applyStreamingSimUpdate(fallback, null, syncGen)
                        BalanceOutcome(record, fallback, failed = true, authExpired = false, updatedCookies = emptyMap())
                    }
                }
            }

            scanResult = scanDeferred.await()
            perSimDeferreds.awaitAll()
        }

        if (mutationGeneration.get() != syncGen) {
            synchronized(pendingOfferTasks) { pendingOfferTasks.forEach { it.third.cancel() } }
            return
        }

        val updatedSims = balanceOutcomes.map { it.account }
        val errorCount = balanceOutcomes.count { it.failed }
        val allFailed = errorCount == balanceOutcomes.size
        val usageMap = updatedSims.associate { it.id to usageHistoryStore.summaryFor(it.id) }

        // Phase 1 complete: stop Deck spinner immediately as soon as balances settle!
        var applied = false
        _uiState.update { state ->
            if (mutationGeneration.get() != syncGen || state.isPreviewMode) return@update state
            applied = true
            val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(updatedSims.map { it.totalGb })
            state.copy(
                hasPhonePermission = scanResult.permissionGranted,
                detectedSims = scanResult.sims,
                isSyncing = false,
                syncStatus = when {
                    allFailed -> SyncStatus.OFFLINE_STALE
                    errorCount > 0 -> SyncStatus.PARTIAL_ERROR
                    else -> SyncStatus.FRESH
                },
                lastSyncedLabel = if (allFailed) "Sync failed" else "Synced just now",
                sims = updatedSims,
                projectionsBySimId = buildProjections(updatedSims, deckMaxGb),
                usageBySimId = usageMap,
                deckMaxGb = deckMaxGb,
            )
        }
        if (!applied) {
            synchronized(pendingOfferTasks) { pendingOfferTasks.forEach { it.third.cancel() } }
            return
        }
        persistCurrentSnapshot()
        syncLogger("phase=balances_done sims=${updatedSims.size} errors=$errorCount ms=${System.currentTimeMillis() - syncStartMs}")

        when {
            allFailed -> showToast("Live sync failed, check connection or session")
            errorCount > 0 -> showToast("Synced with $errorCount line warning")
            else -> showToast("Live balances refreshed")
        }

        // Phase 2: collect any still-running parallel offers in background without blocking Deck UI!
        val tasksSnapshot = synchronized(pendingOfferTasks) { pendingOfferTasks.toList() }
        if (tasksSnapshot.isNotEmpty()) {
            offersRefreshJob = scope.launch(prefsDispatcher) {
                try {
                    for ((record, updatedToken, deferred) in tasksSnapshot) {
                        launch {
                            var fetched = runCatching { deferred.await() }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrDefault(emptyList())
                            if (mutationGeneration.get() != syncGen) return@launch
                            if (fetched.isEmpty() && updatedToken.cookies != record.token.cookies) {
                                val driver = drivers[record.operator]
                                if (driver != null) {
                                    fetched = runCatching {
                                        driver.fetchOffers(
                                            simId = record.simId,
                                            msisdn = record.msisdn,
                                            token = updatedToken,
                                            cookies = updatedToken.cookies,
                                        )
                                    }.onFailure { if (it is CancellationException) throw it }
                                        .getOrDefault(emptyList())
                                }
                            }
                            if (fetched.isNotEmpty() && mutationGeneration.get() == syncGen) {
                                offersUpdatedAtBySimId[record.simId] = System.currentTimeMillis()
                                mergeLiveOffersForSim(record.simId, fetched, syncGen)
                                persistCurrentSnapshot()
                            }
                        }
                    }
                } finally {
                    if (mutationGeneration.get() != syncGen) {
                        tasksSnapshot.forEach { it.third.cancel() }
                    }
                }
            }
        }
    }

    private fun applyStreamingSimUpdate(
        updatedSim: SimAccount,
        usage: ObservedUsageSummary?,
        syncGen: Long,
    ) {
        _uiState.update { state ->
            if (state.isPreviewMode || mutationGeneration.get() != syncGen) return@update state
            if (state.linkedRecords.none { it.simId == updatedSim.id }) return@update state
            val exists = state.sims.any { it.id == updatedSim.id }
            val nextSims = if (exists) {
                state.sims.map { if (it.id == updatedSim.id) updatedSim else it }
            } else {
                state.sims + updatedSim
            }
            val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(nextSims.map { it.totalGb })
            val nextUsage = if (usage != null) {
                state.usageBySimId + (updatedSim.id to usage)
            } else {
                state.usageBySimId
            }
            state.copy(
                sims = nextSims,
                projectionsBySimId = buildProjections(nextSims, deckMaxGb),
                usageBySimId = nextUsage,
                deckMaxGb = deckMaxGb,
            )
        }
    }

    private fun mergeLiveOffersForSim(
        simId: String,
        newOffersForSim: List<PromoOffer>,
        syncGen: Long,
    ) {
        _uiState.update { state ->
            if (state.isPreviewMode || mutationGeneration.get() != syncGen) return@update state
            if (state.linkedRecords.none { it.simId == simId }) return@update state
            val remainingOtherOffers = state.allOffers.filterNot { it.simId == simId }
            val mergedOffers = remainingOtherOffers + newOffersForSim
            val ranked = rankOffers(mergedOffers, state.sims, state.includeLocalQuota)
            val filtered = filterOffers(
                ranked = ranked,
                operator = state.selectedOperatorFilter,
                query = state.promoSearchQuery,
                category = state.selectedPromoCategory,
            )
            state.copy(
                allOffers = mergedOffers,
                rankedOffers = ranked,
                filteredOffers = filtered,
                bestOfferOverall = ranked.firstOrNull(),
                buyAgainOffer = ranked.firstOrNull(),
            )
        }
    }

    private fun persistCurrentSnapshot() {
        val state = _uiState.value
        if (state.isPreviewMode || state.linkedRecords.isEmpty()) return
        snapshotCache.save(
            CachedLiveSnapshot(
                sims = state.sims,
                offers = state.allOffers,
                savedAtEpochMs = System.currentTimeMillis(),
                offersUpdatedAtBySimId = offersUpdatedAtBySimId.toMap(),
            ),
        )
    }

    private fun formatCacheAgeLabel(savedAtEpochMs: Long): String {
        if (savedAtEpochMs <= 0L) return "Updating…"
        val ageMin = ((System.currentTimeMillis() - savedAtEpochMs) / 60_000L).coerceAtLeast(0L)
        return when {
            ageMin < 1L -> "Cached just now"
            ageMin < 60L -> "Cached ${ageMin}m ago"
            else -> "Cached ${ageMin / 60L}h ago"
        }
    }

    fun toggleIncludeLocal(enabled: Boolean = !_uiState.value.includeLocalQuota) {
        userTouchedPrefs.set(true)
        scope.launch(prefsDispatcher) {
            prefs.includeLocalQuota = enabled
        }
        _uiState.update { state ->
            val ranked = rankOffers(state.allOffers, state.sims, enabled)
            val filtered = filterOffers(
                ranked = ranked,
                operator = state.selectedOperatorFilter,
                query = state.promoSearchQuery,
                category = state.selectedPromoCategory,
            )
            state.copy(
                includeLocalQuota = enabled,
                rankedOffers = ranked,
                filteredOffers = filtered,
                bestOfferOverall = ranked.firstOrNull(),
                buyAgainOffer = ranked.firstOrNull { it.offer.id == BUY_AGAIN_OFFER_ID } ?: ranked.firstOrNull(),
            )
        }
    }

    fun setPromoFilter(operator: Operator?) {
        _uiState.update { state ->
            state.copy(
                selectedOperatorFilter = operator,
                filteredOffers = filterOffers(
                    ranked = state.rankedOffers,
                    operator = operator,
                    query = state.promoSearchQuery,
                    category = state.selectedPromoCategory,
                ),
            )
        }
    }

    fun setPromoSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                promoSearchQuery = query,
                filteredOffers = filterOffers(
                    ranked = state.rankedOffers,
                    operator = state.selectedOperatorFilter,
                    query = query,
                    category = state.selectedPromoCategory,
                ),
            )
        }
    }

    fun setPromoCategory(category: PromoCategory?) {
        _uiState.update { state ->
            state.copy(
                selectedPromoCategory = category,
                filteredOffers = filterOffers(
                    ranked = state.rankedOffers,
                    operator = state.selectedOperatorFilter,
                    query = state.promoSearchQuery,
                    category = category,
                ),
            )
        }
    }

    fun resetPromoFilters() {
        _uiState.update { state ->
            state.copy(
                selectedOperatorFilter = null,
                promoSearchQuery = "",
                selectedPromoCategory = null,
                filteredOffers = state.rankedOffers,
            )
        }
    }

    fun openPromosForOperator(operator: Operator?) {
        _uiState.update { state ->
            state.copy(
                activeTab = SimvaneTab.PROMOS,
                detailSimId = null,
                selectedOperatorFilter = operator,
                filteredOffers = filterOffers(
                    ranked = state.rankedOffers,
                    operator = operator,
                    query = state.promoSearchQuery,
                    category = state.selectedPromoCategory,
                ),
            )
        }
    }

    fun openSimDetail(simId: String) {
        _uiState.update { it.copy(detailSimId = simId) }
    }

    fun dismissSimDetail() {
        _uiState.update { it.copy(detailSimId = null) }
    }

    fun openEsimGuide(simId: String) {
        _uiState.update { it.copy(detailSimId = null, esimGuideSimId = simId) }
    }

    fun dismissEsimGuide() {
        _uiState.update { it.copy(esimGuideSimId = null) }
    }

    fun startCheckout(scoredOffer: ScoredOffer) {
        checkoutJob?.cancel()
        val targetSim = _uiState.value.sims.firstOrNull { it.id == scoredOffer.offer.simId } ?: return
        val initial = CheckoutStateMachine.initial(scoredOffer, targetSim)
        _uiState.update { it.copy(checkoutState = initial) }
    }

    /**
     * Dispatches any `CheckoutEvent` strictly through `CheckoutStateMachine.reduce`.
     * - In Preview Mode, when `ProceedFromReview` transitions a QRIS checkout to `CreatingOrder`,
     *   synthesizes a deterministic preview `CheckoutOrder` and dispatches `OrderCreated`.
     * - When `ManualStatusCheck` transitions a timed-out order to `VerifyingCarrier`,
     *   re-verifies the existing order without issuing a new purchase.
     */
    fun dispatchCheckout(event: CheckoutEvent) {
        val stateSnapshot = _uiState.value
        val current = stateSnapshot.checkoutState ?: return

        // Safety rail: keep live accounts read-only; allow only local UI selection/navigation events
        val isReadOnlyNavigationEvent = event is CheckoutEvent.SelectPaymentMethod ||
            event is CheckoutEvent.SetOverwriteAcknowledged ||
            event is CheckoutEvent.BackToReview
        if (!stateSnapshot.isPreviewMode && !isReadOnlyNavigationEvent) {
            showToast("Read-only live mode: purchases disabled during balance verification")
            return
        }

        var next = CheckoutStateMachine.reduce(current, event)

        if (event is CheckoutEvent.ProceedFromReview &&
            current is CheckoutUiState.Review &&
            current.canProceed &&
            current.paymentMethod == PaymentMethod.QRIS &&
            next is CheckoutUiState.CreatingOrder
        ) {
            val previewOrder = createPreviewOrder(
                scoredOffer = current.scoredOffer,
                operator = current.targetSim.operator,
                paymentMethod = PaymentMethod.QRIS,
            )
            next = CheckoutStateMachine.reduce(next, CheckoutEvent.OrderCreated(previewOrder))
        }

        _uiState.update { it.copy(checkoutState = next) }

        if (event is CheckoutEvent.ManualStatusCheck && next is CheckoutUiState.VerifyingCarrier) {
            val existingOrder = next.order
            val scoredOffer = next.scoredOffer
            val deductedPulsa = existingOrder.paymentMethod == PaymentMethod.PULSA
            checkoutJob?.cancel()
            checkoutJob = scope.launch {
                delay(750L)
                completeVerifiedOrder(
                    expectedOrderId = existingOrder.orderId,
                    scoredOffer = scoredOffer,
                    deductedPulsa = deductedPulsa,
                    statusMessage = "Carrier confirmed, package active",
                )
            }
        }
    }

    fun confirmPulsaPurchase() {
        val snapshot = _uiState.value
        if (!snapshot.isPreviewMode) {
            showToast("Read-only live mode: purchases disabled during balance verification")
            return
        }
        val current = snapshot.checkoutState as? CheckoutUiState.PulsaFinalConfirm ?: return

        // Re-validate live SIM pulsa balance right before execution
        val liveSim = snapshot.sims.firstOrNull { it.id == current.targetSim.id }
        if (liveSim == null || liveSim.pulsaIdr < current.scoredOffer.offer.priceIdr) {
            val opLabel = current.targetSim.operator.labelFor(snapshot.isPreviewMode)
            _uiState.update {
                it.copy(
                    checkoutState = CheckoutUiState.FailedOrExpired(
                        scoredOffer = current.scoredOffer,
                        order = null,
                        reason = "Insufficient pulsa balance on $opLabel. Check your balance before trying again.",
                        isTimeoutNoAutoRetry = false,
                    ),
                )
            }
            return
        }

        val requestId = "req_${orderCounter.incrementAndGet()}"
        val creating = CheckoutStateMachine.reduce(
            current,
            CheckoutEvent.ConfirmPulsaSubmit(clientRequestId = requestId),
        )
        _uiState.update { it.copy(checkoutState = creating) }

        val order = createPreviewOrder(
            scoredOffer = current.scoredOffer,
            operator = current.targetSim.operator,
            paymentMethod = PaymentMethod.PULSA,
        )

        checkoutJob?.cancel()
        checkoutJob = scope.launch {
            delay(250L)
            var transitioned = false
            _uiState.update { state ->
                val latest = state.checkoutState as? CheckoutUiState.CreatingOrder ?: return@update state
                if (latest.clientRequestId != requestId) return@update state
                val afterCreated = CheckoutStateMachine.reduce(latest, CheckoutEvent.OrderCreated(order))
                val verifying = CheckoutStateMachine.reduce(afterCreated, CheckoutEvent.StartVerification)
                transitioned = verifying is CheckoutUiState.VerifyingCarrier
                state.copy(checkoutState = verifying)
            }
            if (!transitioned) return@launch

            delay(650L)
            completeVerifiedOrder(
                expectedOrderId = order.orderId,
                scoredOffer = current.scoredOffer,
                deductedPulsa = true,
                statusMessage = "Pulsa deducted, package active",
            )
        }
    }

    fun simulateQrisPaymentConfirmed() {
        val snapshot = _uiState.value
        if (!snapshot.isPreviewMode) {
            showToast("Read-only live mode: purchases disabled during balance verification")
            return
        }
        val current = snapshot.checkoutState as? CheckoutUiState.QrAwaitingPayment ?: return
        val verifying = CheckoutStateMachine.reduce(current, CheckoutEvent.StartVerification)
        _uiState.update { it.copy(checkoutState = verifying) }

        val expectedOrderId = current.order.orderId
        checkoutJob?.cancel()
        checkoutJob = scope.launch {
            delay(850L)
            completeVerifiedOrder(
                expectedOrderId = expectedOrderId,
                scoredOffer = current.scoredOffer,
                deductedPulsa = false,
                statusMessage = "QRIS settled, package active",
            )
        }
    }

    fun simulateQrisTimeout() {
        checkoutJob?.cancel()
        dispatchCheckout(
            CheckoutEvent.NetworkTimeout(
                "Carrier order timed out. Check order status or your balance before retrying — no auto-retry was issued.",
            ),
        )
    }

    fun dismissCheckout() {
        val current = _uiState.value.checkoutState
        if (current is CheckoutUiState.CreatingOrder || current is CheckoutUiState.VerifyingCarrier) {
            return
        }
        checkoutJob?.cancel()
        _uiState.update { it.copy(checkoutState = null) }
    }

    fun setSkyTheme(mode: SkyThemeMode) {
        userTouchedPrefs.set(true)
        scope.launch(prefsDispatcher) {
            prefs.skyTheme = mode
        }
        _uiState.update { it.copy(skyTheme = mode) }
    }

    fun setMotionPreset(preset: MotionPreset) {
        userTouchedPrefs.set(true)
        scope.launch(prefsDispatcher) {
            prefs.motionPreset = preset
        }
        _uiState.update { it.copy(motionPreset = preset) }
    }

    fun setSolidDock(enabled: Boolean) {
        userTouchedPrefs.set(true)
        scope.launch(prefsDispatcher) {
            prefs.solidDock = enabled
        }
        _uiState.update { it.copy(solidDock = enabled) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        userTouchedPrefs.set(true)
        scope.launch(prefsDispatcher) {
            prefs.hapticsEnabled = enabled
        }
        _uiState.update { it.copy(hapticsEnabled = enabled) }
    }

    fun setSimCardStyle(simId: String, style: SimCardStyle) {
        scope.launch(prefsDispatcher) {
            prefs.saveCardStyle(simId, style)
        }
        _uiState.update { state ->
            state.copy(cardStylesBySimId = state.cardStylesBySimId + (simId to style))
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(2400L)
            _uiState.update { state ->
                if (state.toastMessage == message) state.copy(toastMessage = null) else state
            }
        }
    }

    private fun completeVerifiedOrder(
        expectedOrderId: String,
        scoredOffer: ScoredOffer,
        deductedPulsa: Boolean,
        statusMessage: String,
    ) {
        _uiState.update { state ->
            val verifying = state.checkoutState as? CheckoutUiState.VerifyingCarrier ?: return@update state
            if (verifying.order.orderId != expectedOrderId) return@update state
            val activated = CheckoutStateMachine.reduce(
                verifying,
                CheckoutEvent.StatusUpdated(OrderStatus.ACTIVATED, statusMessage),
            )
            applyActivatedOfferToState(state, scoredOffer, deductedPulsa).copy(checkoutState = activated)
        }
    }

    private fun applyActivatedOfferToState(
        state: SimvaneUiState,
        scoredOffer: ScoredOffer,
        deductedPulsa: Boolean,
    ): SimvaneUiState {
        val updatedSims = state.sims.map { sim ->
            if (sim.id != scoredOffer.offer.simId) {
                sim
            } else {
                val offerBuckets = scoredOffer.offer.buckets
                val newBuckets = if (scoredOffer.offer.stackingRule == StackingRule.OVERWRITES_MAIN) {
                    // Overwrites only mainGb while preserving rollover/local/app/night/fup buckets
                    QuotaBuckets(
                        mainGb = offerBuckets.mainGb,
                        rolloverGb = sim.buckets.rolloverGb + offerBuckets.rolloverGb,
                        fiveGGb = sim.buckets.fiveGGb + offerBuckets.fiveGGb,
                        localGb = sim.buckets.localGb + offerBuckets.localGb,
                        appGb = sim.buckets.appGb + offerBuckets.appGb,
                        nightGb = sim.buckets.nightGb + offerBuckets.nightGb,
                        fupGb = sim.buckets.fupGb + offerBuckets.fupGb,
                    )
                } else {
                    QuotaBuckets(
                        mainGb = sim.buckets.mainGb + offerBuckets.mainGb,
                        rolloverGb = sim.buckets.rolloverGb + offerBuckets.rolloverGb,
                        fiveGGb = sim.buckets.fiveGGb + offerBuckets.fiveGGb,
                        localGb = sim.buckets.localGb + offerBuckets.localGb,
                        appGb = sim.buckets.appGb + offerBuckets.appGb,
                        nightGb = sim.buckets.nightGb + offerBuckets.nightGb,
                        fupGb = sim.buckets.fupGb + offerBuckets.fupGb,
                    )
                }
                sim.copy(
                    buckets = newBuckets,
                    quotaExpiryDays = maxOf(sim.quotaExpiryDays, scoredOffer.offer.validityDays),
                    pulsaIdr = if (deductedPulsa) (sim.pulsaIdr - scoredOffer.offer.priceIdr).coerceAtLeast(0L) else sim.pulsaIdr,
                )
            }
        }
        val deckMaxGb = BurnRateCalculator.sharedDeckMaxGb(updatedSims.map { it.totalGb })
        return state.copy(
            sims = updatedSims,
            projectionsBySimId = buildProjections(updatedSims, deckMaxGb),
            deckMaxGb = deckMaxGb,
        )
    }

    private fun createPreviewOrder(
        scoredOffer: ScoredOffer,
        operator: Operator,
        paymentMethod: PaymentMethod,
    ): CheckoutOrder {
        val seq = orderCounter.incrementAndGet()
        val lineCode = when (operator) {
            Operator.TELKOMSEL -> "RED"
            Operator.BYU -> "BLUE"
            Operator.IM3 -> "AMBER"
        }
        val orderId = "SMV-$lineCode-$seq"
        val qrPayload = if (paymentMethod == PaymentMethod.QRIS) {
            "00020101021226610016ID.CO.SIMVANE.WWW011893600914300000010215$orderId" +
                "520448145303360540${scoredOffer.offer.priceIdr}5802ID5915SIMVANE PREVIEW6005LOCAL6304A1B2"
        } else {
            null
        }
        return CheckoutOrder(
            orderId = orderId,
            operator = operator,
            offerId = scoredOffer.offer.id,
            paymentMethod = paymentMethod,
            amountIdr = scoredOffer.offer.priceIdr,
            qrPayload = qrPayload,
            expiresInSeconds = 900,
            status = OrderStatus.AWAITING_PAYMENT,
        )
    }

    private fun filterOffers(
        ranked: List<ScoredOffer>,
        operator: Operator?,
        query: String = "",
        category: PromoCategory? = null,
    ): List<ScoredOffer> {
        val needle = query.trim().lowercase()
        return ranked.filter { scored ->
            val resolvedCats = scored.offer.resolvedCategories()
            val opMatch = operator == null || scored.offer.operatorCode == operator.code
            val catMatch = category == null || category in resolvedCats
            val textMatch = needle.isEmpty() ||
                scored.offer.title.lowercase().contains(needle) ||
                scored.offer.operatorName.lowercase().contains(needle) ||
                scored.zoneLabel.lowercase().contains(needle) ||
                resolvedCats.any { it.label.lowercase().contains(needle) }
            opMatch && catMatch && textMatch
        }
    }

    companion object {
        private const val BUY_AGAIN_OFFER_ID = "offer_blue_18"
        private const val OFFERS_CACHE_TTL_MS = 3 * 60_000L
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        private fun previewSims(): List<SimAccount> = listOf(
            SimAccount(
                id = "sim_line_red",
                operator = Operator.TELKOMSEL,
                roleLabel = "Main Data",
                msisdn = "081234567890",
                maskedMsisdn = "0812 •••• 7890",
                radioState = SimRadioState.ACTIVE_DATA,
                radioBadge = "SIM 1",
                buckets = QuotaBuckets(mainGb = 2.0, rolloverGb = 2.4, localGb = 0.9, appGb = 0.3),
                quotaDetails = listOf(
                    QuotaDetailItem(
                        name = "Rollover Reserve",
                        category = QuotaCategory.ROLLOVER,
                        remainingGb = 2.4,
                        totalGb = 4.0,
                        expiryLabel = "5d",
                    ),
                    QuotaDetailItem(
                        name = "Main National",
                        category = QuotaCategory.MAIN,
                        remainingGb = 2.0,
                        totalGb = 10.0,
                        expiryLabel = "5d",
                    ),
                ),
                quotaExpiryDays = 5,
                simMasaAktifLabel = "42d (3 Feb)",
                dailyBurnGb = 0.8,
                cycleProgressFraction = 0.72f,
                pulsaIdr = 14_500L,
                pulsaSafeLocked = true,
                tokenDaysRemaining = 11,
                lastSyncedLabel = "Synced 2m ago",
                authProtocolNote = "Preview session A",
            ),
            SimAccount(
                id = "sim_line_blue",
                operator = Operator.BYU,
                roleLabel = "Backup",
                msisdn = "085156789012",
                maskedMsisdn = "0851 •••• 9012",
                radioState = SimRadioState.STANDBY_ON,
                radioBadge = "eSIM",
                buckets = QuotaBuckets(mainGb = 10.2, localGb = 0.0, appGb = 1.6),
                quotaExpiryDays = 19,
                simMasaAktifLabel = "Always active",
                dailyBurnGb = 0.3,
                cycleProgressFraction = 0.36f,
                pulsaIdr = 0L,
                pulsaSafeLocked = true,
                tokenDaysRemaining = 26,
                lastSyncedLabel = "Synced 2m ago",
                authProtocolNote = "Preview session B",
            ),
            SimAccount(
                id = "sim_line_amber",
                operator = Operator.IM3,
                roleLabel = "OTP Vault",
                msisdn = "085712345678",
                maskedMsisdn = "0857 •••• 5678",
                radioState = SimRadioState.ESIM_OFF,
                radioBadge = "eSIM off",
                buckets = QuotaBuckets(mainGb = 0.4),
                quotaExpiryDays = 2,
                simMasaAktifLabel = "14d (6 Jan)",
                dailyBurnGb = 0.0,
                cycleProgressFraction = null,
                pulsaIdr = 32_000L,
                pulsaSafeLocked = false,
                tokenDaysRemaining = 2,
                lastSyncedLabel = "Cached 6h ago",
                authProtocolNote = "Preview session C",
            ),
        )

        private fun previewOffers(): List<PromoOffer> = listOf(
            PromoOffer(
                id = "offer_amber_rollover_24",
                simId = "sim_line_amber",
                operatorCode = Operator.IM3.code,
                operatorName = Operator.IM3.labelFor(true),
                maskedMsisdn = "0857 •••• 5678",
                title = "Rollover 24 GB",
                buckets = QuotaBuckets(mainGb = 20.0, rolloverGb = 4.0),
                validityDays = 30,
                priceIdr = 28_000L,
                regularPriceIdr = 42_000L,
                localAreaLabel = null,
                fupLabel = "No FUP cap",
                stackingRule = StackingRule.STACKS,
                supportsRollover = true,
                categories = setOf(PromoCategory.ROLLOVER, PromoCategory.MONTHLY_30D, PromoCategory.STACKS),
            ),
            PromoOffer(
                id = "offer_blue_18",
                simId = "sim_line_blue",
                operatorCode = Operator.BYU.code,
                operatorName = Operator.BYU.labelFor(true),
                maskedMsisdn = "0851 •••• 9012",
                title = "All-Day 18 GB",
                buckets = QuotaBuckets(mainGb = 18.0),
                validityDays = 30,
                priceIdr = 25_000L,
                regularPriceIdr = 38_000L,
                localAreaLabel = null,
                fupLabel = "No FUP cap",
                stackingRule = StackingRule.STACKS,
            ),
            PromoOffer(
                id = "offer_red_regional_20",
                simId = "sim_line_red",
                operatorCode = Operator.TELKOMSEL.code,
                operatorName = Operator.TELKOMSEL.labelFor(true),
                maskedMsisdn = "0812 •••• 7890",
                title = "Regional Plus 20 GB",
                buckets = QuotaBuckets(mainGb = 10.0, localGb = 10.0),
                validityDays = 30,
                priceIdr = 22_000L,
                regularPriceIdr = 30_000L,
                localAreaLabel = "Local area",
                fupLabel = "No FUP cap",
                stackingRule = StackingRule.OVERWRITES_MAIN,
            ),
            PromoOffer(
                id = "offer_amber_5g_35",
                simId = "sim_line_amber",
                operatorCode = Operator.IM3.code,
                operatorName = Operator.IM3.labelFor(true),
                maskedMsisdn = "0857 •••• 5678",
                title = "5G + Rollover 35 GB",
                buckets = QuotaBuckets(mainGb = 20.0, fiveGGb = 15.0),
                validityDays = 30,
                priceIdr = 44_000L,
                regularPriceIdr = 60_000L,
                localAreaLabel = null,
                fupLabel = "No FUP cap",
                stackingRule = StackingRule.STACKS,
                supportsRollover = true,
                categories = setOf(PromoCategory.ROLLOVER, PromoCategory.FIVE_G, PromoCategory.VOICE_SMS),
            ),
            PromoOffer(
                id = "offer_amber_12",
                simId = "sim_line_amber",
                operatorCode = Operator.IM3.code,
                operatorName = Operator.IM3.labelFor(true),
                maskedMsisdn = "0857 •••• 5678",
                title = "National 12 GB",
                buckets = QuotaBuckets(mainGb = 12.0),
                validityDays = 30,
                priceIdr = 21_000L,
                regularPriceIdr = 28_000L,
                localAreaLabel = null,
                fupLabel = "No FUP cap",
                stackingRule = StackingRule.STACKS,
                supportsRollover = true,
            ),
            PromoOffer(
                id = "offer_red_weekly_8",
                simId = "sim_line_red",
                operatorCode = Operator.TELKOMSEL.code,
                operatorName = Operator.TELKOMSEL.labelFor(true),
                maskedMsisdn = "0812 •••• 7890",
                title = "Weekly Boost 8 GB",
                buckets = QuotaBuckets(mainGb = 8.0),
                validityDays = 7,
                priceIdr = 15_000L,
                regularPriceIdr = 20_000L,
                localAreaLabel = null,
                fupLabel = "No FUP cap",
                stackingRule = StackingRule.STACKS,
            ),
            PromoOffer(
                id = "offer_red_max_28",
                simId = "sim_line_red",
                operatorCode = Operator.TELKOMSEL.code,
                operatorName = Operator.TELKOMSEL.labelFor(true),
                maskedMsisdn = "0812 •••• 7890",
                title = "Max Bundle 28 GB",
                buckets = QuotaBuckets(mainGb = 22.0, appGb = 6.0),
                validityDays = 28,
                priceIdr = 45_000L,
                regularPriceIdr = 55_000L,
                localAreaLabel = null,
                fupLabel = "App cap 6 GB",
                stackingRule = StackingRule.STACKS,
                categories = setOf(PromoCategory.APP_STREAM, PromoCategory.VOICE_SMS),
            ),
            PromoOffer(
                id = "offer_blue_night_15",
                simId = "sim_line_blue",
                operatorCode = Operator.BYU.code,
                operatorName = Operator.BYU.labelFor(true),
                maskedMsisdn = "0851 •••• 9012",
                title = "Night Shift 15 GB",
                buckets = QuotaBuckets(mainGb = 5.0, nightGb = 10.0),
                validityDays = 14,
                priceIdr = 16_000L,
                regularPriceIdr = 22_000L,
                localAreaLabel = null,
                fupLabel = "Off-peak 00–06",
                stackingRule = StackingRule.STACKS,
            ),
        )
    }
}
