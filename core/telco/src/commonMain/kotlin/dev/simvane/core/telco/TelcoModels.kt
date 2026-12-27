package dev.simvane.core.telco

import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.PromoOffer
import kotlinx.serialization.Serializable

@Serializable
enum class Operator(
    val code: String,
    val displayName: String,
    val previewLabel: String,
) {
    TELKOMSEL("tsel", "Telkomsel", "Line Red"),
    BYU("byu", "by.U", "Line Blue"),
    IM3("im3", "IM3", "Line Amber");

    fun labelFor(isPreviewMode: Boolean): String =
        if (isPreviewMode) previewLabel else displayName
}

@Serializable
enum class SimRadioState {
    ACTIVE_DATA,
    STANDBY_ON,
    ESIM_OFF,
}

@Serializable
data class SessionToken(
    val simId: String,
    val operator: Operator,
    val accessToken: String,
    val secondaryToken: String? = null, // Telkomsel id_token / IM3 uid / by.U billingAccountId
    val cookies: Map<String, String> = emptyMap(),
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
) {
    fun isExpired(nowEpochMs: Long): Boolean = nowEpochMs >= expiresAtEpochMs

    fun daysRemaining(nowEpochMs: Long): Int {
        if (nowEpochMs >= expiresAtEpochMs) return 0
        val diff = if (expiresAtEpochMs >= 0L && nowEpochMs < 0L && nowEpochMs < expiresAtEpochMs - Long.MAX_VALUE) {
            Long.MAX_VALUE
        } else {
            expiresAtEpochMs - nowEpochMs
        }
        val wholeDays = diff / 86_400_000L
        val rem = diff % 86_400_000L
        val ceilDays = if (rem > 0L) wholeDays + 1L else wholeDays
        return ceilDays.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun isExpiringSoon(nowEpochMs: Long, thresholdDays: Int = 3): Boolean =
        daysRemaining(nowEpochMs) <= thresholdDays
}

@Serializable
enum class QuotaCategory {
    MAIN,
    ROLLOVER,
    FIVE_G,
    LOCAL,
    NIGHT,
    APP,
}

@Serializable
enum class AllowanceKind {
    VOICE,
    SMS,
}

@Serializable
data class AllowanceItem(
    val name: String,
    val remainingText: String,
    val totalText: String? = null,
    val kind: AllowanceKind,
)

@Serializable
data class QuotaDetailItem(
    val name: String,
    val category: QuotaCategory,
    val remainingGb: Double,
    val totalGb: Double? = null,
    val expiryLabel: String? = null,
    val isAutoRenew: Boolean = false,
)

@Serializable
enum class RolloverUsageState {
    NONE,
    IN_RESERVE,
    ACTIVE_NOW,
}

@Serializable
data class SimAccount(
    val id: String,
    val operator: Operator,
    val roleLabel: String,
    val msisdn: String,
    val maskedMsisdn: String,
    val radioState: SimRadioState,
    val radioBadge: String,
    val buckets: QuotaBuckets,
    val quotaDetails: List<QuotaDetailItem> = emptyList(),
    val voiceSmsAllowances: List<AllowanceItem> = emptyList(),
    val quotaExpiryDays: Int,
    val simMasaAktifLabel: String,
    val dailyBurnGb: Double,
    val cycleProgressFraction: Float?, // 0f..1f elapsed billing cycle for ideal-pace tick
    val pulsaIdr: Long,
    val pulsaSafeLocked: Boolean,
    val loyaltyPoints: Long? = null,
    val loyaltyLabel: String? = null,
    val loyaltyTier: String? = null,
    val tokenDaysRemaining: Int,
    val lastSyncedLabel: String,
    val authProtocolNote: String,
    val syncErrorMessage: String? = null,
) {
    val totalGb: Double get() = buckets.headlineGb
    val isEsimOff: Boolean get() = radioState == SimRadioState.ESIM_OFF

    /**
     * Classifies whether this SIM is actively consuming its Rollover bucket right now:
     * - `ACTIVE_NOW` when carrier detail shows observed drain (`remainingGb < totalGb`), OR
     *   main quota is depleted while rollover remains, OR active IM3 data line has rollover
     *   (IM3 drains carried-over rollover before fresh monthly main quota).
     * - `IN_RESERVE` when rollover exists but is not currently draining.
     */
    val rolloverUsageState: RolloverUsageState
        get() {
            if (buckets.rolloverGb <= 0.0) return RolloverUsageState.NONE
            if (isEsimOff) return RolloverUsageState.IN_RESERVE
            val hasObservedRolloverDrain = quotaDetails.any { item ->
                item.category == QuotaCategory.ROLLOVER &&
                    item.totalGb != null &&
                    item.remainingGb < item.totalGb - 0.05
            }
            val mainDepleted = buckets.mainGb <= 0.05
            if (hasObservedRolloverDrain || mainDepleted) return RolloverUsageState.ACTIVE_NOW
            if (quotaDetails.any { it.category == QuotaCategory.ROLLOVER && it.totalGb != null }) {
                return RolloverUsageState.IN_RESERVE
            }
            val activeIm3RolloverFirst = operator == Operator.IM3 &&
                radioState == SimRadioState.ACTIVE_DATA &&
                dailyBurnGb > 0.0
            return if (activeIm3RolloverFirst) {
                RolloverUsageState.ACTIVE_NOW
            } else {
                RolloverUsageState.IN_RESERVE
            }
        }

    val isUsingRolloverNow: Boolean get() = rolloverUsageState == RolloverUsageState.ACTIVE_NOW
}

@Serializable
enum class PaymentMethod {
    QRIS,
    PULSA,
}

@Serializable
enum class OrderStatus {
    AWAITING_PAYMENT,
    VERIFYING_CARRIER,
    ACTIVATED,
    EXPIRED,
    CANCELLED,
    TIMEOUT_CHECK_MANUALLY,
}

@Serializable
data class CheckoutOrder(
    val orderId: String,
    val operator: Operator,
    val offerId: String,
    val paymentMethod: PaymentMethod,
    val amountIdr: Long,
    val qrPayload: String? = null,
    val qrImageUrl: String? = null,
    val paymentUrl: String? = null,
    val expiresInSeconds: Int = 900,
    val status: OrderStatus = OrderStatus.AWAITING_PAYMENT,
)

@Serializable
sealed interface AuthStepResult {
    @Serializable
    data class OtpChallengeSent(
        val operator: Operator,
        val referenceId: String,
        val cookies: Map<String, String> = emptyMap(),
    ) : AuthStepResult

    @Serializable
    data class WebViewLoginRequired(
        val operator: Operator,
        val loginUrl: String,
        val targetCookieOrHeader: String,
    ) : AuthStepResult

    @Serializable
    data class Authenticated(
        val token: SessionToken,
    ) : AuthStepResult

    @Serializable
    data class Failure(
        val reason: String,
        val isRateLimited: Boolean = false,
    ) : AuthStepResult
}

data class SimSyncSnapshot(
    val account: SimAccount,
    val offers: List<PromoOffer>,
)
