package dev.simvane.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class UsageSnapshot(
    val simId: String,
    val totalGb: Double,
    val pulsaIdr: Long,
    val epochMs: Long,
)

data class ObservedUsageSummary(
    val usedGb: Double,
    val observedDailyBurnGb: Double?,
    val snapshots: List<UsageSnapshot>,
)

interface UsageHistoryStore {
    fun record(simId: String, totalGb: Double, pulsaIdr: Long, epochMs: Long = System.currentTimeMillis())
    fun summaryFor(simId: String): ObservedUsageSummary
}

class InMemoryUsageHistoryStore : UsageHistoryStore {
    private val map = mutableMapOf<String, MutableList<UsageSnapshot>>()

    @Synchronized
    override fun record(simId: String, totalGb: Double, pulsaIdr: Long, epochMs: Long) {
        val list = map.getOrPut(simId) { mutableListOf() }
        val last = list.lastOrNull()
        if (last != null && epochMs - last.epochMs < MIN_INTERVAL_MS && kotlin.math.abs(last.totalGb - totalGb) < 0.05) {
            return
        }
        list.add(UsageSnapshot(simId, totalGb, pulsaIdr, epochMs))
        if (list.size > MAX_POINTS_PER_SIM) {
            list.removeAt(0)
        }
    }

    @Synchronized
    override fun summaryFor(simId: String): ObservedUsageSummary =
        computeUsageSummary(map[simId].orEmpty())

    companion object {
        internal const val MIN_INTERVAL_MS = 15 * 60_000L
        internal const val MAX_POINTS_PER_SIM = 30
    }
}

class AndroidUsageHistoryStore private constructor(
    private val appContext: Context,
) : UsageHistoryStore {
    private val prefs: SharedPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val memoryCache = mutableMapOf<String, List<UsageSnapshot>>()

    @Synchronized
    override fun record(simId: String, totalGb: Double, pulsaIdr: Long, epochMs: Long) {
        val current = loadList(simId).toMutableList()
        val last = current.lastOrNull()
        if (last != null &&
            epochMs - last.epochMs < InMemoryUsageHistoryStore.MIN_INTERVAL_MS &&
            kotlin.math.abs(last.totalGb - totalGb) < 0.05
        ) {
            return
        }
        current.add(UsageSnapshot(simId, totalGb, pulsaIdr, epochMs))
        val trimmed = current.takeLast(InMemoryUsageHistoryStore.MAX_POINTS_PER_SIM)
        memoryCache[simId] = trimmed
        prefs.edit { putString(keyFor(simId), json.encodeToString(trimmed)) }
    }

    @Synchronized
    override fun summaryFor(simId: String): ObservedUsageSummary =
        computeUsageSummary(loadList(simId))

    private fun loadList(simId: String): List<UsageSnapshot> {
        memoryCache[simId]?.let { return it }
        val raw = prefs.getString(keyFor(simId), null)
        val parsed = if (raw == null) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<UsageSnapshot>>(raw) }.getOrDefault(emptyList())
        }
        memoryCache[simId] = parsed
        return parsed
    }

    private fun keyFor(simId: String): String = "hist_${simId.hashCode()}"

    companion object {
        private const val PREFS_NAME = "simvane_usage_history"
        fun from(context: Context): AndroidUsageHistoryStore =
            AndroidUsageHistoryStore(context.applicationContext)
    }
}

internal fun computeUsageSummary(snapshots: List<UsageSnapshot>): ObservedUsageSummary {
    if (snapshots.size < 2) {
        return ObservedUsageSummary(usedGb = 0.0, observedDailyBurnGb = null, snapshots = snapshots)
    }
    var used = 0.0
    for (i in 1 until snapshots.size) {
        val delta = snapshots[i - 1].totalGb - snapshots[i].totalGb
        if (delta > 0.0) used += delta
    }
    val spanHours = ((snapshots.last().epochMs - snapshots.first().epochMs).toDouble() / 3_600_000.0)
    val dailyBurn = if (spanHours >= 2.0 && used > 0.01) {
        (used / (spanHours / 24.0)).coerceIn(0.05, 50.0)
    } else {
        null
    }
    return ObservedUsageSummary(
        usedGb = used,
        observedDailyBurnGb = dailyBurn,
        snapshots = snapshots,
    )
}
