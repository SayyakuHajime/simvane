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
 * Wave 1 Indosat myIM3 driver (`myim3api1.ioh.co.id/api/v2`).
 * Matches verified `Najihh/EnQuota/src/providers/indosat.ts` wire protocol:
 * - Salted SHA-512 `x-imi-oauth` (`REQBODY=<body>&SALT=<1-based-odd-chars(token)>`)
 * - Salted SHA-512 `X-IMI-HASH` (`parent$BROWSER$82.2.0$<token>&SALT=<1-based-odd-chars(uid)>`)
 * - F5 WAF cookie forwarding across guest token, OTP, dashboard, and checkout calls
 * - Single-shot `/packages/activate` + `/payment/payment` (`allowRetry = false`)
 */
class IndosatDriver(
    private val transport: HttpTransport,
    private val nowEpochMs: () -> Long = ::currentTimeMillis,
    private val config: IndosatClientConfig = IndosatClientConfig(),
) : OperatorDriver {

    override val operator: Operator = Operator.IM3
    override val supportsSplitSync: Boolean = true

    private val deviceId: String get() = config.deviceId

    fun buildSignedHeaders(
        bodyStr: String,
        token: String,
        cookies: Map<String, String> = emptyMap(),
        uid: String = buildUid(nowEpochMs()),
    ): Map<String, String> {
        val activeToken = token.ifBlank { deviceId }
        val oauthSalt = oddPositionChars(activeToken)
        val oauthDigest = CryptoPrimitives.sha512Hex("REQBODY=$bodyStr&SALT=$oauthSalt")

        val hashSalt = oddPositionChars(uid)
        val hashData = "parent\$$OS\$$APP_VERSION\$$activeToken"
        val hashDigest = CryptoPrimitives.sha512Hex("$hashData&SALT=$hashSalt")

        val mergedCookies = linkedMapOf<String, String>().apply {
            if (config.bui.isNotBlank()) put("BUI", config.bui)
            putAll(cookies.filterKeys { !it.startsWith("_") })
        }

        return linkedMapOf(
            "Authorization" to config.authorizationHeader,
            "X-IMI-SERVICEKEY" to config.serviceKey,
            "X-IMI-TOKENID" to activeToken,
            "X-IMI-UID" to uid,
            "X-IMI-HASH" to hashDigest,
            "x-imi-oauth" to oauthDigest,
            "X-IMI-App-OS" to OS,
            "X-IMI-APPVERSION" to APP_VERSION,
            "X-IMI-CHANNEL" to CHANNEL,
            "X-IMI-LANGUAGE" to LANGUAGE,
            "X-DEVICEID" to deviceId,
            "X-DEVICENAME" to DEVICE_NAME,
            "Content-Type" to "application/json",
            "User-Agent" to USER_AGENT,
            "Origin" to ORIGIN,
            "Referer" to "$ORIGIN/",
            "Cookie" to formatCookieHeader(mergedCookies),
        )
    }

    override suspend fun requestOtp(msisdn: String): AuthStepResult {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val guestBody = "{}"
        val guestResp = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/token/guest",
                headers = buildSignedHeaders(bodyStr = guestBody, token = deviceId),
                body = guestBody,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        val guestJson = parseJsonObjectOrNull(guestResp.body)
        val guestData = guestJson?.obj("data") ?: guestJson
        val guestToken = guestData?.str("tokenid", "token", "accessToken", "guestToken")
        if (guestResp.statusCode !in 200..299 || guestToken.isNullOrBlank()) {
            return AuthStepResult.Failure(
                reason = guestJson?.str("message")
                    ?: "Indosat guest token fetch failed (HTTP ${guestResp.statusCode})",
            )
        }

        val f5Cookies = guestResp.setCookies()
        val otpBody = buildJsonObject {
            put("msisdn", normalized)
            put("action", "register")
        }.toString()
        val otpResp = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/otp/send/v1",
                headers = buildSignedHeaders(
                    bodyStr = otpBody,
                    token = guestToken,
                    cookies = f5Cookies,
                ),
                body = otpBody,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        if (otpResp.statusCode == 429) {
            return AuthStepResult.Failure(
                reason = "Indosat OTP rate limited (HTTP 429)",
                isRateLimited = true,
            )
        }
        val otpJson = parseJsonObjectOrNull(otpResp.body)
        val otpStatus = otpJson?.str("status")
        if (otpResp.statusCode !in 200..299 || (otpStatus != null && otpStatus != "0")) {
            return AuthStepResult.Failure(
                reason = otpJson?.str("message") ?: "Indosat OTP send failed (HTTP ${otpResp.statusCode})",
            )
        }
        val otpData = otpJson?.obj("data") ?: otpJson
        val refId = otpJson?.str("transid", "transId")
            ?: otpData?.str("transid", "transId", "referenceId", "otpId")
            ?: guestToken

        val mergedCookies = linkedMapOf<String, String>().apply {
            putAll(f5Cookies)
            putAll(otpResp.setCookies())
            put("_guestToken", guestToken)
        }
        return AuthStepResult.OtpChallengeSent(
            operator = Operator.IM3,
            referenceId = refId,
            cookies = mergedCookies,
        )
    }

    override suspend fun verifyOtp(
        msisdn: String,
        otpCode: String,
        challenge: AuthStepResult.OtpChallengeSent,
    ): AuthStepResult {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val guestToken = challenge.cookies["_guestToken"] ?: challenge.referenceId
        val wireCookies = challenge.cookies.filterKeys { !it.startsWith("_") }

        val valBody = buildJsonObject {
            put("transid", challenge.referenceId)
            put("otp", otpCode.trim())
        }.toString()

        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/otp/validate/v1",
                headers = buildSignedHeaders(
                    bodyStr = valBody,
                    token = guestToken,
                    cookies = wireCookies,
                ),
                body = valBody,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        val root = parseJsonObjectOrNull(response.body)
        val status = root?.str("status")
        val data = root?.obj("data") ?: root
        val accessToken = data?.str("tokenid", "token", "accessToken", "access_token")
        val uid = data?.str("uid", "userId", "subscriberId") ?: normalized
        if (response.statusCode !in 200..299 || (status != null && status != "0") || accessToken.isNullOrBlank()) {
            return AuthStepResult.Failure(
                reason = root?.str("message") ?: "Indosat OTP validate failed (HTTP ${response.statusCode})",
            )
        }

        val mergedCookies = linkedMapOf<String, String>().apply {
            putAll(wireCookies)
            putAll(response.setCookies())
        }
        val now = nowEpochMs()
        val ttlSeconds = data.lng("expiresIn", "expires_in") ?: DEFAULT_TOKEN_TTL_SECONDS
        return AuthStepResult.Authenticated(
            token = SessionToken(
                simId = normalized,
                operator = Operator.IM3,
                accessToken = accessToken,
                secondaryToken = uid,
                cookies = mergedCookies,
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + (ttlSeconds * 1000L),
            ),
        )
    }

    override suspend fun syncBalance(
        simId: String,
        msisdn: String,
        token: SessionToken,
        radioState: SimRadioState,
        roleLabel: String,
    ): BalanceSyncResult {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val masked = PrefixRouter.maskMsisdn(normalized)
        val emptyBody = "{}"

        val dashboardResp = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/dashboard/get/v4",
                headers = buildSignedHeaders(
                    bodyStr = emptyBody,
                    token = token.accessToken,
                    cookies = token.cookies,
                ),
                body = emptyBody,
                timeoutMs = BALANCE_TIMEOUT_MS,
            ),
        )
        requireOkResponse(Operator.IM3, dashboardResp, "/dashboard/get/v4")

        val dashRoot = parseJsonObjectOrNull(dashboardResp.body)
        val dashStatus = dashRoot?.str("status")
        if (dashStatus != null && dashStatus != "0") {
            val msg = dashRoot.str("message") ?: "myIM3 session error ($dashStatus)"
            if (dashStatus == "401" || msg.contains("token", ignoreCase = true) || msg.contains("session", ignoreCase = true)) {
                throw TelcoAuthExpiredException(Operator.IM3, 401, msg)
            }
            throw TelcoHttpException(
                operator = Operator.IM3,
                statusCode = dashboardResp.statusCode,
                message = "myIM3 /dashboard/get/v4 failed ($dashStatus): $msg",
            )
        }
        val dashData = dashRoot?.obj("data") ?: dashRoot
        val prepaidInfo = dashData?.obj("prepaidinfo")
        val packData = dashData?.obj("packdata")
        val pulsaIdr = prepaidInfo?.lng("balance")
            ?: packData?.lng("lastbalance")
            ?: dashData?.lng("balance", "pulsa", "credit")
            ?: 0L
        val masaAktif = dashData?.str("cardactiveuntil")
            ?: prepaidInfo?.str("cardactiveuntil")
            ?: dashData?.str("activePeriod", "graceDate")
            ?: "Active"
        val parsed = parseDashboardQuota(dashData)
        val impoin = dashData?.obj("impoinDetails")?.lng("totalPoints")
            ?: dashData?.obj("impoints")?.lng("value")
        val mergedCookies = token.cookies + dashboardResp.setCookies()

        val account = SimAccount(
            id = simId,
            operator = Operator.IM3,
            roleLabel = roleLabel,
            msisdn = normalized,
            maskedMsisdn = masked,
            radioState = radioState,
            radioBadge = radioBadgeFor(radioState),
            buckets = parsed.buckets,
            quotaDetails = parsed.quotaDetails,
            voiceSmsAllowances = parsed.allowances,
            quotaExpiryDays = parsed.expiryDays,
            simMasaAktifLabel = masaAktif,
            dailyBurnGb = 0.6,
            cycleProgressFraction = null,
            pulsaIdr = pulsaIdr,
            pulsaSafeLocked = true,
            loyaltyPoints = impoin,
            loyaltyLabel = if (impoin != null) "IMPoin" else null,
            tokenDaysRemaining = token.daysRemaining(nowEpochMs()),
            lastSyncedLabel = "Just now",
            authProtocolNote = "myIM3 session",
        )
        return BalanceSyncResult(account = account, updatedCookies = mergedCookies)
    }

    override suspend fun fetchOffers(
        simId: String,
        msisdn: String,
        token: SessionToken,
        cookies: Map<String, String>,
    ): List<PromoOffer> = coroutineScope {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val masked = PrefixRouter.maskMsisdn(normalized)
        val emptyBody = "{}"

        val cvmDeferred = async {
            runCatching {
                val packsResp = transport.execute(
                    HttpRequest(
                        method = "POST",
                        url = "$BASE_URL/personalization/packs",
                        headers = buildSignedHeaders(
                            bodyStr = emptyBody,
                            token = token.accessToken,
                            cookies = cookies,
                        ),
                        body = emptyBody,
                        timeoutMs = OFFERS_TIMEOUT_MS,
                    ),
                )
                requireOkResponse(Operator.IM3, packsResp, "/personalization/packs")
                val packsRoot = parseJsonObjectOrNull(packsResp.body)
                val packsData = packsRoot?.obj("data") ?: packsRoot
                parsePersonalizationPacks(
                    data = packsData,
                    simId = simId,
                    maskedMsisdn = masked,
                )
            }.onFailure {
                if (it is CancellationException || it is TelcoAuthExpiredException) throw it
            }.getOrDefault(emptyList())
        }

        val searchDeferreds = listOf("freedom", "rollover").map { searchTerm ->
            async {
                runCatching {
                    val searchBody = buildJsonObject {
                        put("SEARCH_TERM", searchTerm)
                        put("servicename", "GET PACKAGE")
                    }.toString()
                    val searchResp = transport.execute(
                        HttpRequest(
                            method = "POST",
                            url = "$BASE_URL/packages/search",
                            headers = buildSignedHeaders(
                                bodyStr = searchBody,
                                token = token.accessToken,
                                cookies = cookies,
                            ),
                            body = searchBody,
                            timeoutMs = OFFERS_TIMEOUT_MS,
                        ),
                    )
                    requireOkResponse(Operator.IM3, searchResp, "/packages/search")
                    val searchRoot = parseJsonObjectOrNull(searchResp.body)
                    val searchData = searchRoot?.obj("data") ?: searchRoot
                    parseSearchCategories(
                        data = searchData,
                        simId = simId,
                        maskedMsisdn = masked,
                        fallbackCategory = searchTerm,
                    )
                }.onFailure {
                    if (it is CancellationException || it is TelcoAuthExpiredException) throw it
                }.getOrDefault(emptyList())
            }
        }

        val seenOfferIds = linkedSetOf<String>()
        val combined = buildList {
            addAll(cvmDeferred.await())
            for (d in searchDeferreds) {
                addAll(d.await())
            }
        }
        combined.filter { seenOfferIds.add(it.id) }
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
        var offers = offersDeferred.await()
        if (offers.isEmpty() && balance.updatedCookies != token.cookies) {
            offers = fetchOffers(simId, msisdn, token, balance.updatedCookies)
        }
        SimSyncSnapshot(account = balance.account, offers = offers)
    }

    override suspend fun createCheckoutOrder(
        token: SessionToken,
        offerId: String,
        paymentMethod: PaymentMethod,
    ): CheckoutOrder {
        val activateBody = buildJsonObject {
            put("packageId", offerId)
            put("paymentMethod", if (paymentMethod == PaymentMethod.QRIS) "QRIS" else "PULSA")
        }.toString()

        val activateResp = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/packages/activate",
                headers = buildSignedHeaders(
                    bodyStr = activateBody,
                    token = token.accessToken,
                    cookies = token.cookies,
                ),
                body = activateBody,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        requireOkResponse(Operator.IM3, activateResp, "/packages/activate")
        val activateRoot = parseJsonObjectOrNull(activateResp.body)
            ?: throw TelcoHttpException(
                operator = Operator.IM3,
                statusCode = activateResp.statusCode,
                message = "Indosat /packages/activate returned non-JSON (HTTP ${activateResp.statusCode})",
            )
        val activateData = activateRoot.obj("data") ?: activateRoot
        val orderId = activateData.str("orderId", "transactionId", "transId", "transid")
            ?: throw TelcoHttpException(
                operator = Operator.IM3,
                statusCode = activateResp.statusCode,
                message = "Indosat /packages/activate missing orderId",
            )
        val amount = activateData.lng("amount", "price", "totalAmount") ?: 0L

        if (paymentMethod == PaymentMethod.PULSA) {
            return CheckoutOrder(
                orderId = orderId,
                operator = Operator.IM3,
                offerId = offerId,
                paymentMethod = PaymentMethod.PULSA,
                amountIdr = amount,
                status = OrderStatus.VERIFYING_CARRIER,
            )
        }

        val step2Cookies = linkedMapOf<String, String>().apply {
            putAll(token.cookies)
            putAll(activateResp.setCookies())
        }
        val paymentBody = buildJsonObject {
            put("orderId", orderId)
            put("channel", "OTTOCASH_QRIS")
        }.toString()
        val step2Headers = buildSignedHeaders(
            bodyStr = paymentBody,
            token = token.accessToken,
            cookies = step2Cookies,
        )

        val payData = try {
            val paymentResp = transport.execute(
                HttpRequest(
                    method = "POST",
                    url = "$BASE_URL/payment/payment",
                    headers = step2Headers,
                    body = paymentBody,
                    followRedirects = false,
                    allowRetry = false,
                    timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
                ),
            )
            requireOkResponse(Operator.IM3, paymentResp, "/payment/payment")
            val payRoot = parseJsonObjectOrNull(paymentResp.body)
                ?: throw TelcoHttpException(
                    operator = Operator.IM3,
                    statusCode = paymentResp.statusCode,
                    message = "Indosat /payment/payment returned non-JSON (HTTP ${paymentResp.statusCode})",
                )
            payRoot.obj("data") ?: payRoot
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            throw OrderCreationPartialFailure(orderId = orderId, cause = t)
        }

        return CheckoutOrder(
            orderId = payData.str("orderId", "transactionId") ?: orderId,
            operator = Operator.IM3,
            offerId = offerId,
            paymentMethod = PaymentMethod.QRIS,
            amountIdr = payData.lng("amount", "totalAmount") ?: amount,
            qrPayload = payData.str("qrString", "qrPayload", "qrCode"),
            qrImageUrl = payData.str("qrUrl", "qrImageUrl"),
            paymentUrl = payData.str("paymentUrl", "redirectUrl"),
            expiresInSeconds = payData.intVal("expiresIn", "expirySeconds") ?: 900,
            status = OrderStatus.AWAITING_PAYMENT,
        )
    }

    override suspend fun pollOrderStatus(
        token: SessionToken,
        order: CheckoutOrder,
    ): OrderStatus {
        val statusBody = buildJsonObject { put("orderId", order.orderId) }.toString()
        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$BASE_URL/payment/status",
                headers = buildSignedHeaders(
                    bodyStr = statusBody,
                    token = token.accessToken,
                    cookies = token.cookies,
                ),
                body = statusBody,
            ),
        )
        requireOkResponse(Operator.IM3, response, "/payment/status")
        val root = parseJsonObjectOrNull(response.body) ?: return OrderStatus.TIMEOUT_CHECK_MANUALLY
        val data = root.obj("data") ?: root
        val status = data.str("status", "paymentStatus")?.lowercase().orEmpty()
        return when (status) {
            "paid", "success", "completed", "activated" -> OrderStatus.ACTIVATED
            "expired" -> OrderStatus.EXPIRED
            "cancelled", "canceled", "failed" -> OrderStatus.CANCELLED
            "pending", "processing" -> OrderStatus.VERIFYING_CARRIER
            else -> OrderStatus.AWAITING_PAYMENT
        }
    }

    private data class ParsedDashboard(
        val buckets: QuotaBuckets,
        val quotaDetails: List<QuotaDetailItem>,
        val allowances: List<AllowanceItem>,
        val expiryDays: Int,
    )

    private fun parseDashboardQuota(data: JsonObject?): ParsedDashboard {
        if (data == null) return ParsedDashboard(QuotaBuckets(mainGb = 0.0), emptyList(), emptyList(), 0)
        var mainGb = 0.0
        var rolloverGb = 0.0
        var fiveGGb = 0.0
        var localGb = 0.0
        var appGb = 0.0
        var nightGb = 0.0
        var fupGb = 0.0
        var minExpiry = Int.MAX_VALUE
        val details = mutableListOf<QuotaDetailItem>()
        val allowances = mutableListOf<AllowanceItem>()

        fun accumulate(
            displayName: String,
            classifyText: String,
            gb: Double,
            totalGb: Double?,
            days: Int?,
            rawExpiry: String?,
            isAutoRenew: Boolean,
        ) {
            if (gb <= 0.0) return
            if (days != null && days in 1 until minExpiry) minExpiry = days
            val low = classifyText.lowercase()
            val cat = if ("fup" in low) {
                fupGb += gb
                QuotaCategory.APP
            } else {
                when (val detected = classifyQuotaCategory(classifyText)) {
                    QuotaCategory.MAIN -> { mainGb += gb; detected }
                    QuotaCategory.ROLLOVER -> { rolloverGb += gb; detected }
                    QuotaCategory.FIVE_G -> { fiveGGb += gb; detected }
                    QuotaCategory.LOCAL -> { localGb += gb; detected }
                    QuotaCategory.NIGHT -> { nightGb += gb; detected }
                    QuotaCategory.APP -> { appGb += gb; detected }
                }
            }
            val expLabel = when {
                days != null && days > 0 -> "${days}d"
                !rawExpiry.isNullOrBlank() -> rawExpiry.take(16)
                else -> null
            }
            details += QuotaDetailItem(
                name = displayName.trim().ifBlank { "Data" },
                category = cat,
                remainingGb = gb,
                totalGb = totalGb?.takeIf { it >= gb },
                expiryLabel = expLabel,
                isAutoRenew = isAutoRenew,
            )
        }

        // Real myIM3 schema: data.packdata.packageslist[].Quotas[]
        val nowMs = nowEpochMs()
        val packData = data.obj("packdata")
        val pkgList = packData?.arr("packageslist") ?: data.arr("packageslist")
        if (pkgList != null) {
            for (pkgEl in pkgList) {
                val pkg = pkgEl.asObjectOrNull() ?: continue
                val quotas = pkg.arr("Quotas", "quotas") ?: continue
                val pkgName = pkg.str("ServiceName", "serviceName", "packageName", "name") ?: "Internet"
                val pkgRawExp = pkg.str("EndDate", "endDate", "end_date", "ExpiryDate", "expiryDate", "validUntil", "ValidUntil")
                val pkgEndDays = daysUntilDateString(pkgRawExp, nowMs)
                val autoRenew = (pkg.str("AutoRenewal", "autoRenewal", "isAutoRenewal", "RenewalFlag") ?: "")
                    .lowercase() in setOf("true", "yes", "1", "y", "active")
                for (qEl in quotas) {
                    val q = qEl.asObjectOrNull() ?: continue
                    val benefitType = q.str("benefitType")?.uppercase().orEmpty()
                    val unit = q.str("quotaUnit", "unit")?.uppercase().orEmpty()
                    val isData = benefitType == "DATA" || benefitType == "INTERNET" || unit == "MB" || unit == "GB" || unit == "KB"
                    val isVoice = benefitType == "VOICE" || benefitType == "CALL" || unit in setOf("MIN", "MINS", "MENIT")
                    val isSms = benefitType == "SMS" || unit == "SMS"

                    if (isVoice || isSms) {
                        val remStr = q.str("remainingQuota", "rawRemainingQuota") ?: continue
                        val totStr = q.str("totalQuota", "initialQuota")
                        val unitLabel = if (isSms) "SMS" else "min"
                        val label = q.str("name", "description") ?: if (isSms) "SMS" else "Calls"
                        allowances += AllowanceItem(
                            name = label,
                            remainingText = "$remStr $unitLabel",
                            totalText = totStr?.let { "$it $unitLabel" },
                            kind = if (isSms) AllowanceKind.SMS else AllowanceKind.VOICE,
                        )
                        continue
                    }

                    if (!isData) continue
                    val rem = q.dbl("remainingQuota", "rawRemainingQuota", "remaining") ?: continue
                    val gb = toGb(rem, unit.ifBlank { "MB" })
                    val totalGb = q.dbl("totalQuota", "initialQuota", "allocatedQuota")?.let { toGb(it, unit.ifBlank { "MB" }) }
                    val qName = q.str("name", "description")
                    val displayName = when {
                        !qName.isNullOrBlank() && qName.length > 3 && !qName.equals("data", ignoreCase = true) -> qName
                        else -> pkgName
                    }
                    val classifyText = "$pkgName ${qName.orEmpty()} ${q.str("description").orEmpty()}"
                    val qRawExp = q.str("endDate", "EndDate", "end_date", "expiryDate", "ExpiryDate", "validUntil") ?: pkgRawExp
                    val qDays = q.intVal("remainingDays", "expiryDays")
                        ?: daysUntilDateString(qRawExp, nowMs)
                        ?: pkgEndDays
                    accumulate(displayName, classifyText, gb, totalGb, qDays, qRawExp, autoRenew)
                }
            }
        }

        // Generic / fixture schema: data.quotas[]
        val flatItems: JsonArray = data.arr("quotas", "packages", "dataQuota") ?: JsonArray(emptyList())
        for (el in flatItems) {
            val obj = el.asObjectOrNull() ?: continue
            val label = obj.str("name", "type", "bucket") ?: "Data"
            val remaining = obj.dbl("remaining", "remainingGb", "quota") ?: 0.0
            val gb = toGb(remaining, obj.str("unit", "quotaUnit"))
            val totGb = obj.dbl("total", "totalGb")?.let { toGb(it, obj.str("unit", "quotaUnit")) }
            val rawExp = obj.str("endDate", "expiryDate")
            val days = obj.intVal("remainingDays", "expiryDays") ?: daysUntilDateString(rawExp, nowMs)
            accumulate(label, label, gb, totGb, days, rawExp, isAutoRenew = false)
        }

        val expiryDays = if (minExpiry == Int.MAX_VALUE) {
            data.intVal("expiryDays", "remainingDays")
                ?: daysUntilDateString(
                    data.str("cardactiveuntil") ?: data.obj("prepaidinfo")?.str("cardactiveuntil"),
                    nowMs,
                )
                ?: 0
        } else {
            minExpiry
        }
        return ParsedDashboard(
            buckets = QuotaBuckets(
                mainGb = mainGb,
                rolloverGb = rolloverGb,
                fiveGGb = fiveGGb,
                localGb = localGb,
                appGb = appGb,
                nightGb = nightGb,
                fupGb = fupGb,
            ),
            quotaDetails = details,
            allowances = allowances,
            expiryDays = expiryDays,
        )
    }

    private fun parseSearchCategories(
        data: JsonObject?,
        simId: String,
        maskedMsisdn: String,
        fallbackCategory: String = "",
    ): List<PromoOffer> {
        if (data == null) return emptyList()
        val cats = data.arr("commercial_package_category") ?: return emptyList()
        val all = mutableListOf<PromoOffer>()
        for (catEl in cats) {
            val cat = catEl.asObjectOrNull() ?: continue
            val catName = cat.str("category_name", "name", "title") ?: fallbackCategory
            all += parsePersonalizationPacks(cat, simId, maskedMsisdn, categoryName = catName)
        }
        return all
    }

    private fun parsePersonalizationPacks(
        data: JsonObject?,
        simId: String,
        maskedMsisdn: String,
        categoryName: String = "",
    ): List<PromoOffer> {
        if (data == null) return emptyList()
        val packs = data.arr("commercial_package", "packs", "offers", "packages") ?: return emptyList()
        return packs.mapNotNull { el ->
            val obj = el.asObjectOrNull() ?: return@mapNotNull null
            val id = obj.str("pvr_code", "package_id", "packageId", "id", "offerId") ?: return@mapNotNull null
            val title = obj.str("package_name", "name", "title") ?: "IM3 Offer"
            val price = obj.lng("tariff", "price", "finalPrice", "amount") ?: return@mapNotNull null
            val regularPrice = obj.lng("original_tariff", "regularPrice", "normalPrice")
            val attrs = obj.obj("commercial_attribute")
            val validity = obj.intVal("validityDays", "validity")
                ?: attrs?.intVal("validity")
                ?: 30
            val subtitle = obj.str("package_subtitle", "description", "short_description").orEmpty()
            val benefitText = listOfNotNull(
                attrs?.str("total_data_quota"),
                attrs?.str("short_benefit"),
                attrs?.str("long_benefit"),
                attrs?.str("benefit"),
                subtitle,
            ).joinToString(" ")
            val quotaText = attrs?.str("total_data_quota", "short_benefit") ?: obj.str("package_subtitle", "quota")
            val mainGb = obj.dbl("mainGb", "quotaGb") ?: parseQuotaGbFromText(quotaText) ?: 0.0
            val rolloverGb = obj.dbl("rolloverGb") ?: 0.0
            val fiveGGb = obj.dbl("fiveGGb", "5gGb") ?: 0.0
            val localGb = obj.dbl("localGb") ?: 0.0
            val appGb = obj.dbl("appGb") ?: 0.0
            val nightGb = obj.dbl("nightGb") ?: 0.0
            val fupGb = obj.dbl("fupGb") ?: 0.0
            val rule = parseStackingRule(obj.str("stackingRule"))
            val buckets = QuotaBuckets(
                mainGb = mainGb,
                rolloverGb = rolloverGb,
                fiveGGb = fiveGGb,
                localGb = localGb,
                appGb = appGb,
                nightGb = nightGb,
                fupGb = fupGb,
            )
            val rolloverFlag = (obj.str("isRollover", "rollover", "dataRollover") ?: "")
                .lowercase() in setOf("true", "yes", "1", "y") ||
                detectRolloverSupport("$title $benefitText $categoryName")
            val categories = classifyOfferCategories(
                title = title,
                description = benefitText,
                categoryName = categoryName,
                buckets = buckets,
                validityDays = validity,
                stackingRule = rule,
            )
            PromoOffer(
                id = id,
                simId = simId,
                operatorCode = Operator.IM3.code,
                operatorName = Operator.IM3.displayName,
                maskedMsisdn = maskedMsisdn,
                title = title,
                buckets = buckets,
                validityDays = validity,
                priceIdr = price,
                regularPriceIdr = regularPrice,
                localAreaLabel = obj.str("localArea"),
                fupLabel = obj.str("fupLabel") ?: "Full speed",
                stackingRule = rule,
                supportsRollover = rolloverFlag || rolloverGb > 0.0,
                categories = categories,
            )
        }
    }

    /** 1-based odd positions (0-based indices 0, 2, 4, ...) matching EnQuota `getOddPositionCharacters`. */
    private fun oddPositionChars(input: String): String = buildString(input.length / 2 + 1) {
        var i = 0
        while (i < input.length) {
            append(input[i])
            i += 2
        }
    }

    private fun buildUid(epochMs: Long): String {
        val secPart = (epochMs / 1000L).toString()
        val msPart = (epochMs % 1000L).toString().padStart(3, '0')
        val suffix = ((epochMs * 31L) % 900L + 100L).toString()
        return "$secPart$msPart$suffix"
    }

    companion object {
        internal const val BASE_URL = "https://myim3api1.ioh.co.id/api/v2"
        private const val BALANCE_TIMEOUT_MS = 10_000L
        private const val OFFERS_TIMEOUT_MS = 8_000L
        private const val AUTH_CHECKOUT_TIMEOUT_MS = 25_000L
        private const val ORIGIN = "https://myim3app.indosatooredoo.com"
        private const val APP_VERSION = "82.2.0"
        private const val CHANNEL = "PORTAL"
        private const val LANGUAGE = "ID"
        private const val OS = "BROWSER"
        private const val DEVICE_NAME = "BROWSER"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val DEFAULT_TOKEN_TTL_SECONDS = 86_400L * 30L
    }
}
