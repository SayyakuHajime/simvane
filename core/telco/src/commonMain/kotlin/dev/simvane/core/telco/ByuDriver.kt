package dev.simvane.core.telco

import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.StackingRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Wave 1 by.U driver (`pidaw-app.cx.byu.id`, Circles.Life CXOS).
 * Matches `Najihh/EnQuota/src/providers/byu.ts`:
 * - WebView `rubyToken` auth (`x-auth`, `Authorization: Bearer`, `Cookie: rubyToken=...`)
 * - AES-256-CBC decryption of `/v1/utility/configuration` to obtain `hmacSecretKey`
 * - Single-shot HMAC-SHA256 signed `POST /v3/orders` (`X-Signature`, `allowRetry = false`)
 */
class ByuDriver(
    private val transport: HttpTransport,
    private val nowEpochMs: () -> Long = ::currentTimeMillis,
    private val config: ByuClientConfig = ByuClientConfig(),
) : OperatorDriver {

    override val operator: Operator = Operator.BYU
    override val supportsSplitSync: Boolean = true

    override suspend fun requestOtp(msisdn: String): AuthStepResult =
        AuthStepResult.WebViewLoginRequired(
            operator = Operator.BYU,
            loginUrl = "https://www.byu.id/v2/login",
            targetCookieOrHeader = "rubyToken",
        )

    override suspend fun verifyOtp(
        msisdn: String,
        otpCode: String,
        challenge: AuthStepResult.OtpChallengeSent,
    ): AuthStepResult = AuthStepResult.Failure(
        reason = "by.U authenticates via in-app WebView rubyToken login rather than direct OTP.",
    )

    /**
     * Fetches and decrypts `/v1/utility/configuration` using the verified AES-256-CBC key
     * to obtain the live `hmacSecretKey` required for `POST /v3/orders`.
     */
    suspend fun fetchHmacSecretKey(): String {
        val response = transport.execute(
            HttpRequest(
                method = "GET",
                url = "$BASE_URL/v1/utility/configuration",
                headers = mapOf(
                    "Origin" to WEBFRONT_ORIGIN,
                    "Referer" to "$WEBFRONT_ORIGIN/",
                ),
            ),
        )
        requireOkResponse(Operator.BYU, response, "/v1/utility/configuration")
        require(config.configAesKey.length == 32) {
            "by.U config AES key is not configured (set simvane.byu.configAesKey in local.properties)"
        }
        val plaintext = CryptoPrimitives.aes256CbcDecryptBase64(
            base64IvPlusCiphertext = response.body,
            utf8Key32 = config.configAesKey,
        )
        val root = parseJsonObjectOrNull(plaintext)
            ?: error("by.U configuration decrypted to non-JSON payload")
        val data = root.obj("data") ?: root
        return data.str("hmacSecretKey", "hmac_secret_key")
            ?: root.str("hmacSecretKey", "hmac_secret_key")
            ?: error("by.U configuration missing hmacSecretKey")
    }

    fun buildAuthHeaders(token: SessionToken): Map<String, String> = linkedMapOf(
        "x-auth" to token.accessToken,
        "Authorization" to "Bearer ${token.accessToken}",
        "Cookie" to "rubyToken=${token.accessToken}",
        "Origin" to WEBFRONT_ORIGIN,
        "Referer" to "$WEBFRONT_ORIGIN/",
        "Content-Type" to "application/json",
    )

    override suspend fun syncBalance(
        simId: String,
        msisdn: String,
        token: SessionToken,
        radioState: SimRadioState,
        roleLabel: String,
    ): BalanceSyncResult = coroutineScope {
        val headers = buildAuthHeaders(token)
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val masked = PrefixRouter.maskMsisdn(normalized)

        val preKnownBillingId = token.secondaryToken?.takeIf { it.isNotBlank() }
        val detailsDeferred = async {
            val detailsResp = transport.execute(
                HttpRequest(
                    method = "GET",
                    url = "$BASE_URL/v2/service-account/details",
                    headers = headers,
                    timeoutMs = BALANCE_TIMEOUT_MS,
                ),
            )
            requireOkResponse(Operator.BYU, detailsResp, "/v2/service-account/details")
            val detailsRoot = parseJsonObjectOrNull(detailsResp.body)
            detailsRoot?.obj("data") ?: detailsRoot
        }

        val usageDeferred = if (preKnownBillingId != null) {
            async {
                val usageResp = transport.execute(
                    HttpRequest(
                        method = "GET",
                        url = "$BASE_URL/v2/account/usage?accountNumber=${percentEncode(preKnownBillingId)}",
                        headers = headers,
                        timeoutMs = BALANCE_TIMEOUT_MS,
                    ),
                )
                requireOkResponse(Operator.BYU, usageResp, "/v2/account/usage")
                val usageRoot = parseJsonObjectOrNull(usageResp.body)
                parseUsage(usageRoot?.obj("data") ?: usageRoot)
            }
        } else {
            null
        }

        val detailsData = detailsDeferred.await()
        val billingAccountId = detailsData?.str("billingAccountId", "accountNumber")
            ?: token.secondaryToken
            ?: normalized
        val pulsaIdr = detailsData?.lng("balance", "pulsa", "creditBalance") ?: 0L
        val masaAktif = detailsData?.str("activeUntil", "status") ?: "Always Active"

        val (buckets, expiryDays) = if (usageDeferred != null) {
            val preKnownResult = runCatching { usageDeferred.await() }
                .onFailure {
                    if (it is CancellationException || it is TelcoAuthExpiredException) throw it
                }
            if (preKnownResult.isSuccess) {
                preKnownResult.getOrThrow()
            } else if (billingAccountId != preKnownBillingId) {
                val usageResp = transport.execute(
                    HttpRequest(
                        method = "GET",
                        url = "$BASE_URL/v2/account/usage?accountNumber=${percentEncode(billingAccountId)}",
                        headers = headers,
                        timeoutMs = BALANCE_TIMEOUT_MS,
                    ),
                )
                requireOkResponse(Operator.BYU, usageResp, "/v2/account/usage")
                val usageRoot = parseJsonObjectOrNull(usageResp.body)
                parseUsage(usageRoot?.obj("data") ?: usageRoot)
            } else {
                throw preKnownResult.exceptionOrNull()!!
            }
        } else {
            val usageResp = transport.execute(
                HttpRequest(
                    method = "GET",
                    url = "$BASE_URL/v2/account/usage?accountNumber=${percentEncode(billingAccountId)}",
                    headers = headers,
                    timeoutMs = BALANCE_TIMEOUT_MS,
                ),
            )
            requireOkResponse(Operator.BYU, usageResp, "/v2/account/usage")
            val usageRoot = parseJsonObjectOrNull(usageResp.body)
            parseUsage(usageRoot?.obj("data") ?: usageRoot)
        }

        val account = SimAccount(
            id = simId,
            operator = Operator.BYU,
            roleLabel = roleLabel,
            msisdn = normalized,
            maskedMsisdn = masked,
            radioState = radioState,
            radioBadge = radioBadgeFor(radioState),
            buckets = buckets,
            quotaExpiryDays = expiryDays,
            simMasaAktifLabel = masaAktif,
            dailyBurnGb = 0.4,
            cycleProgressFraction = null,
            pulsaIdr = pulsaIdr,
            pulsaSafeLocked = true,
            tokenDaysRemaining = token.daysRemaining(nowEpochMs()),
            lastSyncedLabel = "Just now",
            authProtocolNote = "WebView rubyToken · CXOS HMAC-SHA256",
        )
        BalanceSyncResult(account = account, updatedCookies = token.cookies)
    }

    override suspend fun fetchOffers(
        simId: String,
        msisdn: String,
        token: SessionToken,
        cookies: Map<String, String>,
    ): List<PromoOffer> {
        val headers = buildAuthHeaders(token)
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val masked = PrefixRouter.maskMsisdn(normalized)
        return runCatching {
            val catalogResp = transport.execute(
                HttpRequest(
                    method = "GET",
                    url = "$BASE_URL/v1/items/grouped?productCategory=prepaid",
                    headers = headers,
                    timeoutMs = OFFERS_TIMEOUT_MS,
                ),
            )
            requireOkResponse(Operator.BYU, catalogResp, "/v1/items/grouped")
            val catalogRoot = parseJsonObjectOrNull(catalogResp.body)
            val catalogData = catalogRoot?.obj("data") ?: catalogRoot
            parseCatalogOffers(
                data = catalogData,
                simId = simId,
                maskedMsisdn = masked,
            )
        }.onFailure {
            if (it is CancellationException || it is TelcoAuthExpiredException) throw it
        }.getOrDefault(emptyList())
    }

    override suspend fun syncAccount(
        simId: String,
        msisdn: String,
        token: SessionToken,
        radioState: SimRadioState,
        roleLabel: String,
    ): SimSyncSnapshot = coroutineScope {
        val balanceDeferred = async {
            syncBalance(simId, msisdn, token, radioState, roleLabel)
        }
        val offersDeferred = async {
            fetchOffers(simId, msisdn, token, token.cookies)
        }
        val balance = balanceDeferred.await()
        val offers = offersDeferred.await()
        SimSyncSnapshot(account = balance.account, offers = offers)
    }

    override suspend fun createCheckoutOrder(
        token: SessionToken,
        offerId: String,
        paymentMethod: PaymentMethod,
    ): CheckoutOrder {
        val hmacSecret = fetchHmacSecretKey()
        val pmWire = when (paymentMethod) {
            PaymentMethod.QRIS -> "qris"
            PaymentMethod.PULSA -> "pulsa"
        }
        val compactBody = buildJsonObject {
            put("plan_id", offerId)
            put("payment_method", pmWire)
        }.toString()

        val signature = CryptoPrimitives.hmacSha256Hex(
            keyUtf8 = hmacSecret,
            messageUtf8 = compactBody,
        )

        val headers = buildAuthHeaders(token).toMutableMap().apply {
            put("X-Signature", signature)
        }

        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/v3/orders",
                headers = headers,
                body = compactBody,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        requireOkResponse(Operator.BYU, response, "/v3/orders")
        val root = parseJsonObjectOrNull(response.body)
            ?: throw TelcoHttpException(
                operator = Operator.BYU,
                statusCode = response.statusCode,
                message = "by.U /v3/orders returned non-JSON (HTTP ${response.statusCode})",
            )
        val data = root.obj("data") ?: root
        val orderId = data.str("orderId", "order_id", "id")
            ?: error("by.U /v3/orders missing orderId")

        return CheckoutOrder(
            orderId = orderId,
            operator = Operator.BYU,
            offerId = offerId,
            paymentMethod = paymentMethod,
            amountIdr = data.lng("totalAmount", "amount", "price") ?: 0L,
            qrPayload = data.str("qrString", "qrCode"),
            qrImageUrl = data.str("qrImageUrl", "qrUrl"),
            paymentUrl = data.str("paymentUrl", "payment_url"),
            expiresInSeconds = data.intVal("expiresIn", "expirySeconds") ?: 900,
            status = if (paymentMethod == PaymentMethod.PULSA) {
                OrderStatus.VERIFYING_CARRIER
            } else {
                OrderStatus.AWAITING_PAYMENT
            },
        )
    }

    override suspend fun pollOrderStatus(
        token: SessionToken,
        order: CheckoutOrder,
    ): OrderStatus {
        val response = transport.execute(
            HttpRequest(
                method = "GET",
                url = "$BASE_URL/v3/orders/${percentEncode(order.orderId)}",
                headers = buildAuthHeaders(token),
            ),
        )
        requireOkResponse(Operator.BYU, response, "/v3/orders/status")
        val root = parseJsonObjectOrNull(response.body) ?: return OrderStatus.TIMEOUT_CHECK_MANUALLY
        val data = root.obj("data") ?: root
        val status = data.str("status", "paymentStatus")?.lowercase().orEmpty()
        return when (status) {
            "paid", "completed", "success", "active", "activated" -> OrderStatus.ACTIVATED
            "expired" -> OrderStatus.EXPIRED
            "cancelled", "canceled", "failed" -> OrderStatus.CANCELLED
            "processing", "verifying" -> OrderStatus.VERIFYING_CARRIER
            else -> OrderStatus.AWAITING_PAYMENT
        }
    }

    private fun parseUsage(data: JsonObject?): Pair<QuotaBuckets, Int> {
        if (data == null) return QuotaBuckets(mainGb = 0.0) to 0
        var mainGb = 0.0
        var localGb = 0.0
        var appGb = 0.0
        var nightGb = 0.0
        var fupGb = 0.0
        var minExpiry = Int.MAX_VALUE

        val items: JsonArray = data.arr("data", "usage", "buckets", "quotas") ?: JsonArray(emptyList())
        for (el in items) {
            val obj = el.asObjectOrNull() ?: continue
            val label = (obj.str("name", "type", "category") ?: "").lowercase()
            val remaining = obj.dbl("remaining", "remainingData", "remainingGb") ?: 0.0
            val gb = toGb(remaining, obj.str("unit"))
            obj.intVal("expiryDays", "remainingDays", "daysLeft")?.let { d ->
                if (d in 1 until minExpiry) minExpiry = d
            }
            when {
                "local" in label -> localGb += gb
                "night" in label -> nightGb += gb
                "fup" in label -> fupGb += gb
                "app" in label || "topping" in label || "social" in label -> appGb += gb
                else -> mainGb += gb
            }
        }
        val expiryDays = if (minExpiry == Int.MAX_VALUE) {
            data.intVal("expiryDays", "remainingDays") ?: 0
        } else {
            minExpiry
        }
        return QuotaBuckets(
            mainGb = mainGb,
            localGb = localGb,
            appGb = appGb,
            nightGb = nightGb,
            fupGb = fupGb,
        ) to expiryDays
    }

    private fun parseCatalogOffers(
        data: JsonObject?,
        simId: String,
        maskedMsisdn: String,
    ): List<PromoOffer> {
        if (data == null) return emptyList()
        val rawItems = mutableListOf<Pair<JsonObject, String>>()
        data.arr("items", "plans")?.forEach { it.asObjectOrNull()?.let { obj -> rawItems += obj to "" } }
        data.arr("groups")?.forEach { groupEl ->
            val group = groupEl.asObjectOrNull() ?: return@forEach
            val groupName = group.str("name", "title", "category").orEmpty()
            group.arr("items", "plans")?.forEach { it.asObjectOrNull()?.let { obj -> rawItems += obj to groupName } }
        }

        return rawItems.mapNotNull { (obj, groupName) ->
            val id = obj.str("planId", "plan_id", "id") ?: return@mapNotNull null
            val title = obj.str("name", "title") ?: "by.U Plan"
            val price = obj.lng("price", "amount") ?: return@mapNotNull null
            val regularPrice = obj.lng("regularPrice", "originalPrice")
            val validity = obj.intVal("validityDays", "validity", "durationDays") ?: 30
            val mainGb = obj.dbl("mainGb", "quotaGb", "dataGb") ?: 0.0
            val rolloverGb = obj.dbl("rolloverGb") ?: 0.0
            val fiveGGb = obj.dbl("fiveGGb", "5gGb") ?: 0.0
            val appGb = obj.dbl("appGb", "toppingGb") ?: 0.0
            val fupGb = obj.dbl("fupGb") ?: 0.0
            val rule = parseStackingRule(obj.str("stackingRule"))
            val buckets = QuotaBuckets(
                mainGb = mainGb,
                rolloverGb = rolloverGb,
                fiveGGb = fiveGGb,
                appGb = appGb,
                fupGb = fupGb,
            )
            val desc = obj.str("description", "subtitle").orEmpty()
            val categories = classifyOfferCategories(
                title = title,
                description = desc,
                categoryName = groupName,
                buckets = buckets,
                validityDays = validity,
                stackingRule = rule,
            )
            PromoOffer(
                id = id,
                simId = simId,
                operatorCode = Operator.BYU.code,
                operatorName = Operator.BYU.displayName,
                maskedMsisdn = maskedMsisdn,
                title = title,
                buckets = buckets,
                validityDays = validity,
                priceIdr = price,
                regularPriceIdr = regularPrice,
                fupLabel = obj.str("fupLabel") ?: "No FUP cap",
                stackingRule = rule,
                supportsRollover = rolloverGb > 0.0 || detectRolloverSupport("$title $desc $groupName"),
                categories = categories,
            )
        }
    }

    companion object {
        internal const val BASE_URL = "https://pidaw-app.cx.byu.id"
        internal const val WEBFRONT_ORIGIN = "https://pidaw-webfront.cx.byu.id"
        private const val BALANCE_TIMEOUT_MS = 10_000L
        private const val OFFERS_TIMEOUT_MS = 8_000L
        private const val AUTH_CHECKOUT_TIMEOUT_MS = 25_000L
    }
}
