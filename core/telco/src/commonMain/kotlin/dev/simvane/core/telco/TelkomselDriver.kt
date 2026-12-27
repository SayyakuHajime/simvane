package dev.simvane.core.telco

import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.StackingRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Wave 1 Telkomsel driver (`ciam.telkomsel.com` + `tdw.telkomsel.com`).
 * Matches verified `0xtbug/telbot` wire protocol:
 * - ForgeRock CIAM phoneLogin with full `output` + `input` callbacks
 * - OAuth2 authorize (`nonce=true`, `scope=profile openid phone identifier`) + `access_token` (`client_secret`)
 * - AES-128-OFB (OpenSSL EVP_BytesToKey MD5, configured `aesPassword`, no salt) UTC ISO-8601 encrypted
 *   `accessauthorization` & `authorization` headers (with double-`Bearer` wire quirk)
 * - Live TDW parsers for `profile-balance`, `v5/bonuses` (`userBonuses[].bonusList[]`), and `offers/recommended/v2` (`offerGroup[].offer[]`)
 * - Single-shot `POST /api/payment/fulfillment/v2` with `allowRetry = false`
 */
class TelkomselDriver(
    private val transport: HttpTransport,
    private val nowEpochMs: () -> Long = ::currentTimeMillis,
    private val preserveDoubleBearerQuirk: Boolean = true,
    private val config: TelkomselClientConfig = TelkomselClientConfig(),
) : OperatorDriver {

    override val operator: Operator = Operator.TELKOMSEL
    override val supportsSplitSync: Boolean = true

    override suspend fun requestOtp(msisdn: String): AuthStepResult {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$CIAM_BASE/iam/v1/realms/tsel/authenticate?authIndexType=service&authIndexValue=phoneLogin",
                headers = mapOf(
                    "User-Agent" to AUTH_USER_AGENT,
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "Origin" to MY_TSEL_ORIGIN,
                    "Referer" to "$MY_TSEL_ORIGIN/",
                    "Am-Phonenumber" to "+$normalized",
                    "Am-Clientid" to config.clientId,
                    "Am-Send" to "otp",
                    "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
                ),
                body = "",
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )

        if (response.statusCode == 429) {
            return AuthStepResult.Failure(
                reason = "Telkomsel OTP rate limited (HTTP 429)",
                isRateLimited = true,
            )
        }
        val json = parseJsonObjectOrNull(response.body)
        val authId = json?.str("authId")
        if (response.statusCode !in 200..299 || authId.isNullOrBlank()) {
            return AuthStepResult.Failure(
                reason = json?.str("message", "error_description")
                    ?: "Telkomsel OTP challenge failed (HTTP ${response.statusCode})",
            )
        }
        return AuthStepResult.OtpChallengeSent(
            operator = Operator.TELKOMSEL,
            referenceId = authId,
            cookies = response.setCookies(),
        )
    }

    override suspend fun verifyOtp(
        msisdn: String,
        otpCode: String,
        challenge: AuthStepResult.OtpChallengeSent,
    ): AuthStepResult {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val verifyPayload = buildJsonObject {
            put("authId", challenge.referenceId)
            put(
                "callbacks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "PasswordCallback")
                            put(
                                "output",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("name", "prompt")
                                            put("value", "One Time Password")
                                        },
                                    )
                                },
                            )
                            put(
                                "input",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("name", "IDToken1")
                                            put("value", otpCode.trim())
                                        },
                                    )
                                },
                            )
                        },
                    )
                    add(
                        buildJsonObject {
                            put("type", "ConfirmationCallback")
                            put(
                                "output",
                                buildJsonArray {
                                    add(buildJsonObject { put("name", "prompt"); put("value", "") })
                                    add(buildJsonObject { put("name", "messageType"); put("value", 0) })
                                    add(
                                        buildJsonObject {
                                            put("name", "options")
                                            put(
                                                "value",
                                                buildJsonArray {
                                                    add(kotlinx.serialization.json.JsonPrimitive("Submit OTP"))
                                                    add(kotlinx.serialization.json.JsonPrimitive("Request OTP"))
                                                },
                                            )
                                        },
                                    )
                                    add(buildJsonObject { put("name", "optionType"); put("value", -1) })
                                    add(buildJsonObject { put("name", "defaultOption"); put("value", 0) })
                                },
                            )
                            put(
                                "input",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("name", "IDToken2")
                                            put("value", 0)
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }.toString()

        val verifyHeaders = linkedMapOf(
            "User-Agent" to AUTH_USER_AGENT,
            "Accept" to "application/json",
            "Content-Type" to "application/json",
            "Origin" to MY_TSEL_ORIGIN,
            "Referer" to "$MY_TSEL_ORIGIN/",
            "Am-Clientid" to config.clientId,
            "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
        )
        if (challenge.cookies.isNotEmpty()) {
            verifyHeaders["Cookie"] = formatCookieHeader(challenge.cookies)
        }

        val verifyResponse = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$CIAM_BASE/iam/v1/realms/tsel/authenticate?authIndexType=service&authIndexValue=phoneLogin",
                headers = verifyHeaders,
                body = verifyPayload,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        val verifyJson = parseJsonObjectOrNull(verifyResponse.body)
        val tokenId = verifyJson?.str("tokenId")
        if (verifyResponse.statusCode !in 200..299 || tokenId.isNullOrBlank()) {
            return AuthStepResult.Failure(
                reason = verifyJson?.str("message", "error_description")
                    ?: "Telkomsel OTP verification failed (HTTP ${verifyResponse.statusCode})",
            )
        }

        val mergedCookies = linkedMapOf<String, String>().apply {
            putAll(challenge.cookies)
            putAll(verifyResponse.setCookies())
            if ("iPlanetDirectoryPro" !in this) {
                put("iPlanetDirectoryPro", tokenId)
            }
        }

        val authorizeUrl = "$CIAM_BASE/iam/v1/oauth2/realms/tsel/authorize" +
            "?client_id=${percentEncode(config.clientId)}" +
            "&nonce=true" +
            "&redirect_uri=${percentEncode(REDIRECT_URI)}" +
            "&response_type=code" +
            "&scope=${percentEncode("profile openid phone identifier")}"
        val authorizeResponse = transport.execute(
            HttpRequest(
                method = "GET",
                url = authorizeUrl,
                headers = mapOf(
                    "User-Agent" to AUTH_USER_AGENT,
                    "Accept" to "application/json",
                    "Referer" to "$MY_TSEL_ORIGIN/",
                    "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
                    "Cookie" to formatCookieHeader(mergedCookies),
                ),
                followRedirects = false,
            ),
        )

        val location = authorizeResponse.header("Location")
        val authCode = extractQueryParam(location, "code")
        if (authCode.isNullOrBlank()) {
            return AuthStepResult.Failure(
                reason = "Telkomsel OAuth authorize did not return an authorization code (HTTP ${authorizeResponse.statusCode})",
            )
        }

        val tokenUrl = "$CIAM_BASE/iam/v1/oauth2/realms/tsel/access_token" +
            "?client_id=${percentEncode(config.clientId)}" +
            "&client_secret=${percentEncode(config.clientSecret)}" +
            "&code=${percentEncode(authCode)}" +
            "&grant_type=authorization_code" +
            "&redirect_uri=${percentEncode(REDIRECT_URI)}" +
            "&response_type=code"
        val tokenResponse = transport.execute(
            HttpRequest(
                method = "POST",
                url = tokenUrl,
                headers = mapOf(
                    "User-Agent" to AUTH_USER_AGENT,
                    "Accept" to "application/json",
                    "Origin" to MY_TSEL_ORIGIN,
                    "Referer" to "$MY_TSEL_ORIGIN/",
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Accept-Language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
                    "Cookie" to formatCookieHeader(mergedCookies),
                ),
                body = "",
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        val tokenJson = parseJsonObjectOrNull(tokenResponse.body)
        val accessToken = tokenJson?.str("access_token")
        val idToken = tokenJson?.str("id_token")
        if (tokenResponse.statusCode !in 200..299 || accessToken.isNullOrBlank()) {
            return AuthStepResult.Failure(
                reason = tokenJson?.str("error_description", "message")
                    ?: "Telkomsel token exchange failed (HTTP ${tokenResponse.statusCode})",
            )
        }

        val now = nowEpochMs()
        val expiresInSec = tokenJson.lng("expires_in") ?: DEFAULT_TOKEN_TTL_SECONDS
        return AuthStepResult.Authenticated(
            token = SessionToken(
                simId = normalized,
                operator = Operator.TELKOMSEL,
                accessToken = accessToken,
                secondaryToken = idToken,
                cookies = mergedCookies,
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + (expiresInSec * 1000L),
            ),
        )
    }

    fun buildEncryptedAuthHeaders(
        token: SessionToken,
        msisdn: String = token.simId,
    ): Map<String, String> {
        val nowMs = nowEpochMs()
        val timestamp = formatUtcIso8601(nowMs)
        val accessPlain = buildJsonObject {
            put("accessToken", token.accessToken)
            put("timestamp", timestamp)
        }.toString()
        val idPlain = buildJsonObject {
            put("token", token.secondaryToken.orEmpty())
            put("timestamp", timestamp)
        }.toString()

        val encAccess = CryptoPrimitives.aes128OfbOpenSslBase64(accessPlain, config.aesPassword)
        val encId = CryptoPrimitives.aes128OfbOpenSslBase64(idPlain, config.aesPassword)
        val prefix = if (preserveDoubleBearerQuirk) "Bearer Bearer " else "Bearer "
        val normalizedMsisdn = PrefixRouter.normalizeMsisdn(msisdn)
        val hashHex = CryptoPrimitives.sha512Hex("$normalizedMsisdn:$nowMs").take(56)
        val xDevice = buildDeviceUuid(normalizedMsisdn)

        return linkedMapOf(
            "accept" to "application/json",
            "accept-language" to "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
            "accessauthorization" to "$prefix$encAccess",
            "authorization" to "$prefix$encId",
            "authserver" to "2",
            "channelid" to "WEB",
            "content-type" to "application/json",
            "hash" to hashHex,
            "language" to "id",
            "mytelkomsel-web-app-version" to WEB_APP_VERSION,
            "origin" to MY_TSEL_ORIGIN,
            "referer" to "$MY_TSEL_ORIGIN/",
            "transactionid" to "A${nowMs}148700",
            "user-agent" to AUTH_USER_AGENT,
            "web-msisdn" to normalizedMsisdn,
            "x-device" to xDevice,
        )
    }

    override suspend fun syncBalance(
        simId: String,
        msisdn: String,
        token: SessionToken,
        radioState: SimRadioState,
        roleLabel: String,
    ): BalanceSyncResult = coroutineScope {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val masked = PrefixRouter.maskMsisdn(normalized)
        val headers = buildEncryptedAuthHeaders(token, normalized)

        val balanceDeferred = async {
            val resp = transport.execute(
                HttpRequest(
                    method = "GET",
                    url = "$TDW_BASE/api/subscriber/profile-balance",
                    headers = headers,
                    timeoutMs = BALANCE_TIMEOUT_MS,
                ),
            )
            requireTdwSuccessData(resp, "/api/subscriber/profile-balance")
        }
        val bonusesDeferred = async {
            val resp = transport.execute(
                HttpRequest(
                    method = "POST",
                    url = "$TDW_BASE/api/subscriber/v5/bonuses",
                    headers = headers,
                    body = """{"isPrepaid":true,"location":"","roaming":false}""",
                    timeoutMs = BALANCE_TIMEOUT_MS,
                ),
            )
            requireTdwSuccessData(resp, "/api/subscriber/v5/bonuses")
        }
        val loyaltyDeferred = async {
            runCatching {
                val loyaltyResp = transport.execute(
                    HttpRequest(
                        method = "GET",
                        url = "$TDW_BASE/api/subscriber/loyalty-info",
                        headers = headers,
                        timeoutMs = LOYALTY_TIMEOUT_MS,
                    ),
                )
                val loyaltyData = requireTdwSuccessData(loyaltyResp, "/api/subscriber/loyalty-info")
                val profiles = loyaltyData.obj("profiles") ?: loyaltyData
                val pts = profiles.lng("loyalty_points")
                val tier = profiles.str("loyalty_points_category", "tier")
                pts to tier
            }.onFailure { if (it is CancellationException) throw it }
                .getOrDefault(null to null)
        }

        val balanceData = balanceDeferred.await()
        val bonusesData = bonusesDeferred.await()
        val loyaltyPair = loyaltyDeferred.await()

        val pulsaIdr = balanceData.lng("balance", "credit", "pulsa", "remainingBalance") ?: 0L
        val masaAktif = balanceData.str("expiry_date", "activePeriod", "expiredDate", "gracePeriod") ?: "Active"
        val parsed = parseBonuses(bonusesData)

        val now = nowEpochMs()
        val account = SimAccount(
            id = simId,
            operator = Operator.TELKOMSEL,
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
            dailyBurnGb = 0.8,
            cycleProgressFraction = null,
            pulsaIdr = pulsaIdr,
            pulsaSafeLocked = true,
            loyaltyPoints = loyaltyPair.first,
            loyaltyLabel = if (loyaltyPair.first != null) "Telkomsel Poin" else null,
            loyaltyTier = loyaltyPair.second,
            tokenDaysRemaining = token.daysRemaining(now),
            lastSyncedLabel = "Just now",
            authProtocolNote = "MyTelkomsel session",
        )
        BalanceSyncResult(account = account, updatedCookies = token.cookies)
    }

    override suspend fun fetchOffers(
        simId: String,
        msisdn: String,
        token: SessionToken,
        cookies: Map<String, String>,
    ): List<PromoOffer> {
        val normalized = PrefixRouter.normalizeMsisdn(msisdn)
        val masked = PrefixRouter.maskMsisdn(normalized)
        val headers = buildEncryptedAuthHeaders(token, normalized)
        return runCatching {
            val offersResp = transport.execute(
                HttpRequest(
                    method = "POST",
                    url = "$TDW_BASE/api/offers/recommended/v2",
                    headers = headers,
                    body = """{"isPrepaid":true,"page":"dashboard","isCorporate":false,"fetchSpecialAreaPackage":true,"isRoaming":false}""",
                    timeoutMs = OFFERS_TIMEOUT_MS,
                ),
            )
            val offersData = requireTdwSuccessData(offersResp, "/api/offers/recommended/v2")
            parseRecommendedOffers(
                data = offersData,
                simId = simId,
                maskedMsisdn = masked,
            )
        }.onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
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
        val pmWire = when (paymentMethod) {
            PaymentMethod.QRIS -> "qris"
            PaymentMethod.PULSA -> "AIRTIME"
        }
        val payload = buildJsonObject {
            put("offerId", offerId)
            put("paymentMethod", pmWire)
        }.toString()

        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$TDW_BASE/api/payment/fulfillment/v2",
                headers = buildEncryptedAuthHeaders(token),
                body = payload,
                followRedirects = false,
                allowRetry = false,
                timeoutMs = AUTH_CHECKOUT_TIMEOUT_MS,
            ),
        )
        val data = requireTdwSuccessData(response, "/api/payment/fulfillment/v2")

        val orderId = data.str("orderid", "orderId", "transactionId")
            ?: error("Telkomsel fulfillment missing orderid")
        val qrUrl = data.str("qrURL", "qrUrl", "qrImageUrl")
        val qrPayload = data.str("qrString", "qrPayload", "qrCode")
        val amount = data.lng("amount", "totalAmount", "price") ?: 0L

        return CheckoutOrder(
            orderId = orderId,
            operator = Operator.TELKOMSEL,
            offerId = offerId,
            paymentMethod = paymentMethod,
            amountIdr = amount,
            qrPayload = qrPayload,
            qrImageUrl = qrUrl,
            paymentUrl = data.str("paymentUrl", "redirectUrl"),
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
        val payload = buildJsonObject {
            put("orderid", order.orderId)
        }.toString()
        val response = transport.execute(
            HttpRequest(
                method = "POST",
                url = "$TDW_BASE/api/payment/status",
                headers = buildEncryptedAuthHeaders(token),
                body = payload,
            ),
        )
        val data = requireTdwSuccessData(response, "/api/payment/status")
        val rawStatus = data.str("paymentStatus", "status", "orderStatus")?.lowercase().orEmpty()
        return when (rawStatus) {
            "paid", "success", "completed", "activated" -> OrderStatus.ACTIVATED
            "expired" -> OrderStatus.EXPIRED
            "cancelled", "canceled", "failed" -> OrderStatus.CANCELLED
            "pending", "processing", "verifying" -> OrderStatus.VERIFYING_CARRIER
            else -> OrderStatus.AWAITING_PAYMENT
        }
    }

    private fun requireTdwSuccessData(response: HttpResponse, context: String): JsonObject {
        requireOkResponse(Operator.TELKOMSEL, response, context)
        val root = parseJsonObjectOrNull(response.body)
            ?: throw TelcoHttpException(
                operator = Operator.TELKOMSEL,
                statusCode = response.statusCode,
                message = "Telkomsel $context returned non-JSON (HTTP ${response.statusCode})",
            )
        val status = root.str("status")
        if (status != null && status != "00000") {
            throw TelcoHttpException(
                operator = Operator.TELKOMSEL,
                statusCode = response.statusCode,
                message = "Telkomsel $context failed ($status): ${root.str("message") ?: "carrier error"}",
            )
        }
        return root.obj("data") ?: root
    }

    private data class ParsedBonuses(
        val buckets: QuotaBuckets,
        val quotaDetails: List<QuotaDetailItem>,
        val allowances: List<AllowanceItem>,
        val expiryDays: Int,
    )

    private fun parseBonuses(data: JsonObject?): ParsedBonuses {
        if (data == null) return ParsedBonuses(QuotaBuckets(mainGb = 0.0), emptyList(), emptyList(), 0)
        var mainGb = 0.0
        var rolloverGb = 0.0
        var fiveGGb = 0.0
        var localGb = 0.0
        var appGb = 0.0
        var nightGb = 0.0
        var fupGb = 0.0
        var minExpiryDays = Int.MAX_VALUE
        val nowMs = nowEpochMs()
        val details = mutableListOf<QuotaDetailItem>()
        val allowances = mutableListOf<AllowanceItem>()

        fun accumulate(nameRaw: String, gb: Double, totalGb: Double?, days: Int?, rawExp: String?) {
            if (gb <= 0.0) return
            if (days != null && days in 0 until minExpiryDays) minExpiryDays = days
            val low = nameRaw.lowercase()
            val cat = if ("fup" in low) {
                fupGb += gb
                QuotaCategory.APP
            } else {
                when (val detected = classifyQuotaCategory(nameRaw)) {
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
                !rawExp.isNullOrBlank() -> rawExp.take(16)
                else -> null
            }
            details += QuotaDetailItem(
                name = nameRaw.trim().ifBlank { "Internet" },
                category = cat,
                remainingGb = gb,
                totalGb = totalGb?.takeIf { it >= gb },
                expiryLabel = expLabel,
            )
        }

        // Live TDW schema: data.userBonuses[].bonusList[]
        val userBonuses = data.arr("userBonuses")
        if (userBonuses != null) {
            for (groupEl in userBonuses) {
                val group = groupEl.asObjectOrNull() ?: continue
                val groupClass = (group.str("class") ?: "").lowercase()
                val bonusList = group.arr("bonusList") ?: continue
                val isVoiceGroup = "voice" in groupClass || "telepon" in groupClass || "call" in groupClass
                val isSmsGroup = "sms" in groupClass
                if (isVoiceGroup || isSmsGroup) {
                    for (itemEl in bonusList) {
                        val item = itemEl.asObjectOrNull() ?: continue
                        val rem = item.str("remainingquota") ?: continue
                        val name = item.str("name", "bucketdescription") ?: if (isSmsGroup) "SMS" else "Calls"
                        allowances += AllowanceItem(
                            name = name,
                            remainingText = rem,
                            totalText = item.str("totalquota", "initialquota"),
                            kind = if (isSmsGroup) AllowanceKind.SMS else AllowanceKind.VOICE,
                        )
                    }
                    continue
                }
                if (groupClass.isNotEmpty() && !("internet" in groupClass || "data" in groupClass || "multimedia" in groupClass || "entertainment" in groupClass)) {
                    continue
                }
                for (itemEl in bonusList) {
                    val item = itemEl.asObjectOrNull() ?: continue
                    val name = item.str("name", "bucketdescription") ?: "Internet"
                    val gb = parseQuotaGbFromText(item.str("remainingquota"))
                        ?: item.dbl("remainingquotaValue")?.let { raw ->
                            when {
                                raw >= 1_048_576.0 -> raw / (1024.0 * 1024.0)
                                raw >= 512.0 -> raw / 1024.0
                                else -> raw
                            }
                        }
                        ?: 0.0
                    val totalGb = parseQuotaGbFromText(item.str("totalquota", "initialquota"))
                    val rawExp = item.str("expirydate")
                    val days = item.intVal("remainingDays", "expiryDays")
                        ?: daysUntilDateString(rawExp, nowMs)
                    accumulate(name, gb, totalGb, days, rawExp)
                }
            }
        }

        // Fixture / flat schema: data.bonuses[]
        val list: JsonArray = data.arr("bonuses", "quotas", "internet") ?: JsonArray(emptyList())
        for (element in list) {
            val item = element.asObjectOrNull() ?: continue
            val name = item.str("name", "subclass", "type", "label") ?: "Internet"
            val remaining = item.dbl("remaining", "quota", "remainingGb", "value") ?: 0.0
            val gb = toGb(remaining, item.str("unit", "quotaUnit"))
            val totGb = item.dbl("total", "totalGb")?.let { toGb(it, item.str("unit", "quotaUnit")) }
            val rawExp = item.str("expirydate", "expiryDate")
            val days = item.intVal("remainingDays", "expiryDays", "validityDays")
                ?: daysUntilDateString(rawExp, nowMs)
            accumulate(name, gb, totGb, days, rawExp)
        }

        val expiryDays = if (minExpiryDays == Int.MAX_VALUE) {
            data.intVal("expiryDays", "remainingDays") ?: 0
        } else {
            minExpiryDays
        }
        return ParsedBonuses(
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

    private fun parseRecommendedOffers(
        data: JsonObject?,
        simId: String,
        maskedMsisdn: String,
    ): List<PromoOffer> {
        if (data == null) return emptyList()
        val seenIds = mutableSetOf<String>()
        val results = mutableListOf<PromoOffer>()

        fun addOfferObj(obj: JsonObject, groupCategory: String = "") {
            val id = obj.str("offerId", "id", "businesspid") ?: return
            if (!seenIds.add(id)) return
            val title = obj.str("name", "title", "offerName") ?: "Telkomsel Offer"
            val price = obj.lng("price", "finalPrice", "amount") ?: return
            val regularPrice = obj.lng("regularPrice", "normalPrice", "originalPrice")
            val validityDays = obj.intVal("validityDays", "validity", "durationDays")
                ?: parseFirstInt(obj.str("productlength"))
                ?: 30

            var mainGb = obj.dbl("mainGb", "internetGb", "quotaGb") ?: 0.0
            var rolloverGb = obj.dbl("rolloverGb") ?: 0.0
            var fiveGGb = obj.dbl("fiveGGb", "5gGb") ?: 0.0
            var localGb = obj.dbl("localGb", "localQuotaGb") ?: 0.0
            var appGb = obj.dbl("appGb", "appsGb") ?: 0.0
            var nightGb = obj.dbl("nightGb") ?: 0.0
            var fupGb = obj.dbl("fupGb") ?: 0.0
            var hasVoiceOrSms = false
            val descParts = mutableListOf<String>()
            obj.str("description", "shortDesc", "longDesc", "highlightvalue", "category")?.let(descParts::add)

            val bonusArr = obj.arr("bonus")
            if (bonusArr != null) {
                val shouldPopulateBuckets = mainGb == 0.0 && rolloverGb == 0.0 && fiveGGb == 0.0 && localGb == 0.0 && appGb == 0.0
                for (bEl in bonusArr) {
                    val b = bEl.asObjectOrNull() ?: continue
                    val bClass = (b.str("class") ?: "").lowercase()
                    val bName = (b.str("name") ?: "").lowercase()
                    descParts += "$bClass $bName"
                    if ("voice" in bClass || "call" in bClass || "sms" in bClass || "nelpon" in bName || "sms" in bName) {
                        hasVoiceOrSms = true
                        continue
                    }
                    if (!shouldPopulateBuckets) continue
                    if (bClass.isNotEmpty() && !("internet" in bClass || "data" in bClass)) continue
                    val gb = parseQuotaGbFromText(b.str("quota")) ?: continue
                    when {
                        "rollover" in bName || "akumulasi" in bName -> rolloverGb += gb
                        "5g" in bName -> fiveGGb += gb
                        "local" in bName || "lokal" in bName -> localGb += gb
                        "night" in bName || "malam" in bName -> nightGb += gb
                        "app" in bName || "sosmed" in bName || "video" in bName || "game" in bName -> appGb += gb
                        else -> mainGb += gb
                    }
                }
            }
            if (mainGb == 0.0 && rolloverGb == 0.0 && fiveGGb == 0.0 && localGb == 0.0 && appGb == 0.0) {
                mainGb = parseQuotaGbFromText(obj.str("highlightvalue"))
                    ?: parseQuotaGbFromText(title)
                    ?: 0.0
            }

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
            val descJoined = descParts.joinToString(" ")
            val rolloverFlag = rolloverGb > 0.0 || detectRolloverSupport("$title $descJoined $groupCategory")
            val categories = classifyOfferCategories(
                title = title,
                description = descJoined,
                categoryName = groupCategory,
                buckets = buckets,
                validityDays = validityDays,
                stackingRule = rule,
                hasVoiceOrSms = hasVoiceOrSms,
            )
            results += PromoOffer(
                id = id,
                simId = simId,
                operatorCode = Operator.TELKOMSEL.code,
                operatorName = Operator.TELKOMSEL.displayName,
                maskedMsisdn = maskedMsisdn,
                title = title,
                buckets = buckets,
                validityDays = validityDays,
                priceIdr = price,
                regularPriceIdr = regularPrice,
                localAreaLabel = obj.str("localArea", "area"),
                fupLabel = obj.str("fupLabel") ?: "Full speed",
                stackingRule = rule,
                supportsRollover = rolloverFlag,
                categories = categories,
            )
        }

        // Live TDW schema: data.offerGroup[].offer[]
        val groups = data.arr("offerGroup")
        if (groups != null) {
            for (gEl in groups) {
                val gObj = gEl.asObjectOrNull() ?: continue
                val groupName = gObj.str("groupName", "title", "category", "name").orEmpty()
                val groupOffers = gObj.arr("offer", "offers") ?: continue
                for (oEl in groupOffers) {
                    oEl.asObjectOrNull()?.let { addOfferObj(it, groupCategory = groupName) }
                }
            }
        }

        // Fixture / flat schema: data.offers[]
        val items = data.arr("offers", "packages", "recommended")
        if (items != null) {
            for (el in items) {
                el.asObjectOrNull()?.let { addOfferObj(it) }
            }
        }

        return results
    }

    private fun extractQueryParam(url: String?, key: String): String? {
        if (url.isNullOrBlank()) return null
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (part in query.split('&')) {
            val idx = part.indexOf('=')
            if (idx > 0 && part.substring(0, idx) == key) {
                return percentDecode(part.substring(idx + 1))
            }
        }
        return null
    }

    private fun buildDeviceUuid(seed: String): String {
        val hex = CryptoPrimitives.sha512Hex("simvane-tsel-$seed").take(32)
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20, 32)}"
    }

    private fun parseFirstInt(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return FIRST_INT_REGEX.find(raw)?.groupValues?.get(1)?.toIntOrNull()
    }

    companion object {
        internal const val CIAM_BASE = "https://ciam.telkomsel.com"
        internal const val TDW_BASE = "https://tdw.telkomsel.com"
        internal const val MY_TSEL_ORIGIN = "https://my.telkomsel.com"
        internal const val REDIRECT_URI = "https://my.telkomsel.com/web/callback"
        internal const val WEB_APP_VERSION = "2.0.0"
        internal const val AUTH_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36"
        private const val DEFAULT_TOKEN_TTL_SECONDS = 86_400L * 7L
        private val FIRST_INT_REGEX = Regex("""(\d+)""")
        private const val BALANCE_TIMEOUT_MS = 10_000L
        private const val LOYALTY_TIMEOUT_MS = 6_000L
        private const val OFFERS_TIMEOUT_MS = 8_000L
        private const val AUTH_CHECKOUT_TIMEOUT_MS = 25_000L
    }
}
