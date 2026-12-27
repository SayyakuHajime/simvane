package dev.simvane.core.scoring

import kotlin.math.ceil

/**
 * Computes shared bar-scale maxima and burn-rate runway projections across all SIM cards.
 */
object BurnRateCalculator {

    fun sharedDeckMaxGb(
        totalGbs: List<Double>,
        minScaleGb: Double = 12.0,
    ): Double {
        val rawMax = totalGbs.maxOrNull()?.coerceAtLeast(minScaleGb) ?: minScaleGb
        if (rawMax <= minScaleGb) return minScaleGb
        return when {
            rawMax <= 30.0 -> ceil(rawMax / 2.0) * 2.0
            else -> ceil(rawMax / 5.0) * 5.0
        }
    }

    fun project(
        totalGb: Double,
        dailyBurnGb: Double,
        calendarExpiryDays: Int,
        cycleProgressFraction: Float?,
        deckMaxGb: Double,
        isEsimOff: Boolean,
        cachedAgeLabel: String,
        tokenDaysRemaining: Int,
    ): BurnRateProjection {
        val safeTotalGb = totalGb.coerceAtLeast(0.0)
        val runwayDays = if (dailyBurnGb > 0.01) {
            (safeTotalGb / dailyBurnGb).toInt()
        } else {
            null
        }
        val isTightRunway = runwayDays != null && runwayDays < calendarExpiryDays

        val idealRemainingFraction = cycleProgressFraction?.let { progress ->
            val clampedElapsed = progress.coerceIn(0f, 1f)
            if (deckMaxGb > 0.0) {
                val remainingCycleFraction = (1f - clampedElapsed).coerceAtLeast(0.1f)
                val estimatedStartGb = if (dailyBurnGb > 0.01 && calendarExpiryDays > 0) {
                    val cycleTotalDays = calendarExpiryDays / remainingCycleFraction
                    val elapsedDays = cycleTotalDays * clampedElapsed
                    safeTotalGb + elapsedDays * dailyBurnGb
                } else {
                    safeTotalGb
                }
                val idealRemainingGb = estimatedStartGb * (1f - clampedElapsed)
                (idealRemainingGb / deckMaxGb).toFloat().coerceIn(0.02f, 0.98f)
            } else {
                (1f - clampedElapsed).coerceIn(0.02f, 0.98f)
            }
        }

        val summaryLabel = if (isEsimOff) {
            val cleanedAge = cachedAgeLabel.trim()
            val cachePrefix = when {
                cleanedAge.isEmpty() -> "Cached"
                cleanedAge.startsWith("Cached", ignoreCase = true) ||
                    cleanedAge.startsWith("Connecting", ignoreCase = true) ||
                    cleanedAge.startsWith("Syncing", ignoreCase = true) ||
                    cleanedAge.startsWith("Updating", ignoreCase = true) -> cleanedAge
                else -> "Cached $cleanedAge"
            }
            "$cachePrefix, token ${tokenDaysRemaining}d"
        } else {
            val burnText = "${PromoScorer.formatOneDecimal(dailyBurnGb)} GB/d"
            when {
                runwayDays == null -> "Idle, ${calendarExpiryDays}d left"
                isTightRunway -> "$burnText (~${runwayDays}d left)"
                else -> "$burnText, safe"
            }
        }

        return BurnRateProjection(
            dailyBurnGb = dailyBurnGb,
            runwayDays = runwayDays,
            calendarExpiryDays = calendarExpiryDays,
            isTightRunway = isTightRunway,
            idealRemainingFraction = idealRemainingFraction,
            summaryLabel = summaryLabel,
        )
    }
}
