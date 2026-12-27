package dev.simvane.core.telco

import dev.simvane.core.scoring.PromoOffer
import dev.simvane.core.scoring.PromoScorer
import dev.simvane.core.scoring.QuotaBuckets
import dev.simvane.core.scoring.StackingRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TelcoCryptoAndDriversTest {

    private class RecordingTransport(
        private val responder: (HttpRequest) -> HttpResponse,
    ) : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return responder(request)
        }
    }

    @Test
    fun operatorPreviewLabelsAndSessionTokenExpiryHelpers() {
        assertEquals("Line Red", Operator.TELKOMSEL.labelFor(isPreviewMode = true))
        assertEquals("Telkomsel", Operator.TELKOMSEL.labelFor(isPreviewMode = false))
        assertEquals("Line Blue", Operator.BYU.labelFor(isPreviewMode = true))
        assertEquals("by.U", Operator.BYU.labelFor(isPreviewMode = false))
        assertEquals("Line Amber", Operator.IM3.labelFor(isPreviewMode = true))
        assertEquals("IM3", Operator.IM3.labelFor(isPreviewMode = false))

        val now = 1_700_000_000_000L
        val expiredToken = SessionToken(
            simId = "sim-1",
            operator = Operator.TELKOMSEL,
            accessToken = "tok",
            issuedAtEpochMs = now - 10_000L,
            expiresAtEpochMs = now,
        )
        assertTrue(expiredToken.isExpired(now))
        assertEquals(0, expiredToken.daysRemaining(now))

        val farFutureToken = SessionToken(
            simId = "sim-2",
            operator = Operator.BYU,
            accessToken = "tok-far",
            issuedAtEpochMs = 0L,
            expiresAtEpochMs = Long.MAX_VALUE,
        )
        assertFalse(farFutureToken.isExpired(now))
        assertEquals(Int.MAX_VALUE, farFutureToken.daysRemaining(-10L))
        assertEquals(Int.MAX_VALUE, farFutureToken.daysRemaining(0L))
    }

    @Test
    fun prefixRouterNormalizesMasksAndDetectsOperators() {
        assertEquals("6281234564821", PrefixRouter.normalizeMsisdn("0812-3456-4821"))
        assertEquals("6281234564821", PrefixRouter.normalizeMsisdn("+62 812 3456 4821"))
        assertEquals("6281234564821", PrefixRouter.normalizeMsisdn("6281234564821"))
        assertEquals("6281234564821", PrefixRouter.normalizeMsisdn("006281234564821"))
        assertEquals("6281234564821", PrefixRouter.normalizeMsisdn("0062081234564821"))
        assertEquals("0812 •••• 4821", PrefixRouter.maskMsisdn("+62 812-3456-4821"))

        // Safe masking for short inputs (< 10 digits)
        assertEquals("08 •••• 45", PrefixRouter.maskMsisdn("0812345"))
        assertEquals("••••", PrefixRouter.maskMsisdn("0812"))
        assertEquals("", PrefixRouter.maskMsisdn(""))

        // by.U prefixes
        assertEquals(Operator.BYU, PrefixRouter.detectOperator("085154001122"))
        assertEquals(Operator.BYU, PrefixRouter.detectOperator("+6285159123456"))
        assertEquals(Operator.BYU, PrefixRouter.detectOperator("085171234567"))
        assertEquals(Operator.BYU, PrefixRouter.detectOperator("6285181234567"))

        // 0851 fallback to Telkomsel when not matching specific by.U prefixes
        assertEquals(Operator.TELKOMSEL, PrefixRouter.detectOperator("085100123456"))
        assertEquals(Operator.TELKOMSEL, PrefixRouter.detectOperator("006285100123456"))

        // Telkomsel prefixes
        assertEquals(Operator.TELKOMSEL, PrefixRouter.detectOperator("081234564821"))
        assertEquals(Operator.TELKOMSEL, PrefixRouter.detectOperator("082199887766"))
        assertEquals(Operator.TELKOMSEL, PrefixRouter.detectOperator("085311223344"))

        // Indosat IM3 prefixes
        assertEquals(Operator.IM3, PrefixRouter.detectOperator("081512345678"))
        assertEquals(Operator.IM3, PrefixRouter.detectOperator("085712345678"))
        assertEquals(Operator.IM3, PrefixRouter.detectOperator("6285812345678"))

        // Unknown prefix & invalid lengths
        assertNull(PrefixRouter.detectOperator("089612345678"))
        assertNull(PrefixRouter.detectOperator("0812345"))
        assertNull(PrefixRouter.detectOperator("08123456789012"))
    }

    @Test
    fun cryptoPrimitivesMatchVerifiedOpenSslAndCarrierVectors() {
        // 1. AES-128-OFB OpenSSL EVP_BytesToKey (MD5, no salt) with synthetic test password
        val tselCipher = CryptoPrimitives.aes128OfbOpenSslBase64(
            plaintextUtf8 = """{"accessToken":"tok_123","timestamp":"1700000000"}""",
            password = "test-ofb-password",
        )
        assertEquals("wlLziA+NiirwRPiHWE6iwjeN3OuDMkuYm0MVHkKdBiv0cDyoNHA4DUkwppN9SGt0slo=", tselCipher)

        // 2. AES-256-CBC /v1/utility/configuration decrypt (with whitespace stripping & synthetic 32-byte key)
        val syntheticAesKey = "0123456789ABCDEF0123456789ABCDEF"
        val byuConfigCipherWithWhitespace =
            "AAECAwQFBgcICQoLDA0OD5tFDedl+T1g4OoR5qNfaMmusYW/e1kItRGdRnytp\n  guG7hXN+KX5bC3LjlqrwYGQvu/MX0fV9bPAajBSU5yZ3cY="
        val decryptedConfig = CryptoPrimitives.aes256CbcDecryptBase64(
            base64IvPlusCiphertext = byuConfigCipherWithWhitespace,
            utf8Key32 = syntheticAesKey,
        )
        assertEquals("""{"data":{"hmacSecretKey":"byu_live_hmac_secret_99"}}""", decryptedConfig)

        // 3. by.U HMAC-SHA256 lowercase hex
        val signature = CryptoPrimitives.hmacSha256Hex(
            keyUtf8 = "byu_live_hmac_secret_99",
            messageUtf8 = """{"plan_id":"plan-14gb","payment_method":"qris"}""",
        )
        assertEquals("1e87d791ee36ad38068ec310fef95205730d431bc4bce35973f830d07470dd5c", signature)

        // 4. Indosat SHA-512 lowercase hex + oddIndexChars
        assertEquals(
            "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f",
            CryptoPrimitives.sha512Hex("abc"),
        )
        assertEquals("bdf", CryptoPrimitives.oddIndexChars("abcdef"))
    }

    @Test
    fun sessionVaultExpiringFilterAndSingleFlightRefreshCoalescing() = runTest {
        val now = 1_700_000_000_000L
        val dayMs = 86_400_000L
        val vault = SessionVault()
        vault.put(
            SessionToken(
                simId = "sim-1",
                operator = Operator.TELKOMSEL,
                accessToken = "tok-1",
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + 2 * dayMs,
            ),
        )
        vault.put(
            SessionToken(
                simId = "sim-2",
                operator = Operator.BYU,
                accessToken = "tok-2",
                issuedAtEpochMs = now,
                expiresAtEpochMs = now + 10 * dayMs,
            ),
        )

        val expiring = vault.expiringWithinDays(nowEpochMs = now, days = 3)
        assertEquals(listOf("sim-1"), expiring.map { it.simId })

        val refreshedToken = SessionToken(
            simId = "sim-1",
            operator = Operator.TELKOMSEL,
            accessToken = "refreshed-token",
            issuedAtEpochMs = now,
            expiresAtEpochMs = now + 14 * dayMs,
        )
        var refreshExecutions = 0
        val results = (1..5).map {
            async {
                vault.withSingleFlightRefresh("sim-1") {
                    refreshExecutions++
                    delay(20)
                    refreshedToken
                }
            }
        }.awaitAll()

        assertEquals(1, refreshExecutions)
        assertTrue(results.all { it.accessToken == "refreshed-token" })
    }

    @Test
    fun sessionVaultLeaderCancellationRecoversWithoutWedgingSubsequentRefresh() = runTest {
        val now = 1_700_000_000_000L
        val vault = SessionVault()
        val leaderStarted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()

        val leaderJob = launch {
            vault.withSingleFlightRefresh("sim-1") {
                leaderStarted.complete(Unit)
                gate.await()
                SessionToken(
                    simId = "sim-1",
                    operator = Operator.TELKOMSEL,
                    accessToken = "never-returned",
                    issuedAtEpochMs = now,
                    expiresAtEpochMs = now + 86_400_000L,
                )
            }
        }

        leaderStarted.await()
        leaderJob.cancel(CancellationException("caller cancelled"))
        leaderJob.join()

        val recoveredToken = SessionToken(
            simId = "sim-1",
            operator = Operator.TELKOMSEL,
            accessToken = "recovered-token",
            issuedAtEpochMs = now,
            expiresAtEpochMs = now + 86_400_000L * 10,
        )
        val result = vault.withSingleFlightRefresh("sim-1") { recoveredToken }
        assertEquals("recovered-token", result.accessToken)
    }

    @Test
    fun checkoutStateMachineEnforcesFrictionGatePulsaRoutingAndNoAutoRetry() {
        val overwriteOffer = PromoScorer.score(
            PromoOffer(
                id = "offer-ow",
                simId = "sim-tsel",
                operatorCode = "tsel",
                operatorName = "Line Red",
                maskedMsisdn = "0812 •••• 4821",
                title = "Overwrite Pack 30 GB",
                buckets = QuotaBuckets(mainGb = 30.0),
                validityDays = 30,
                priceIdr = 50_000L,
                stackingRule = StackingRule.OVERWRITES_MAIN,
            ),
        )
        val lowPulsaSim = sampleSim(pulsaIdr = 10_000L, radioState = SimRadioState.ACTIVE_DATA)
        val enoughPulsaSim = sampleSim(pulsaIdr = 75_000L, radioState = SimRadioState.ACTIVE_DATA)

        // Low pulsa cannot select PULSA
        val lowStart = CheckoutStateMachine.initial(overwriteOffer, lowPulsaSim)
        assertFalse(lowStart.canPayWithPulsa)
        assertTrue(lowStart.requiresFrictionGate)
        assertFalse(lowStart.canProceed)

        val afterIllegalPulsa = CheckoutStateMachine.reduce(
            lowStart,
            CheckoutEvent.SelectPaymentMethod(PaymentMethod.PULSA),
        )
        assertIs<CheckoutUiState.Review>(afterIllegalPulsa)
        assertEquals(PaymentMethod.QRIS, afterIllegalPulsa.paymentMethod)

        // Zero-price offer blocks PULSA
        val zeroPriceOffer = PromoScorer.score(overwriteOffer.offer.copy(priceIdr = 0L))
        val zeroReview = CheckoutStateMachine.initial(zeroPriceOffer, enoughPulsaSim)
        assertFalse(zeroReview.canPayWithPulsa)

        // Friction gate blocks ProceedFromReview and OrderCreated until acknowledged
        val start = CheckoutStateMachine.initial(overwriteOffer, enoughPulsaSim)
        val withPulsa = CheckoutStateMachine.reduce(
            start,
            CheckoutEvent.SelectPaymentMethod(PaymentMethod.PULSA),
        )
        assertIs<CheckoutUiState.Review>(withPulsa)
        assertEquals(PaymentMethod.PULSA, withPulsa.paymentMethod)

        val blockedProceed = CheckoutStateMachine.reduce(withPulsa, CheckoutEvent.ProceedFromReview)
        assertIs<CheckoutUiState.Review>(blockedProceed)

        // Acknowledge friction gate -> ProceedFromReview -> PulsaFinalConfirm (never QRIS!)
        val acknowledged = CheckoutStateMachine.reduce(
            withPulsa,
            CheckoutEvent.SetOverwriteAcknowledged(true),
        )
        val pulsaConfirm = CheckoutStateMachine.reduce(acknowledged, CheckoutEvent.ProceedFromReview)
        assertIs<CheckoutUiState.PulsaFinalConfirm>(pulsaConfirm)

        // NetworkTimeout sets isTimeoutNoAutoRetry = true
        val timedOut = CheckoutStateMachine.reduce(
            pulsaConfirm,
            CheckoutEvent.NetworkTimeout("Carrier timed out — do not auto-retry"),
        )
        assertIs<CheckoutUiState.FailedOrExpired>(timedOut)
        assertTrue(timedOut.isTimeoutNoAutoRetry)
    }

    @Test
    fun checkoutStateMachineCreatingOrderBlocksDoubleSubmitAndValidatesOrders() {
        val stackingOffer = PromoScorer.score(
            PromoOffer(
                id = "offer-stack",
                simId = "sim-tsel",
                operatorCode = "tsel",
                operatorName = "Line Red",
                maskedMsisdn = "0812 •••• 4821",
                title = "Stack Pack 15 GB",
                buckets = QuotaBuckets(mainGb = 15.0),
                validityDays = 30,
                priceIdr = 40_000L,
                stackingRule = StackingRule.STACKS,
            ),
        )
        val activeSim = sampleSim(pulsaIdr = 60_000L, radioState = SimRadioState.ACTIVE_DATA)

        // QRIS: ProceedFromReview enters CreatingOrder and ignores duplicate submits
        val review = CheckoutStateMachine.initial(stackingOffer, activeSim)
        assertFalse(review.requiresFrictionGate)
        val creating = CheckoutStateMachine.reduce(review, CheckoutEvent.ProceedFromReview)
        assertIs<CheckoutUiState.CreatingOrder>(creating)
        assertEquals(PaymentMethod.QRIS, creating.paymentMethod)
        assertEquals("req_offer-stack", creating.clientRequestId)

        val afterDoubleTap = CheckoutStateMachine.reduce(creating, CheckoutEvent.ProceedFromReview)
        assertEquals(creating, afterDoubleTap)

        // Mismatched paymentMethod, offerId, or operator are rejected
        val wrongMethodOrder = CheckoutOrder(
            orderId = "ORD-BAD-1",
            operator = Operator.TELKOMSEL,
            offerId = "offer-stack",
            paymentMethod = PaymentMethod.PULSA,
            amountIdr = 40_000L,
        )
        assertEquals(creating, CheckoutStateMachine.reduce(creating, CheckoutEvent.OrderCreated(wrongMethodOrder)))

        val wrongOfferOrder = wrongMethodOrder.copy(
            orderId = "ORD-BAD-2",
            paymentMethod = PaymentMethod.QRIS,
            offerId = "other-offer",
        )
        assertEquals(creating, CheckoutStateMachine.reduce(creating, CheckoutEvent.OrderCreated(wrongOfferOrder)))

        val wrongOperatorOrder = wrongMethodOrder.copy(
            orderId = "ORD-BAD-3",
            paymentMethod = PaymentMethod.QRIS,
            operator = Operator.BYU,
        )
        assertEquals(creating, CheckoutStateMachine.reduce(creating, CheckoutEvent.OrderCreated(wrongOperatorOrder)))

        // Valid QRIS order transitions to QrAwaitingPayment
        val validQrisOrder = CheckoutOrder(
            orderId = "ORD-QR-1",
            operator = Operator.TELKOMSEL,
            offerId = "offer-stack",
            paymentMethod = PaymentMethod.QRIS,
            amountIdr = 40_000L,
            qrPayload = "000201...",
        )
        val qrAwaiting = CheckoutStateMachine.reduce(creating, CheckoutEvent.OrderCreated(validQrisOrder))
        assertIs<CheckoutUiState.QrAwaitingPayment>(qrAwaiting)

        // Timeout preserves existing order; ManualStatusCheck recovers back to VerifyingCarrier without re-creating
        val timedOut = CheckoutStateMachine.reduce(
            qrAwaiting,
            CheckoutEvent.NetworkTimeout("Timed out checking status"),
        )
        assertIs<CheckoutUiState.FailedOrExpired>(timedOut)
        assertTrue(timedOut.isTimeoutNoAutoRetry)
        assertEquals("ORD-QR-1", timedOut.order?.orderId)

        val rechecking = CheckoutStateMachine.reduce(timedOut, CheckoutEvent.ManualStatusCheck)
        assertIs<CheckoutUiState.VerifyingCarrier>(rechecking)
        assertEquals("ORD-QR-1", rechecking.order.orderId)
        assertEquals(OrderStatus.VERIFYING_CARRIER, rechecking.order.status)

        // ManualStatusCheck is ignored when order == null or isTimeoutNoAutoRetry == false
        val failedNoOrder = timedOut.copy(order = null)
        assertEquals(failedNoOrder, CheckoutStateMachine.reduce(failedNoOrder, CheckoutEvent.ManualStatusCheck))
        val expiredNotTimeout = timedOut.copy(isTimeoutNoAutoRetry = false)
        assertEquals(expiredNotTimeout, CheckoutStateMachine.reduce(expiredNotTimeout, CheckoutEvent.ManualStatusCheck))
    }

    @Test
    fun checkoutFrictionGateTriggersOnEsimOffAndUnknownStackingWithMainQuota() {
        val stackingOffer = PromoScorer.score(
            PromoOffer(
                id = "offer-stack",
                simId = "sim-tsel",
                operatorCode = "tsel",
                operatorName = "Line Red",
                maskedMsisdn = "0812 •••• 4821",
                title = "Stack Pack 10 GB",
                buckets = QuotaBuckets(mainGb = 10.0),
                validityDays = 30,
                priceIdr = 30_000L,
                stackingRule = StackingRule.STACKS,
            ),
        )
        val esimOffSim = sampleSim(pulsaIdr = 50_000L, radioState = SimRadioState.ESIM_OFF)
        val esimOffReview = CheckoutStateMachine.initial(stackingOffer, esimOffSim)
        assertTrue(esimOffReview.requiresFrictionGate)
        assertFalse(esimOffReview.canProceed)

        val unknownStackOffer = PromoScorer.score(
            stackingOffer.offer.copy(id = "offer-unk", stackingRule = StackingRule.UNKNOWN),
        )
        val activeWithMainSim = sampleSim(pulsaIdr = 50_000L, radioState = SimRadioState.ACTIVE_DATA, mainGb = 5.0)
        val unknownWithMain = CheckoutStateMachine.initial(unknownStackOffer, activeWithMainSim)
        assertTrue(unknownWithMain.requiresFrictionGate)

        val activeEmptySim = sampleSim(pulsaIdr = 50_000L, radioState = SimRadioState.ACTIVE_DATA, mainGb = 0.0)
        val unknownEmpty = CheckoutStateMachine.initial(unknownStackOffer, activeEmptySim)
        assertFalse(unknownEmpty.requiresFrictionGate)
    }

    @Test
    fun telkomselDriverParsesGoldenJsonEnforcesNoRetryNoRedirectAndAuthErrors() = runTest {
        val fixedNow = 1_700_000_000_000L
        val transport = RecordingTransport { req ->
            when {
                req.url.contains("/iam/v1/realms/tsel/authenticate") && req.body.isNullOrEmpty() -> HttpResponse(
                    statusCode = 200,
                    body = """{"authId":"auth_jwt_1"}""",
                    headers = mapOf("Set-Cookie" to listOf("amlbcookie=01; Path=/")),
                )
                req.url.contains("/iam/v1/realms/tsel/authenticate") -> HttpResponse(
                    statusCode = 200,
                    body = """{"tokenId":"tok_id_1"}""",
                )
                req.url.contains("/iam/v1/oauth2/realms/tsel/authorize") -> HttpResponse(
                    statusCode = 302,
                    body = "",
                    headers = mapOf("Location" to listOf("https://my.telkomsel.com/web/callback?code=code_123")),
                )
                req.url.contains("/iam/v1/oauth2/realms/tsel/access_token") -> HttpResponse(
                    statusCode = 200,
                    body = """{"access_token":"tok_123","id_token":"id_456","expires_in":3600}""",
                )
                req.url.contains("/api/subscriber/profile-balance") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"00000","data":{"balance":"42500","activePeriod":"2027-01-15"}}""",
                )
                req.url.contains("/api/subscriber/v5/bonuses") -> HttpResponse(
                    statusCode = 200,
                    body = """
                        {
                          "status":"00000",
                          "data":{
                            "bonuses":[
                              {"name":"Internet Utama","remaining":"12.5","unit":"GB","remainingDays":14},
                              {"name":"Kuota Lokal Area","remaining":2048,"unit":"MB","remainingDays":14}
                            ]
                          }
                        }
                    """.trimIndent(),
                )
                req.url.contains("/api/offers/recommended/v2") -> HttpResponse(
                    statusCode = 200,
                    body = """
                        {
                          "status":"00000",
                          "data":{
                            "offers":[
                              {"offerId":"TSEL-25","name":"Regional Plus 25 GB","price":"65000","regularPrice":80000,"validityDays":30,"mainGb":15,"localGb":10,"localArea":"Local area"}
                            ]
                          }
                        }
                    """.trimIndent(),
                )
                req.url.contains("/api/payment/fulfillment/v2") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"00000","data":{"orderid":"ORD-TSEL-1","qrURL":"https://qris.tsel/1","amount":65000}}""",
                )
                req.url.contains("/api/payment/status") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"00000","data":{"paymentStatus":"paid"}}""",
                )
                else -> error("Unexpected Telkomsel URL: ${req.url}")
            }
        }

        val driver = TelkomselDriver(transport = transport, nowEpochMs = { fixedNow })

        // Verify OTP & token-exchange POSTs set allowRetry = false and followRedirects = false
        val challenge = driver.requestOtp("081234564821")
        assertIs<AuthStepResult.OtpChallengeSent>(challenge)
        val authResult = driver.verifyOtp("081234564821", "123456", challenge)
        assertIs<AuthStepResult.Authenticated>(authResult)

        val otpAndTokenPosts = transport.requests.filter {
            it.method == "POST" && (it.url.contains("/authenticate") || it.url.contains("/access_token"))
        }
        assertEquals(3, otpAndTokenPosts.size)
        otpAndTokenPosts.forEach { req ->
            assertFalse(req.allowRetry, "OTP/token POST ${req.url} must disable retry")
            assertFalse(req.followRedirects, "OTP/token POST ${req.url} must disable redirects")
        }

        val token = authResult.token
        val snapshot = driver.syncAccount("sim-tsel", "081234564821", token)
        assertEquals(42_500L, snapshot.account.pulsaIdr)
        assertEquals(12.5, snapshot.account.buckets.mainGb, 0.001)
        assertEquals(2.0, snapshot.account.buckets.localGb, 0.001)
        assertEquals(14, snapshot.account.quotaExpiryDays)
        assertEquals(1, snapshot.offers.size)
        assertEquals("TSEL-25", snapshot.offers.first().id)
        assertEquals(StackingRule.UNKNOWN, snapshot.offers.first().stackingRule)

        // Verify double-Bearer AES-128-OFB accessauthorization + authorization headers & CIAM output callbacks
        val otpVerifyReq = transport.requests.first {
            it.method == "POST" && it.url.contains("/authenticate") && it.body.orEmpty().contains("PasswordCallback")
        }
        assertTrue(otpVerifyReq.body.orEmpty().contains("One Time Password"))
        assertTrue(otpVerifyReq.body.orEmpty().contains("Submit OTP"))
        val tokenReq = transport.requests.first { it.url.contains("/access_token") }
        assertTrue(tokenReq.url.contains("client_secret="))
        val syncReq = transport.requests.first { it.url.contains("/api/subscriber/profile-balance") }
        val accessAuth = syncReq.headers["accessauthorization"]!!
        val idAuth = syncReq.headers["authorization"]!!
        assertTrue(accessAuth.startsWith("Bearer Bearer "))
        assertTrue(idAuth.startsWith("Bearer Bearer "))
        assertEquals("2", syncReq.headers["authserver"])
        assertEquals("WEB", syncReq.headers["channelid"])

        val order = driver.createCheckoutOrder(token, "TSEL-25", PaymentMethod.QRIS)
        assertEquals("ORD-TSEL-1", order.orderId)
        assertEquals("https://qris.tsel/1", order.qrImageUrl)
        val checkoutReq = transport.requests.first { it.url.contains("/api/payment/fulfillment/v2") }
        assertFalse(checkoutReq.allowRetry, "Telkomsel checkout POST must never auto-retry")
        assertFalse(checkoutReq.followRedirects, "Telkomsel checkout POST must never follow redirects")

        assertEquals(OrderStatus.ACTIVATED, driver.pollOrderStatus(token, order))

        // Verify HTTP 401 throws TelcoAuthExpiredException
        val expiredTransport = RecordingTransport { HttpResponse(statusCode = 401, body = """{"message":"expired"}""") }
        val expiredDriver = TelkomselDriver(transport = expiredTransport, nowEpochMs = { fixedNow })
        assertFailsWith<TelcoAuthExpiredException> {
            expiredDriver.syncAccount("sim-tsel", "081234564821", token)
        }
    }

    @Test
    fun byuDriverDecryptsConfigSignsHmacOrderAndDisablesRetry() = runTest {
        val byuCfgB64 =
            "AAECAwQFBgcICQoLDA0OD5tFDedl+T1g4OoR5qNfaMmusYW/e1kItRGdRnytpguG7hXN+KX5bC3LjlqrwYGQvu/MX0fV9bPAajBSU5yZ3cY="
        val transport = RecordingTransport { req ->
            when {
                req.url.endsWith("/v1/utility/configuration") -> HttpResponse(200, byuCfgB64)
                req.url.contains("/v2/service-account/details") -> HttpResponse(
                    200,
                    """{"data":{"billingAccountId":"ACC-99","balance":18000}}""",
                )
                req.url.contains("/v2/account/usage") -> HttpResponse(
                    200,
                    """{"data":{"usage":[{"name":"Main Data","remaining":14.0,"unit":"GB","expiryDays":21}]}}""",
                )
                req.url.contains("/v1/items/grouped") -> HttpResponse(
                    200,
                    """{"data":{"groups":[{"items":[{"planId":"plan-14gb","name":"All-Day 14 GB","price":35000,"validityDays":30,"mainGb":14}]}]}}""",
                )
                req.url.endsWith("/v3/orders") -> HttpResponse(
                    200,
                    """{"data":{"orderId":"BYU-ORD-7","qrString":"000201010212...","totalAmount":35000}}""",
                )
                else -> error("Unexpected by.U URL: ${req.url}")
            }
        }

        val driver = ByuDriver(
            transport = transport,
            nowEpochMs = { 1_700_000_000_000L },
            config = ByuClientConfig(configAesKey = "0123456789ABCDEF0123456789ABCDEF"),
        )
        assertIs<AuthStepResult.WebViewLoginRequired>(driver.requestOtp("085154123456"))

        val token = SessionToken(
            simId = "sim-byu",
            operator = Operator.BYU,
            accessToken = "ruby_jwt_abc",
            issuedAtEpochMs = 1_700_000_000_000L,
            expiresAtEpochMs = 1_700_000_000_000L + 86_400_000L * 7,
        )

        val snapshot = driver.syncAccount("sim-byu", "085154123456", token)
        assertEquals(18_000L, snapshot.account.pulsaIdr)
        assertEquals(14.0, snapshot.account.buckets.mainGb, 0.001)
        assertEquals("plan-14gb", snapshot.offers.single().id)
        assertEquals(StackingRule.UNKNOWN, snapshot.offers.single().stackingRule)

        val order = driver.createCheckoutOrder(token, "plan-14gb", PaymentMethod.QRIS)
        assertEquals("BYU-ORD-7", order.orderId)
        assertEquals("000201010212...", order.qrPayload)

        val orderReq = transport.requests.first { it.url.endsWith("/v3/orders") }
        assertFalse(orderReq.allowRetry, "by.U /v3/orders must never auto-retry")
        assertFalse(orderReq.followRedirects, "by.U /v3/orders must never follow redirects")
        assertEquals(
            "1e87d791ee36ad38068ec310fef95205730d431bc4bce35973f830d07470dd5c",
            orderReq.headers["X-Signature"],
        )

        val expiredDriver = ByuDriver(
            transport = RecordingTransport { HttpResponse(401, """{"message":"unauthorized"}""") },
            nowEpochMs = { 1_700_000_000_000L },
        )
        assertFailsWith<TelcoAuthExpiredException> {
            expiredDriver.syncAccount("sim-byu", "085154123456", token)
        }
    }

    @Test
    fun indosatDriverForwardsF5CookiesSignsSha512DisablesRetryAndPreservesOrderIdOnStep2Failure() = runTest {
        var nowMs = 1_700_000_000_000L
        val transport = RecordingTransport { req ->
            when {
                req.url.endsWith("/token/guest") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"0","data":{"tokenid":"guest_tok_1"}}""",
                    headers = mapOf("Set-Cookie" to listOf("TS01f5cookie=abc123; Path=/; HttpOnly")),
                )
                req.url.endsWith("/otp/send/v1") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"0","transid":"TRX-OTP-1"}""",
                )
                req.url.endsWith("/otp/validate/v1") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"0","data":{"tokenid":"im3_tok","uid":"im3_uid_99"}}""",
                )
                req.url.endsWith("/dashboard/get/v4") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"0","data":{"prepaidinfo":{"balance":25000,"cardactiveuntil":"2027-01-15"},"packdata":{"packageslist":[{"ServiceName":"Freedom","Quotas":[{"benefitType":"DATA","name":"Kuota Utama","remainingQuota":"8.5","quotaUnit":"GB","remainingDays":12}]}]}}}""",
                )
                req.url.endsWith("/personalization/packs") -> HttpResponse(
                    statusCode = 200,
                    body = """{"status":"0","data":{"commercial_package":[{"pvr_code":"IM3-CVM-1","package_name":"National 20 GB","tariff":50000,"validity":"30","commercial_attribute":{"total_data_quota":"20 GB"}}]}}""",
                )
                req.url.endsWith("/packages/activate") -> {
                    nowMs += 5_000L // advance clock between step 1 and step 2
                    HttpResponse(
                        statusCode = 200,
                        body = """{"data":{"orderId":"IM3-ORD-9","amount":50000}}""",
                    )
                }
                req.url.endsWith("/payment/payment") -> HttpResponse(
                    statusCode = 200,
                    body = """{"data":{"orderId":"IM3-ORD-9","qrString":"OTTO-QR-9","amount":50000}}""",
                )
                else -> error("Unexpected Indosat URL: ${req.url}")
            }
        }

        val driver = IndosatDriver(transport = transport, nowEpochMs = { nowMs })
        val challenge = driver.requestOtp("085712345678")
        assertIs<AuthStepResult.OtpChallengeSent>(challenge)
        assertEquals("abc123", challenge.cookies["TS01f5cookie"])

        val auth = driver.verifyOtp("085712345678", "654321", challenge)
        assertIs<AuthStepResult.Authenticated>(auth)

        val otpSendReq = transport.requests.first { it.url.endsWith("/otp/send/v1") }
        val otpValReq = transport.requests.first { it.url.endsWith("/otp/validate/v1") }
        assertFalse(otpSendReq.allowRetry)
        assertFalse(otpSendReq.followRedirects)
        assertFalse(otpValReq.allowRetry)
        assertFalse(otpValReq.followRedirects)
        assertTrue(otpSendReq.headers["Cookie"].orEmpty().contains("TS01f5cookie=abc123"))
        assertEquals(128, otpSendReq.headers["x-imi-oauth"]?.length)
        assertEquals(128, otpSendReq.headers["X-IMI-HASH"]?.length)

        val token = auth.token
        val snapshot = driver.syncAccount("sim-im3", "085712345678", token)
        assertEquals(25_000L, snapshot.account.pulsaIdr)
        assertEquals(8.5, snapshot.account.buckets.mainGb, 0.001)
        assertEquals("IM3-CVM-1", snapshot.offers.single().id)
        assertEquals(StackingRule.UNKNOWN, snapshot.offers.single().stackingRule)

        val order = driver.createCheckoutOrder(token, "IM3-CVM-1", PaymentMethod.QRIS)
        assertEquals("IM3-ORD-9", order.orderId)
        assertEquals("OTTO-QR-9", order.qrPayload)

        val activateReq = transport.requests.first { it.url.endsWith("/packages/activate") }
        val paymentReq = transport.requests.first { it.url.endsWith("/payment/payment") }
        assertFalse(activateReq.allowRetry, "Indosat /packages/activate must never auto-retry")
        assertFalse(activateReq.followRedirects, "Indosat /packages/activate must never follow redirects")
        assertFalse(paymentReq.allowRetry, "Indosat /payment/payment must never auto-retry")
        assertFalse(paymentReq.followRedirects, "Indosat /payment/payment must never follow redirects")
        assertTrue(
            activateReq.headers["X-IMI-UID"] != paymentReq.headers["X-IMI-UID"],
            "Step 2 must recompute fresh signed headers",
        )

        // Step-2 failure must throw OrderCreationPartialFailure preserving orderId
        val partialFailDriver = IndosatDriver(
            transport = RecordingTransport { req ->
                when {
                    req.url.endsWith("/packages/activate") -> HttpResponse(
                        statusCode = 200,
                        body = """{"data":{"orderId":"IM3-ORD-PARTIAL","amount":50000}}""",
                    )
                    req.url.endsWith("/payment/payment") -> HttpResponse(
                        statusCode = 502,
                        body = """{"message":"gateway timeout"}""",
                    )
                    else -> error("Unexpected URL: ${req.url}")
                }
            },
            nowEpochMs = { nowMs },
        )
        val partialError = assertFailsWith<OrderCreationPartialFailure> {
            partialFailDriver.createCheckoutOrder(token, "IM3-CVM-1", PaymentMethod.QRIS)
        }
        assertEquals("IM3-ORD-PARTIAL", partialError.orderId)
    }

    @Test
    fun driversExecuteBalanceAndOfferEndpointsInParallelNotSequentially() = runTest {
        val fixedNow = 1_700_000_000_000L
        val perRequestDelayMs = 100L

        val delayedTelkomselTransport = object : HttpTransport {
            override suspend fun execute(request: HttpRequest): HttpResponse {
                delay(perRequestDelayMs)
                return when {
                    request.url.contains("/api/subscriber/profile-balance") ->
                        HttpResponse(200, """{"status":"00000","data":{"balance":"15000","activePeriod":"2027-01-15"}}""")
                    request.url.contains("/api/subscriber/v5/bonuses") ->
                        HttpResponse(200, """{"status":"00000","data":{"bonuses":[{"name":"Internet Utama","remaining":"10","unit":"GB","remainingDays":10}]}}""")
                    request.url.contains("/api/subscriber/loyalty-info") ->
                        HttpResponse(200, """{"status":"00000","data":{"profiles":{"loyalty_points":120}}}""")
                    request.url.contains("/api/offers/recommended/v2") ->
                        HttpResponse(200, """{"status":"00000","data":{"offers":[{"offerId":"T1","name":"Pack 10 GB","price":30000,"validityDays":30,"mainGb":10}]}}""")
                    else -> HttpResponse(404, "{}")
                }
            }
        }

        val tselToken = SessionToken(
            simId = "sim-tsel",
            operator = Operator.TELKOMSEL,
            accessToken = "tok",
            secondaryToken = "id_tok",
            issuedAtEpochMs = fixedNow,
            expiresAtEpochMs = fixedNow + 86_400_000L,
        )
        val tselStart = currentTime
        val tselSnap = TelkomselDriver(delayedTelkomselTransport, nowEpochMs = { fixedNow })
            .syncAccount("sim-tsel", "081234564821", tselToken)
        val tselElapsed = currentTime - tselStart
        assertEquals(10.0, tselSnap.account.buckets.mainGb, 0.001)
        assertEquals(120L, tselSnap.account.loyaltyPoints)
        assertEquals(1, tselSnap.offers.size)
        assertTrue(
            tselElapsed < perRequestDelayMs * 2,
            "Expected parallel Telkomsel sync (~${perRequestDelayMs}ms), got ${tselElapsed}ms",
        )

        val delayedIndosatTransport = object : HttpTransport {
            override suspend fun execute(request: HttpRequest): HttpResponse {
                delay(perRequestDelayMs)
                return when {
                    request.url.endsWith("/dashboard/get/v4") ->
                        HttpResponse(200, """{"status":"0","data":{"prepaidinfo":{"balance":20000,"cardactiveuntil":"2027-01-15"},"packdata":{"packageslist":[{"ServiceName":"Freedom","Quotas":[{"benefitType":"DATA","name":"Kuota Utama","remainingQuota":"12","quotaUnit":"GB","remainingDays":15}]}]}}}""")
                    request.url.endsWith("/personalization/packs") ->
                        HttpResponse(200, """{"status":"0","data":{"commercial_package":[{"pvr_code":"I1","package_name":"Pack 20 GB","tariff":50000,"validity":"30","commercial_attribute":{"total_data_quota":"20 GB"}}]}}""")
                    request.url.endsWith("/packages/search") ->
                        HttpResponse(200, """{"status":"0","data":{"commercial_package_category":[]}}""")
                    else -> HttpResponse(404, "{}")
                }
            }
        }

        val im3Token = SessionToken(
            simId = "sim-im3",
            operator = Operator.IM3,
            accessToken = "im3_tok",
            cookies = mapOf("TS01" to "ok"),
            issuedAtEpochMs = fixedNow,
            expiresAtEpochMs = fixedNow + 86_400_000L,
        )
        val im3Start = currentTime
        val im3Snap = IndosatDriver(delayedIndosatTransport, nowEpochMs = { fixedNow })
            .syncAccount("sim-im3", "085712345678", im3Token)
        val im3Elapsed = currentTime - im3Start
        assertEquals(12.0, im3Snap.account.buckets.mainGb, 0.001)
        assertEquals(1, im3Snap.offers.size)
        assertTrue(
            im3Elapsed < perRequestDelayMs * 2,
            "Expected parallel Indosat sync (~${perRequestDelayMs}ms), got ${im3Elapsed}ms",
        )
    }

    @Test
    fun dottedThousandsAndPercentDecodeAndCarrierErrorPropagationWork() = runTest {
        val json = parseJsonObjectOrNull("""{"price":"65.000","big":"1.250.000","days":"30"}""")!!
        assertEquals(65_000L, json.lng("price"))
        assertEquals(1_250_000L, json.lng("big"))
        assertEquals(30, json.intVal("days"))

        assertEquals("abc/def+ghi", percentDecode("abc%2Fdef%2Bghi"))

        // Indosat non-zero non-auth dashboard status must throw TelcoHttpException, not return 0 GB
        val errDriver = IndosatDriver(
            transport = RecordingTransport {
                HttpResponse(200, """{"status":"500","message":"upstream error"}""")
            },
            nowEpochMs = { 1_700_000_000_000L },
        )
        val tok = SessionToken(
            simId = "sim-im3",
            operator = Operator.IM3,
            accessToken = "tok",
            issuedAtEpochMs = 1_700_000_000_000L,
            expiresAtEpochMs = 1_700_086_400_000L,
        )
        assertFailsWith<TelcoHttpException> {
            errDriver.syncBalance("sim-im3", "085712345678", tok)
        }

        // Indosat fetchOffers must rethrow TelcoAuthExpiredException on 401
        val expiredDriver = IndosatDriver(
            transport = RecordingTransport { HttpResponse(401, """{"message":"expired"}""") },
            nowEpochMs = { 1_700_000_000_000L },
        )
        assertFailsWith<TelcoAuthExpiredException> {
            expiredDriver.fetchOffers("sim-im3", "085712345678", tok)
        }

        // CheckoutStateMachine rejects QRIS OrderCreated when PULSA is selected, and ignores ProceedFromReview in PulsaFinalConfirm
        val sim = sampleSim(pulsaIdr = 100_000L, radioState = SimRadioState.ACTIVE_DATA)
        val offer = PromoOffer(
            id = "o1",
            simId = sim.id,
            operatorCode = sim.operator.code,
            operatorName = sim.operator.displayName,
            maskedMsisdn = sim.maskedMsisdn,
            title = "Pack 10 GB",
            buckets = QuotaBuckets(mainGb = 10.0),
            validityDays = 30,
            priceIdr = 25_000L,
            stackingRule = StackingRule.STACKS,
        )
        val scored = PromoScorer.score(offer)
        val reviewPulsa = CheckoutStateMachine.reduce(
            CheckoutStateMachine.initial(scored, sim),
            CheckoutEvent.SelectPaymentMethod(PaymentMethod.PULSA),
        ) as CheckoutUiState.Review
        val qrisOrder = CheckoutOrder(
            orderId = "ORD-1",
            operator = sim.operator,
            offerId = offer.id,
            paymentMethod = PaymentMethod.QRIS,
            status = OrderStatus.AWAITING_PAYMENT,
            amountIdr = 25_000L,
        )
        assertEquals(reviewPulsa, CheckoutStateMachine.reduce(reviewPulsa, CheckoutEvent.OrderCreated(qrisOrder)))

        val pulsaConfirm = CheckoutStateMachine.reduce(reviewPulsa, CheckoutEvent.ProceedFromReview)
        assertTrue(pulsaConfirm is CheckoutUiState.PulsaFinalConfirm)
        assertEquals(pulsaConfirm, CheckoutStateMachine.reduce(pulsaConfirm, CheckoutEvent.ProceedFromReview))
    }

    private fun sampleSim(
        pulsaIdr: Long,
        radioState: SimRadioState,
        mainGb: Double = 5.0,
    ): SimAccount = SimAccount(
        id = "sim-tsel",
        operator = Operator.TELKOMSEL,
        roleLabel = "Primary",
        msisdn = "6281234564821",
        maskedMsisdn = "0812 •••• 4821",
        radioState = radioState,
        radioBadge = radioBadgeFor(radioState),
        buckets = QuotaBuckets(mainGb = mainGb),
        quotaExpiryDays = 10,
        simMasaAktifLabel = "2027-01-15",
        dailyBurnGb = 0.8,
        cycleProgressFraction = 0.5f,
        pulsaIdr = pulsaIdr,
        pulsaSafeLocked = true,
        tokenDaysRemaining = 12,
        lastSyncedLabel = "Just now",
        authProtocolNote = "CIAM OTP · TDW AES-128-OFB",
    )
}
