package dev.simvane.core.scoring

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromoScorerTest {

    private val regionalComboOffer = PromoOffer(
        id = "line-red-25",
        simId = "sim-red",
        operatorCode = "line-red",
        operatorName = "Line Red",
        maskedMsisdn = "0812 •••• 4821",
        title = "Regional Plus 25 GB",
        buckets = QuotaBuckets(
            mainGb = 10.0,
            localGb = 10.0,
            appGb = 3.0,
            nightGb = 2.0,
            fupGb = 0.0,
        ),
        validityDays = 30,
        priceIdr = 65_000L,
        regularPriceIdr = 80_000L,
        localAreaLabel = "Local area",
        stackingRule = StackingRule.STACKS,
    )

    private val pureMainBlueOffer = PromoOffer(
        id = "line-blue-14",
        simId = "sim-blue",
        operatorCode = "line-blue",
        operatorName = "Line Blue",
        maskedMsisdn = "0851 •••• 9012",
        title = "All-Day 14 GB",
        buckets = QuotaBuckets(mainGb = 14.0),
        validityDays = 30,
        priceIdr = 35_000L,
        regularPriceIdr = null,
        stackingRule = StackingRule.STACKS,
    )

    private val overwriteOffer = PromoOffer(
        id = "line-amber-50",
        simId = "sim-amber",
        operatorCode = "line-amber",
        operatorName = "Line Amber",
        maskedMsisdn = "0857 •••• 3310",
        title = "National 50 GB",
        buckets = QuotaBuckets(mainGb = 40.0, fupGb = 10.0),
        validityDays = 30,
        priceIdr = 100_000L,
        regularPriceIdr = 125_000L,
        stackingRule = StackingRule.OVERWRITES_MAIN,
    )

    @Test
    fun localQuotaToggleChangesEffectiveGbAndZoneLabel() {
        val homeWeights = ScoringWeights(includeLocalQuota = true)
        val travelWeights = ScoringWeights(includeLocalQuota = false)

        // Home: 10 + 0.5*10 + 0.3*3 + 0.2*2 = 16.3 GB
        val homeEffective = PromoScorer.effectiveGb(regionalComboOffer.buckets, homeWeights)
        assertEquals(16.3, homeEffective, 0.0001)

        // Traveling: 10 + 0 + 0.3*3 + 0.2*2 = 11.3 GB
        val travelEffective = PromoScorer.effectiveGb(regionalComboOffer.buckets, travelWeights)
        assertEquals(11.3, travelEffective, 0.0001)

        val homeScored = PromoScorer.score(regionalComboOffer, homeWeights, dailyBurnGb = 0.5)
        val travelScored = PromoScorer.score(regionalComboOffer, travelWeights, dailyBurnGb = 0.5)

        assertTrue(homeScored.effectiveIdrPerGb < travelScored.effectiveIdrPerGb)
        assertEquals("Local (Local area)", homeScored.zoneLabel)
        assertEquals("Local excluded (Local area)", travelScored.zoneLabel)
        assertTrue(travelScored.plainReason.contains("local excluded"))
        assertEquals(19, homeScored.savingsPercent)
    }

    @Test
    fun appNightAndFupWeightsAreAppliedCorrectly() {
        val buckets = QuotaBuckets(
            mainGb = 5.0,
            localGb = 4.0,
            appGb = 10.0,
            nightGb = 10.0,
            fupGb = 2.0,
        )
        val customWeights = ScoringWeights(
            includeLocalQuota = true,
            localWeight = 0.5,
            appWeight = 0.25,
            nightWeight = 0.1,
            fupWeight = 0.8,
        )
        // 5 + 2 + 2.5 + 1.0 + 1.6 = 12.1
        assertEquals(12.1, PromoScorer.effectiveGb(buckets, customWeights), 0.0001)
    }

    @Test
    fun crossSimRankingSortsByEffectiveIdrPerGbAndFlagsOverwrite() {
        val ranked = PromoScorer.rank(
            offers = listOf(regionalComboOffer, pureMainBlueOffer, overwriteOffer),
            weights = ScoringWeights(includeLocalQuota = true),
            burnBySimId = mapOf(
                "sim-red" to 0.6,
                "sim-blue" to 0.5,
                "sim-amber" to 0.8,
            ),
        )

        // Line Amber: 100k / 50 GB = 2,000 IDR/GB
        // Line Blue: 35k / 14 GB = 2,500 IDR/GB
        // Line Red: 65k / 16.3 GB = ~3,987 IDR/GB
        assertEquals(listOf("line-amber-50", "line-blue-14", "line-red-25"), ranked.map { it.offer.id })

        val top = ranked.first()
        assertTrue(top.requiresOverwriteWarning)
        assertEquals("Overwrites main", top.ruleLabel)
        assertEquals(UsageFit.OVER_PROVISIONED, top.usageFit)

        val second = ranked[1]
        assertFalse(second.requiresOverwriteWarning)
        assertEquals("National", second.zoneLabel)
        assertEquals(UsageFit.EXACT_FIT, second.usageFit)
        assertNull(second.savingsPercent)
    }

    @Test
    fun zeroEffectiveGbGuardsDivisionByZero() {
        val zeroOffer = pureMainBlueOffer.copy(
            id = "zero-gb",
            buckets = QuotaBuckets(mainGb = 0.0, localGb = 5.0),
        )
        val scored = PromoScorer.score(
            offer = zeroOffer,
            weights = ScoringWeights(includeLocalQuota = false),
        )
        assertEquals(0.0, scored.effectiveGb, 0.0001)
        assertTrue(scored.effectiveIdrPerGb.isInfinite())

        // Tiny positive effective GB below threshold must also guard against runaway IDR/GB
        val tinyOffer = pureMainBlueOffer.copy(
            id = "tiny-gb",
            buckets = QuotaBuckets(mainGb = 0.00005),
        )
        val tinyScored = PromoScorer.score(tinyOffer)
        assertTrue(tinyScored.effectiveGb > 0.0)
        assertTrue(tinyScored.effectiveIdrPerGb.isInfinite())
    }

    @Test
    fun burnRateProjectionDetectsTightRunwaySafeRunwayAndEsimOff() {
        val deckMax = BurnRateCalculator.sharedDeckMaxGb(listOf(3.2, 18.5, 9.0))
        assertEquals(20.0, deckMax, 0.0001)
        assertEquals(12.0, BurnRateCalculator.sharedDeckMaxGb(listOf(3.0, 8.5)), 0.0001)

        val tight = BurnRateCalculator.project(
            totalGb = 3.2,
            dailyBurnGb = 0.8,
            calendarExpiryDays = 12,
            cycleProgressFraction = 0.6f,
            deckMaxGb = deckMax,
            isEsimOff = false,
            cachedAgeLabel = "2m ago",
            tokenDaysRemaining = 20,
        )
        assertEquals(4, tight.runwayDays)
        assertTrue(tight.isTightRunway)
        assertEquals("0.8 GB/d (~4d left)", tight.summaryLabel)
        // cycleTotalDays = 12 / 0.4 = 30, elapsedDays = 18, estimatedStartGb = 3.2 + 14.4 = 17.6
        // idealRemainingGb = 17.6 * 0.4 = 7.04 -> 7.04 / 20.0 = 0.352f on shared deckMaxGb axis
        assertEquals(0.352f, tight.idealRemainingFraction!!, 0.001f)

        val safe = BurnRateCalculator.project(
            totalGb = 12.0,
            dailyBurnGb = 0.3,
            calendarExpiryDays = 14,
            cycleProgressFraction = 0.5f,
            deckMaxGb = deckMax,
            isEsimOff = false,
            cachedAgeLabel = "1m ago",
            tokenDaysRemaining = 25,
        )
        assertEquals(40, safe.runwayDays)
        assertFalse(safe.isTightRunway)
        assertEquals("0.3 GB/d, safe", safe.summaryLabel)
        // cycleTotalDays = 14 / 0.5 = 28, elapsedDays = 14, estimatedStartGb = 12.0 + 4.2 = 16.2
        // idealRemainingGb = 16.2 * 0.5 = 8.1 -> 8.1 / 20.0 = 0.405f
        assertEquals(0.405f, safe.idealRemainingFraction!!, 0.001f)

        val esimOff = BurnRateCalculator.project(
            totalGb = 9.0,
            dailyBurnGb = 0.4,
            calendarExpiryDays = 10,
            cycleProgressFraction = null,
            deckMaxGb = deckMax,
            isEsimOff = true,
            cachedAgeLabel = "6h ago",
            tokenDaysRemaining = 2,
        )
        assertNull(esimOff.idealRemainingFraction)
        assertEquals("Cached 6h ago, token 2d", esimOff.summaryLabel)
    }

    @Test
    fun promoOfferResolvedCategoriesClassifyRolloverFiveGAndStructuralBuckets() {
        val rollover5g = PromoOffer(
            id = "roll-5g",
            simId = "sim-amber",
            operatorCode = "line-amber",
            operatorName = "Line Amber",
            maskedMsisdn = "0857 •••• 3310",
            title = "5G + Rollover 35 GB",
            buckets = QuotaBuckets(mainGb = 20.0, rolloverGb = 5.0, fiveGGb = 10.0),
            validityDays = 30,
            priceIdr = 45_000L,
            stackingRule = StackingRule.STACKS,
            supportsRollover = true,
            categories = setOf(PromoCategory.VOICE_SMS),
        )
        val cats = rollover5g.resolvedCategories()
        assertTrue(PromoCategory.ROLLOVER in cats)
        assertTrue(PromoCategory.FIVE_G in cats)
        assertTrue(PromoCategory.STACKS in cats)
        assertTrue(PromoCategory.MONTHLY_30D in cats)
        assertTrue(PromoCategory.VOICE_SMS in cats)
        assertFalse(PromoCategory.SHORT_BOOST in cats)

        val scored = PromoScorer.score(rollover5g)
        // 20 + 5 + 0.5 * 10 = 30.0 GB effective
        assertEquals(30.0, scored.effectiveGb, 0.0001)
        assertTrue(scored.plainReason.contains("rolls over"))
    }

    @Test
    fun formattingAndEdgeCaseLabelsHandleNegativesNanAndConnectingStates() {
        assertEquals("-0.4", PromoScorer.formatOneDecimal(-0.4))
        assertEquals("0.0", PromoScorer.formatOneDecimal(Double.NaN))

        val connectingEsim = BurnRateCalculator.project(
            totalGb = 0.0,
            dailyBurnGb = 0.0,
            calendarExpiryDays = 0,
            cycleProgressFraction = null,
            deckMaxGb = 12.0,
            isEsimOff = true,
            cachedAgeLabel = "Connecting…",
            tokenDaysRemaining = 5,
        )
        assertEquals("Connecting…, token 5d", connectingEsim.summaryLabel)

        val tinyAppOnly = pureMainBlueOffer.copy(
            id = "tiny-app",
            buckets = QuotaBuckets(mainGb = 0.0, appGb = 0.005),
        )
        val tinyScored = PromoScorer.score(tinyAppOnly)
        assertFalse(tinyScored.plainReason.contains("100% main quota"))
    }
}
