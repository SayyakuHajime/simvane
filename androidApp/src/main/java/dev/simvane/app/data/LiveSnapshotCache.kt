package dev.simvane.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.telco.SimAccount
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CachedLiveSnapshot(
    val sims: List<SimAccount> = emptyList(),
    val offers: List<PromoOffer> = emptyList(),
    val savedAtEpochMs: Long = 0L,
    val offersUpdatedAtBySimId: Map<String, Long> = emptyMap(),
)

interface LiveSnapshotCache {
    fun load(): CachedLiveSnapshot?
    fun save(snapshot: CachedLiveSnapshot)
    fun clear()
}

object NoOpLiveSnapshotCache : LiveSnapshotCache {
    override fun load(): CachedLiveSnapshot? = null
    override fun save(snapshot: CachedLiveSnapshot) {}
    override fun clear() {}
}

class InMemoryLiveSnapshotCache(
    private var snapshot: CachedLiveSnapshot? = null,
) : LiveSnapshotCache {
    @Synchronized
    override fun load(): CachedLiveSnapshot? = snapshot

    @Synchronized
    override fun save(snapshot: CachedLiveSnapshot) {
        this.snapshot = snapshot
    }

    @Synchronized
    override fun clear() {
        this.snapshot = null
    }
}

/**
 * Local stale-while-revalidate snapshot cache for linked SIM balances and offers.
 * Keeps cold start instant (~20-50ms) by hydrating the last verified balances & offers
 * immediately while live carrier sync refreshes in the background.
 * Backed by app-private SharedPreferences excluded from cloud/device backups via manifest rules.
 */
class AndroidLiveSnapshotCache private constructor(
    private val appContext: Context,
) : LiveSnapshotCache {

    private val prefs: SharedPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var inMemory: CachedLiveSnapshot? = null

    @Synchronized
    override fun load(): CachedLiveSnapshot? {
        inMemory?.let { return it }
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return null
        val parsed = runCatching { json.decodeFromString<CachedLiveSnapshot>(raw) }.getOrNull()
        inMemory = parsed
        return parsed
    }

    @Synchronized
    override fun save(snapshot: CachedLiveSnapshot) {
        inMemory = snapshot
        runCatching {
            val encoded = json.encodeToString(snapshot)
            prefs.edit { putString(KEY_SNAPSHOT, encoded) }
        }
    }

    @Synchronized
    override fun clear() {
        inMemory = null
        prefs.edit { remove(KEY_SNAPSHOT) }
    }

    companion object {
        private const val PREFS_NAME = "simvane_snapshot_cache"
        private const val KEY_SNAPSHOT = "live_snapshot_v1"

        fun from(context: Context): AndroidLiveSnapshotCache =
            AndroidLiveSnapshotCache(context.applicationContext)
    }
}
