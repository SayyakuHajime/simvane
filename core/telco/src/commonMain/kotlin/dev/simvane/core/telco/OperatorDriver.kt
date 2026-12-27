package dev.simvane.core.telco

import dev.simvane.core.scoring.PromoCategory
import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.StackingRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Shared tolerant JSON parser for Indonesian carrier APIs that frequently vary
 * between string and numeric JSON fields or add undocumented keys.
 */
internal val TelcoJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

class TelcoAuthExpiredException(
    val operator: Operator,
    val statusCode: Int,
    message: String = "${operator.displayName} session expired (HTTP $statusCode)",
) : Exception(message)

class TelcoHttpException(
    val operator: Operator,
    val statusCode: Int,
    message: String,
) : Exception(message)

class OrderCreationPartialFailure(
    val orderId: String,
    cause: Throwable,
    message: String = "Order $orderId was created at step 1, but payment initiation failed: ${cause.message}",
) : Exception(message, cause)

data class BalanceSyncResult(
    val account: SimAccount,
    val updatedCookies: Map<String, String> = emptyMap(),
    val inlineOffers: List<PromoOffer>? = null,
)

interface OperatorDriver {
    val operator: Operator

    /**
     * True when the driver overrides [syncBalance] and [fetchOffers] independently so
     * repositories can overlap balance and offer fetches without double-calling [syncAccount].
     */
    val supportsSplitSync: Boolean get() = false

    suspend fun requestOtp(msisdn: String): AuthStepResult

    suspend fun verifyOtp(
        msisdn: String,
        otpCode: String,
        challenge: AuthStepResult.OtpChallengeSent,
    ): AuthStepResult

    suspend fun syncAccount(
        simId: String,
        msisdn: String,
        token: SessionToken,
        radioState: SimRadioState = SimRadioState.ACTIVE_DATA,
        roleLabel: String = operator.displayName,
    ): SimSyncSnapshot

    /**
     * Fast-path balance + quota sync (Phase 1 of progressive sync).
     * Implementations should execute only the endpoints needed to render SIM cards
     * in minimal round-trips (ideally 1 RTT).
     */
    suspend fun syncBalance(
        simId: String,
        msisdn: String,
        token: SessionToken,
        radioState: SimRadioState = SimRadioState.ACTIVE_DATA,
        roleLabel: String = operator.displayName,
    ): BalanceSyncResult {
        val snapshot = syncAccount(simId, msisdn, token, radioState, roleLabel)
        return BalanceSyncResult(
            account = snapshot.account,
            updatedCookies = token.cookies,
            inlineOffers = snapshot.offers,
        )
    }

    /**
     * Offer catalog fetch (Phase 2 of progressive sync).
     * Can run concurrently with [syncBalance] so promo searches never block Deck balances.
     */
    suspend fun fetchOffers(
        simId: String,
        msisdn: String,
        token: SessionToken,
        cookies: Map<String, String> = token.cookies,
    ): List<PromoOffer> = emptyList()

    suspend fun createCheckoutOrder(
        token: SessionToken,
        offerId: String,
        paymentMethod: PaymentMethod,
    ): CheckoutOrder

    suspend fun pollOrderStatus(
        token: SessionToken,
        order: CheckoutOrder,
    ): OrderStatus
}

internal fun parseJsonObjectOrNull(raw: String): JsonObject? =
    runCatching { TelcoJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()

internal fun JsonObject.str(vararg keys: String): String? {
    for (key in keys) {
        val el = this[key] ?: continue
        val prim = el as? JsonPrimitive ?: continue
        val value = prim.contentOrNull
        if (!value.isNullOrBlank()) return value
    }
    return null
}

internal fun JsonObject.dbl(vararg keys: String): Double? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.doubleOrNull?.let { return it }
        prim.contentOrNull?.replace(",", ".")?.toDoubleOrNull()?.let { return it }
    }
    return null
}

private val DOTTED_THOUSANDS_REGEX = Regex("""^-?\d{1,3}(\.\d{3})+$""")

internal fun JsonObject.lng(vararg keys: String): Long? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.longOrNull?.let { return it }
        if (prim.isString) {
            val content = prim.contentOrNull?.trim()
            if (content != null && DOTTED_THOUSANDS_REGEX.matches(content)) {
                content.replace(".", "").toLongOrNull()?.let { return it }
            }
        }
        prim.doubleOrNull?.let { return it.toLong() }
        prim.contentOrNull?.filter { it.isDigit() || it == '-' }?.toLongOrNull()?.let { return it }
    }
    return null
}

internal fun JsonObject.intVal(vararg keys: String): Int? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.intOrNull?.let { return it }
        if (prim.isString) {
            val content = prim.contentOrNull?.trim()
            if (content != null && DOTTED_THOUSANDS_REGEX.matches(content)) {
                content.replace(".", "").toIntOrNull()?.let { return it }
            }
        }
        prim.doubleOrNull?.let { return it.toInt() }
        prim.contentOrNull?.filter { it.isDigit() || it == '-' }?.toIntOrNull()?.let { return it }
    }
    return null
}

internal fun JsonObject.obj(vararg keys: String): JsonObject? {
    for (key in keys) {
        val candidate = this[key] as? JsonObject
        if (candidate != null) return candidate
    }
    return null
}

internal fun JsonObject.arr(vararg keys: String): JsonArray? {
    for (key in keys) {
        val candidate = this[key] as? JsonArray
        if (candidate != null) return candidate
    }
    return null
}

internal fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject

internal fun formatCookieHeader(cookies: Map<String, String>): String =
    cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }

internal fun radioBadgeFor(state: SimRadioState): String = when (state) {
    SimRadioState.ACTIVE_DATA -> "Active Data"
    SimRadioState.STANDBY_ON -> "Standby"
    SimRadioState.ESIM_OFF -> "eSIM Off"
}

internal fun toGb(value: Double, unit: String?): Double = when (unit?.trim()?.uppercase()) {
    "MB", "MIB" -> value / 1024.0
    "KB", "KIB" -> value / (1024.0 * 1024.0)
    "B", "BYTES" -> value / (1024.0 * 1024.0 * 1024.0)
    else -> value
}

internal fun requireOkResponse(operator: Operator, response: HttpResponse, context: String) {
    if (response.statusCode == 401 || response.statusCode == 403) {
        throw TelcoAuthExpiredException(
            operator = operator,
            statusCode = response.statusCode,
            message = "${operator.displayName} $context unauthorized (HTTP ${response.statusCode})",
        )
    }
    if (response.statusCode !in 200..299) {
        throw TelcoHttpException(
            operator = operator,
            statusCode = response.statusCode,
            message = "${operator.displayName} $context failed (HTTP ${response.statusCode})",
        )
    }
}

internal fun percentEncode(value: String): String {
    val bytes = value.encodeToByteArray()
    val hex = "0123456789ABCDEF"
    return buildString(bytes.size) {
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (isUnreserved) {
                append(c.toChar())
            } else {
                append('%')
                append(hex[c ushr 4])
                append(hex[c and 0x0F])
            }
        }
    }
}

internal fun percentDecode(value: String): String {
    if ('%' !in value) return value
    val out = ByteArray(value.length)
    var outLen = 0
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        if (ch == '%' && i + 2 < value.length) {
            val hi = value[i + 1].digitToIntOrNull(16)
            val lo = value[i + 2].digitToIntOrNull(16)
            if (hi != null && lo != null) {
                out[outLen++] = ((hi shl 4) or lo).toByte()
                i += 3
                continue
            }
        }
        val bytes = ch.toString().encodeToByteArray()
        for (b in bytes) {
            out[outLen++] = b
        }
        i++
    }
    return out.copyOf(outLen).decodeToString()
}

internal fun parseStackingRule(raw: String?): StackingRule = when (raw?.uppercase()) {
    "OVERWRITES_MAIN", "OVERWRITE" -> StackingRule.OVERWRITES_MAIN
    "STACKS", "STACK" -> StackingRule.STACKS
    else -> StackingRule.UNKNOWN
}

/**
 * Formats [epochMs] as UTC ISO-8601 (`YYYY-MM-DDTHH:MM:SSZ`) using Howard Hinnant's civil-from-days
 * algorithm so `:core:telco` stays pure KMP without `java.time`.
 */
internal fun formatUtcIso8601(epochMs: Long): String {
    val totalSeconds = epochMs / 1000L
    val days = if (totalSeconds >= 0) totalSeconds / 86_400L else (totalSeconds - 86_399L) / 86_400L
    val secOfDay = ((totalSeconds % 86_400L) + 86_400L) % 86_400L
    val hour = (secOfDay / 3600L).toInt()
    val minute = ((secOfDay % 3600L) / 60L).toInt()
    val second = (secOfDay % 60L).toInt()

    val z = days + 719_468L
    val era = (if (z >= 0) z else z - 146_096L) / 146_097L
    val doe = (z - era * 146_097L).toInt()
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    var year = yoe + era * 400L
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = doy - (153 * mp + 2) / 5 + 1
    val month = mp + (if (mp < 10) 3 else -9)
    if (month <= 2) year += 1

    fun pad2(n: Int): String = n.toString().padStart(2, '0')
    val yearStr = year.toString().padStart(4, '0')
    return "$yearStr-${pad2(month)}-${pad2(day)}T${pad2(hour)}:${pad2(minute)}:${pad2(second)}Z"
}

private val QUOTA_TEXT_REGEX = Regex("""(\d+(?:[.,]\d+)?)\s*(GB|MB|KB)""", RegexOption.IGNORE_CASE)
private val ISO_DATE_REGEX = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})""")
private val DMY_DATE_REGEX = Regex("""(\d{1,2})[-/](\d{1,2})[-/](\d{4})""")
private val NAMED_DATE_REGEX = Regex("""(\d{1,2})\s+([A-Za-z]{3,9})\s+(\d{4})""")
private val COMPACT_DATE_REGEX = Regex("""^(\d{4})(\d{2})(\d{2})""")

/**
 * Extracts a GB value from strings like `"12.5 GB"`, `"500 MB"`, `"2,5GB"`.
 */
internal fun parseQuotaGbFromText(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val match = QUOTA_TEXT_REGEX.find(raw) ?: return null
    val amount = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    return toGb(amount, match.groupValues[2])
}

/**
 * Parses common Indonesian carrier expiry date strings (`YYYY-MM-DD`, `DD/MM/YYYY`, `DD-MM-YYYY`,
 * `DD Mon YYYY`) into positive days remaining relative to [nowEpochMs].
 */
internal fun daysUntilDateString(raw: String?, nowEpochMs: Long): Int? {
    if (raw.isNullOrBlank()) return null
    val text = raw.trim()

    // Pure Unix epoch seconds (10 digits) or millis (13 digits)
    val digitsOnly = text.all { it.isDigit() }
    if (digitsOnly && (text.length == 10 || text.length == 13)) {
        val epochMs = text.toLongOrNull()?.let { if (text.length == 10) it * 1000L else it }
        if (epochMs != null && epochMs > 1_500_000_000_000L) {
            val diffDays = ((epochMs - nowEpochMs) / 86_400_000L).toInt()
            return diffDays.coerceAtLeast(0)
        }
    }

    var year: Int? = null
    var month: Int? = null
    var day: Int? = null

    val iso = ISO_DATE_REGEX.find(text)
    if (iso != null) {
        year = iso.groupValues[1].toIntOrNull()
        month = iso.groupValues[2].toIntOrNull()
        day = iso.groupValues[3].toIntOrNull()
    } else {
        val dmy = DMY_DATE_REGEX.find(text)
        if (dmy != null) {
            day = dmy.groupValues[1].toIntOrNull()
            month = dmy.groupValues[2].toIntOrNull()
            year = dmy.groupValues[3].toIntOrNull()
        } else {
            val named = NAMED_DATE_REGEX.find(text)
            if (named != null) {
                day = named.groupValues[1].toIntOrNull()
                month = parseMonthName(named.groupValues[2])
                year = named.groupValues[3].toIntOrNull()
            } else {
                val compact = COMPACT_DATE_REGEX.find(text)
                if (compact != null) {
                    year = compact.groupValues[1].toIntOrNull()
                    month = compact.groupValues[2].toIntOrNull()
                    day = compact.groupValues[3].toIntOrNull()
                }
            }
        }
    }

    val y = year ?: return null
    val m = month ?: return null
    val d = day ?: return null
    if (m !in 1..12 || d !in 1..31 || y !in 2020..2100) return null

    val targetDays = daysFromCivil(y, m, d)
    val nowDays = nowEpochMs / 86_400_000L
    val diff = (targetDays - nowDays).toInt()
    return diff.coerceAtLeast(0)
}

internal fun classifyQuotaCategory(rawLabel: String): QuotaCategory {
    val low = rawLabel.lowercase()
    return when {
        "rollover" in low || "roll over" in low || "akumulasi" in low || "carry" in low -> QuotaCategory.ROLLOVER
        "5g" in low -> QuotaCategory.FIVE_G
        "local" in low || "lokal" in low || "area" in low -> QuotaCategory.LOCAL
        "night" in low || "malam" in low || "mds" in low || "01-06" in low -> QuotaCategory.NIGHT
        "app" in low || "sosmed" in low || "video" in low || "maxstream" in low || "games" in low || "bonus" in low -> QuotaCategory.APP
        else -> QuotaCategory.MAIN
    }
}

internal fun detectRolloverSupport(rawText: String): Boolean {
    val low = rawText.lowercase()
    return "rollover" in low ||
        "roll over" in low ||
        "akumulasi" in low ||
        "carry over" in low ||
        "carryover" in low ||
        "sisa kuota" in low
}

internal fun classifyOfferCategories(
    title: String,
    description: String = "",
    categoryName: String = "",
    buckets: QuotaBuckets,
    validityDays: Int,
    stackingRule: StackingRule,
    hasVoiceOrSms: Boolean = false,
): Set<PromoCategory> {
    val combined = "$title $description $categoryName".lowercase()
    return buildSet {
        if (buckets.rolloverGb > 0.0 || detectRolloverSupport(combined)) {
            add(PromoCategory.ROLLOVER)
        }
        if (buckets.fiveGGb > 0.0 || "5g" in combined) {
            add(PromoCategory.FIVE_G)
        }
        if (stackingRule == StackingRule.STACKS) {
            add(PromoCategory.STACKS)
        }
        if (validityDays in 25..35) {
            add(PromoCategory.MONTHLY_30D)
        }
        if (validityDays < 25) {
            add(PromoCategory.SHORT_BOOST)
        }
        if (buckets.localGb > 0.0 || "local" in combined || "lokal" in combined || "regional" in combined) {
            add(PromoCategory.LOCAL_DEAL)
        }
        if (buckets.appGb > 0.0 ||
            "video" in combined || "youtube" in combined || "tiktok" in combined ||
            "netflix" in combined || "maxstream" in combined || "sosmed" in combined ||
            "social" in combined || "game" in combined || "music" in combined ||
            "stream" in combined || "chat" in combined
        ) {
            add(PromoCategory.APP_STREAM)
        }
        if (buckets.nightGb > 0.0 || "night" in combined || "malam" in combined || "01-06" in combined || "00-06" in combined) {
            add(PromoCategory.NIGHT)
        }
        if (hasVoiceOrSms ||
            "nelpon" in combined || "telpon" in combined || "telepon" in combined ||
            "voice" in combined || "menit" in combined || "sms" in combined
        ) {
            add(PromoCategory.VOICE_SMS)
        }
        if ("roam" in combined || "umroh" in combined || "haji" in combined ||
            "singapore" in combined || "malaysia" in combined || "japan" in combined ||
            "internasional" in combined || "overseas" in combined
        ) {
            add(PromoCategory.ROAMING)
        }
    }
}

private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val mp = month + if (month > 2) -3 else 9
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

private fun parseMonthName(raw: String): Int? = when (raw.lowercase().take(3)) {
    "jan" -> 1
    "feb" -> 2
    "mar" -> 3
    "apr" -> 4
    "may", "mei" -> 5
    "jun" -> 6
    "jul" -> 7
    "aug", "agu" -> 8
    "sep" -> 9
    "oct", "okt" -> 10
    "nov" -> 11
    "dec", "des" -> 12
    else -> null
}
