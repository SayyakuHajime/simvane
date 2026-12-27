package dev.simvane.core.scoring

import kotlin.math.roundToInt

/**
 * Pure KMP promo normalizer and cross-SIM ranker.
 * Computes honest effective GB after applying location, app, night, and FUP weights.
 */
object PromoScorer {

    fun effectiveGb(
        buckets: QuotaBuckets,
        weights: ScoringWeights = ScoringWeights(),
    ): Double {
        val localContribution = if (weights.includeLocalQuota) {
            weights.localWeight * buckets.localGb
        } else {
            0.0
        }
        val effective = buckets.mainGb +
            buckets.rolloverGb +
            weights.fiveGWeight * buckets.fiveGGb +
            localContribution +
            weights.appWeight * buckets.appGb +
            weights.nightWeight * buckets.nightGb +
            weights.fupWeight * buckets.fupGb
        return effective.coerceAtLeast(0.0)
    }

    fun score(
        offer: PromoOffer,
        weights: ScoringWeights = ScoringWeights(),
        dailyBurnGb: Double = 0.8,
    ): ScoredOffer {
        val effGb = effectiveGb(offer.buckets, weights)
        val effIdrPerGb = when {
            offer.priceIdr <= 0L && effGb > 0.0 -> 0.0
            effGb <= 0.0001 -> Double.POSITIVE_INFINITY
            else -> offer.priceIdr.toDouble() / effGb
        }

        val savingsPercent = offer.regularPriceIdr?.let { regular ->
            if (regular > offer.priceIdr && regular > 0L) {
                (((regular - offer.priceIdr).toDouble() / regular.toDouble()) * 100.0)
                    .roundToInt()
                    .coerceIn(1, 99)
            } else {
                null
            }
        }

        val expectedNeedGb = dailyBurnGb.coerceAtLeast(0.0) * offer.validityDays.coerceAtLeast(1)
        val usageFit = when {
            expectedNeedGb <= 0.01 -> UsageFit.EXACT_FIT
            effGb / expectedNeedGb < 0.85 -> UsageFit.UNDER_PROVISIONED
            effGb / expectedNeedGb > 1.35 -> UsageFit.OVER_PROVISIONED
            else -> UsageFit.EXACT_FIT
        }

        val requiresOverwriteWarning = offer.stackingRule == StackingRule.OVERWRITES_MAIN

        val zoneLabel = if (offer.buckets.localGb > 0.0) {
            val area = offer.localAreaLabel?.trim().orEmpty()
            if (weights.includeLocalQuota) {
                if (area.isNotEmpty()) "Local ($area)" else "Local"
            } else {
                if (area.isNotEmpty()) "Local excluded ($area)" else "Local excluded"
            }
        } else {
            "National"
        }

        val ruleLabel = when (offer.stackingRule) {
            StackingRule.STACKS -> "Stacks"
            StackingRule.OVERWRITES_MAIN -> "Overwrites main"
            StackingRule.UNKNOWN -> "Rule unverified"
        }

        val plainReason = buildPlainReason(
            offer = offer,
            weights = weights,
            effectiveGb = effGb,
            usageFit = usageFit,
            requiresOverwriteWarning = requiresOverwriteWarning,
        )

        return ScoredOffer(
            offer = offer,
            effectiveGb = effGb,
            effectiveIdrPerGb = effIdrPerGb,
            savingsPercent = savingsPercent,
            usageFit = usageFit,
            plainReason = plainReason,
            zoneLabel = zoneLabel,
            ruleLabel = ruleLabel,
            requiresOverwriteWarning = requiresOverwriteWarning,
        )
    }

    fun rank(
        offers: List<PromoOffer>,
        weights: ScoringWeights = ScoringWeights(),
        burnBySimId: Map<String, Double> = emptyMap(),
    ): List<ScoredOffer> =
        offers
            .map { offer ->
                val burn = burnBySimId[offer.simId] ?: 0.8
                score(offer = offer, weights = weights, dailyBurnGb = burn)
            }
            .sortedWith(
                compareBy<ScoredOffer> { it.effectiveIdrPerGb }
                    .thenByDescending { it.effectiveGb }
                    .thenBy { it.offer.priceIdr },
            )

    private fun buildPlainReason(
        offer: PromoOffer,
        weights: ScoringWeights,
        effectiveGb: Double,
        usageFit: UsageFit,
        requiresOverwriteWarning: Boolean,
    ): String {
        val parts = mutableListOf<String>()
        val buckets = offer.buckets
        val headline = buckets.headlineGb

        if (buckets.localGb > 0.0 && !weights.includeLocalQuota) {
            parts += "${formatGb(buckets.localGb)} local excluded (traveling)"
        } else if (buckets.mainGb > 0.0 && buckets.mainGb >= headline - 0.01 && headline > 0.0) {
            parts += "100% main quota (${formatGb(effectiveGb)})"
        } else {
            parts += "${formatGb(effectiveGb)} effective of ${formatGb(headline)} headline"
            val discounted = mutableListOf<String>()
            if (buckets.fiveGGb > 0.0) discounted += "5G"
            if (buckets.localGb > 0.0 && weights.includeLocalQuota) discounted += "local"
            if (buckets.appGb > 0.0) discounted += "app"
            if (buckets.nightGb > 0.0) discounted += "night"
            if (discounted.isNotEmpty()) {
                parts += "${discounted.joinToString("/")} weighted"
            }
        }

        if (offer.supportsRollover || buckets.rolloverGb > 0.0) {
            parts += "unused quota rolls over"
        }

        when (usageFit) {
            UsageFit.EXACT_FIT -> parts += "matches burn"
            UsageFit.UNDER_PROVISIONED -> parts += "short for ${offer.validityDays}d burn"
            UsageFit.OVER_PROVISIONED -> parts += "more than ${offer.validityDays}d burn"
        }

        if (requiresOverwriteWarning) {
            parts += "overwrites existing main quota"
        }

        return parts.joinToString(", ")
    }

    internal fun formatOneDecimal(value: Double): String {
        if (!value.isFinite()) return "0.0"
        val roundedTenths = (value * 10.0).roundToInt()
        val sign = if (roundedTenths < 0) "-" else ""
        val absTenths = kotlin.math.abs(roundedTenths)
        return "$sign${absTenths / 10}.${absTenths % 10}"
    }

    private fun formatGb(value: Double): String {
        if (!value.isFinite()) return "0 GB"
        val roundedTenths = (value * 10.0).roundToInt()
        return if (roundedTenths % 10 == 0) {
            "${roundedTenths / 10} GB"
        } else {
            "${formatOneDecimal(value)} GB"
        }
    }
}
