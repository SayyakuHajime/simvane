package dev.simvane.core.telco

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thread-safe, snapshot-exportable in-memory session token vault with per-SIM
 * single-flight refresh coalescing to prevent duplicate OTP requests on 401 storms.
 */
class SessionVault(
    initialTokens: List<SessionToken> = emptyList(),
) {
    private val storeMutex = Mutex()
    private val tokens = linkedMapOf<String, SessionToken>().apply {
        for (token in initialTokens) {
            put(token.simId, token)
        }
    }

    private val refreshMutex = Mutex()
    private val inFlightRefreshes = mutableMapOf<String, CompletableDeferred<SessionToken>>()

    suspend fun put(token: SessionToken) {
        storeMutex.withLock {
            tokens[token.simId] = token
        }
    }

    suspend fun get(simId: String): SessionToken? = storeMutex.withLock {
        tokens[simId]
    }

    suspend fun remove(simId: String): SessionToken? = storeMutex.withLock {
        tokens.remove(simId)
    }

    suspend fun all(): List<SessionToken> = storeMutex.withLock {
        tokens.values.toList()
    }

    suspend fun exportSnapshot(): List<SessionToken> = all()

    suspend fun importSnapshot(snapshot: List<SessionToken>) {
        storeMutex.withLock {
            tokens.clear()
            for (token in snapshot) {
                tokens[token.simId] = token
            }
        }
    }

    suspend fun expiringWithinDays(nowEpochMs: Long, days: Int = 3): List<SessionToken> =
        storeMutex.withLock {
            tokens.values.filter { it.isExpiringSoon(nowEpochMs, thresholdDays = days) }
        }

    /**
     * Ensures at most one refresh [block] runs concurrently per [simId].
     * Concurrent callers for the same [simId] coalesce onto the in-flight execution.
     * Leader cancellation clears the slot under [NonCancellable] so subsequent refreshes never wedge.
     */
    suspend fun withSingleFlightRefresh(
        simId: String,
        block: suspend () -> SessionToken,
    ): SessionToken {
        var existing: CompletableDeferred<SessionToken>? = null
        var created: CompletableDeferred<SessionToken>? = null

        refreshMutex.withLock {
            val current = inFlightRefreshes[simId]
            if (current != null) {
                existing = current
            } else {
                val deferred = CompletableDeferred<SessionToken>()
                inFlightRefreshes[simId] = deferred
                created = deferred
            }
        }

        if (existing != null) {
            return existing.await()
        }

        val mine = created!!
        return try {
            val result = block()
            mine.complete(result)
            result
        } catch (t: Throwable) {
            mine.completeExceptionally(t)
            throw t
        } finally {
            withContext(NonCancellable) {
                refreshMutex.withLock {
                    if (inFlightRefreshes[simId] === mine) {
                        inFlightRefreshes.remove(simId)
                    }
                }
            }
        }
    }
}
