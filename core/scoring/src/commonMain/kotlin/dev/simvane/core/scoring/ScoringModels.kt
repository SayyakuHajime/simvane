package dev.simvane.core.scoring

import kotlinx.serialization.Serializable

/**
 * Explicit quota composition for either an active SIM balance or a candidate promo offer.
 * Ordered by consumption drain priority (Main -> Local -> App -> Night -> FUP).
 */
@Serializable
data class QuotaBuckets(
    val mainGb: Double,
    val rolloverGb: Double = 0.0,
    val fiveGGb: Double = 0.0,
    val localGb: Double = 0.0,
    val appGb: Double = 0.0,
    val nightGb: Double = 0.0,
    val fupGb: Double = 0.0,
) {
    val headlineGb: Double
        get() = mainGb + rolloverGb + fiveGGb + localGb + appGb + nightGb + fupGb
}

@Serializable
enum class StackingRule {
    STACKS,
    OVERWRITES_MAIN,
    UNKNOWN,
}

@Serializable
data class ScoringWeights(
    val includeLocalQuota: Boolean = true,
    val fiveGWeight: Double = 0.5,
    val localWeight: Double = 0.5,
    val appWeight: Double = 0.3,
    val nightWeight: Double = 0.2,
    val fupWeight: Double = 1.0,
)

@Serializable
enum class PromoCategory(val label: String) {
    ROLLOVER("Rollover"),
    FIVE_G("5G"),
    STACKS("Stacks"),
    MONTHLY_30D("30d"),
    SHORT_BOOST("Short"),
    LOCAL_DEAL("Local"),
    APP_STREAM("App & Video"),
    NIGHT("Night"),
    VOICE_SMS("Calls & SMS"),
    ROAMING("Roaming"),
}

@Serializable
data class PromoOffer(
    val id: String,
    val simId: String,
    val operatorCode: String,
    val operatorName: String,
    val maskedMsisdn: String,
    val title: String,
    val buckets: QuotaBuckets,
    val validityDays: Int,
    val priceIdr: Long,
    val regularPriceIdr: Long? = null,
    val localAreaLabel: String? = null,
    val fupLabel: String = "No FUP cap",
    val stackingRule: StackingRule = StackingRule.STACKS,
    val supportsRollover: Boolean = false,
    val categories: Set<PromoCategory> = emptySet(),
) {
    /**
     * Combines explicit carrier-parsed categories with structural truths derived from
     * the offer's quota buckets, validity window, and stacking rule.
     */
    fun resolvedCategories(): Set<PromoCategory> = buildSet {
        addAll(categories)
        if (supportsRollover || buckets.rolloverGb > 0.0) add(PromoCategory.ROLLOVER)
        if (buckets.fiveGGb > 0.0) add(PromoCategory.FIVE_G)
        if (stackingRule == StackingRule.STACKS) add(PromoCategory.STACKS)
        if (validityDays in 25..35) add(PromoCategory.MONTHLY_30D)
        if (validityDays < 25) add(PromoCategory.SHORT_BOOST)
        if (buckets.localGb > 0.0) add(PromoCategory.LOCAL_DEAL)
        if (buckets.appGb > 0.0) add(PromoCategory.APP_STREAM)
        if (buckets.nightGb > 0.0) add(PromoCategory.NIGHT)
    }
}

@Serializable
enum class UsageFit {
    EXACT_FIT,
    OVER_PROVISIONED,
    UNDER_PROVISIONED,
}

@Serializable
data class ScoredOffer(
    val offer: PromoOffer,
    val effectiveGb: Double,
    val effectiveIdrPerGb: Double,
    val savingsPercent: Int?,
    val usageFit: UsageFit,
    val plainReason: String,
    val zoneLabel: String,
    val ruleLabel: String,
    val requiresOverwriteWarning: Boolean,
)

@Serializable
data class BurnRateProjection(
    val dailyBurnGb: Double,
    val runwayDays: Int?,
    val calendarExpiryDays: Int,
    val isTightRunway: Boolean,
    val idealRemainingFraction: Float?,
    val summaryLabel: String,
)
