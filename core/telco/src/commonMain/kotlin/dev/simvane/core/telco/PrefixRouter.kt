package dev.simvane.core.telco

/**
 * Indonesian MSISDN normalizer, display masker, and prefix-to-operator router.
 */
object PrefixRouter {

    private val byuSixDigitPrefixes = setOf(
        "085154", "085155", "085156", "085157", "085158", "085159",
    )
    private val byuFiveDigitPrefixes = setOf(
        "08517", "08518",
    )
    private val telkomselFourDigitPrefixes = setOf(
        "0811", "0812", "0813", "0821", "0822", "0823", "0851", "0852", "0853",
    )
    private val indosatFourDigitPrefixes = setOf(
        "0814", "0815", "0816", "0855", "0856", "0857", "0858",
    )

    /**
     * Normalizes Indonesian mobile numbers (`08...`, `628...`, `+628...`, `00628...`, with spaces/dashes)
     * into canonical `628...` digits-only MSISDN format.
     */
    fun normalizeMsisdn(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return when {
            digits.startsWith("00620") -> "62" + digits.drop(5)
            digits.startsWith("0062") -> "62" + digits.drop(4)
            digits.startsWith("620") -> "62" + digits.drop(3)
            digits.startsWith("62") -> digits
            digits.startsWith("0") -> "62" + digits.drop(1)
            digits.startsWith("8") -> "62$digits"
            else -> digits
        }
    }

    /**
     * Formats an Indonesian MSISDN as `0812 •••• 4821` for safe UI display.
     * Short inputs (`< 10` digits) are still masked rather than returned in cleartext.
     */
    fun maskMsisdn(raw: String): String {
        val local = toLocalFormat(raw)
        if (local.isEmpty()) return ""
        if (local.length < 10) {
            return if (local.length <= 4) {
                "•".repeat(local.length)
            } else {
                "${local.take(2)} •••• ${local.takeLast(2)}"
            }
        }
        return "${local.take(4)} •••• ${local.takeLast(4)}"
    }

    /**
     * Routes an Indonesian MSISDN to its Wave 1 [Operator] by prefix.
     * Checks longer by.U prefixes before 4-digit Telkomsel / Indosat IM3 prefixes.
     * Requires a valid Indonesian local length (`10..13` digits).
     */
    fun detectOperator(raw: String): Operator? {
        val local = toLocalFormat(raw)
        if (local.length !in 10..13) return null

        if (local.substring(0, 6) in byuSixDigitPrefixes) {
            return Operator.BYU
        }
        if (local.substring(0, 5) in byuFiveDigitPrefixes) {
            return Operator.BYU
        }
        val four = local.substring(0, 4)
        return when (four) {
            in telkomselFourDigitPrefixes -> Operator.TELKOMSEL
            in indosatFourDigitPrefixes -> Operator.IM3
            else -> null
        }
    }

    private fun toLocalFormat(raw: String): String {
        val normalized = normalizeMsisdn(raw)
        return if (normalized.startsWith("62")) {
            "0" + normalized.drop(2)
        } else {
            normalized
        }
    }
}
