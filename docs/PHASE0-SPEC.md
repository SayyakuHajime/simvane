# KuotaDeck — Phase 0 Verified Specification & Project Context

> Working project for a personal, all-in-one Indonesian telco client (quota dashboard, cross-SIM CVM promo ranker, and gated QRIS/*pulsa* checkout).
> Everything below was verified live on **2026-12-23** before writing application code.

---

## 1. Locked Product & Orchestration Decisions

1. **Product Class:** Personal Own-Account Client (replaces carrier apps for your own SIMs/eSIMs; strictly personal/sideloaded APK, no Play Store distribution).
2. **Device Topology:** 2 active radios at once (2 physical SIM slots + multiple toggleable eSIM profiles). SIM is only needed for SMS OTP (never API calls), so inactive eSIMs remain queryable until token expiry.
3. **Wave 1 Operators (LOCKED):** **Telkomsel (primary)** + **by.U (backup)** + **Indosat/IM3 (Wave 1)**.
4. **MVP Feature Scope:**
   - Multi-number **Card Dashboard** (all SIMs/eSIMs visible at once, not an account switcher)
   - **Session & eSIM Expiry Manager** (Android SMS User Consent API + SIM Settings deep link)
   - **Normalized Promo Scorer** (effective GB after local/app/night/FUP weights + plain-language explanations)
   - **Gated QRIS & *Pulsa* Checkout** (explicit confirmation before any charge; no auto-retries on purchase creation)
5. **Tech Stack (Option A):** **Kotlin Multiplatform (KMP) + Compose Multiplatform**, Android-first:
   - Native Jetpack Compose on Android; Compose Multiplatform ready for iOS/Desktop later.
   - Pure KMP `:core:telco` and `:core:scoring` (`commonMain` + `jvmMain` now, `iosMain` later) consumed by `:androidApp`.
6. **UI/UX Gate (PASSED & LOCKED):** Locked **`B Deck + D Promos`** on the Wicklux Dual-Sky tactile foundation in [design.md](../design.md) (backed by [DESIGN-RESEARCH.md](DESIGN-RESEARCH.md)). No full-width pastel box stacks, no left accent stripes, no AI gradients.
7. **Orchestration Setup:**
   - **Orchestrator:** Gemini Neon (High) (`antigravity_3` / `gemini-4-neon`, `thought_level: high`)
   - **Workers:** Gemini Neon (Medium) (`antigravity_3` / `gemini-4-neon`, `thought_level: medium`) and **V4.1 Flash 1214 (Nous)** (`opencode` / `nous/deepseek/deepseek-v4.1-flash-1214`, only when needed).

---

## 2. Verified Operator Protocols (Pre-OTP Research)

### A. Telkomsel (Primary) — Reference: `0xtbug/telbot` (`main` @ `eff733f`)
- **Live Hosts (TLS verified 2026-12-23):**
  - Data API: `https://tdw.telkomsel.com` *(note: `api.telkomsel.com` failed TLS SAN verification and is NOT used)*
  - CIAM / OTP / OAuth: `https://ciam.telkomsel.com` (`/iam/v1/...`)
  - Origin/Referer/Redirect: `https://my.telkomsel.com` (`https://my.telkomsel.com/web/callback`)
- **Auth Flow:**
  1. `POST /iam/v1/realms/tsel/authenticate?authIndexType=service&authIndexValue=phoneLogin` (`Am-Phonenumber: +62...`, `Am-Clientid: e7126474617aa39eb9e484233c9b0649`, `Am-Send: otp`) → `authId` + `amlbcookie`.
  2. Verify OTP on same endpoint with `PasswordCallback` (`IDToken1`) + `ConfirmationCallback` (`IDToken2 = 0`) → `tokenId` + `iPlanetDirectoryPro`.
  3. `GET /iam/v1/oauth2/realms/tsel/authorize?...` (`followRedirects = false`) → extract `code` from `Location`.
  4. `POST /iam/v1/oauth2/realms/tsel/access_token?...` (params in query string, empty body) → `access_token`, `id_token`.
- **Crypto & Headers (simpler than expected — no RSA, plaintext JSON bodies):**
  - Auth headers encrypt `{"accessToken":"...","timestamp":"..."}` and `{"timestamp":"...","token":"<id_token>"}` via **AES-128-OFB** (OpenSSL `EVP_BytesToKey` MD5, configured `simvane.telkomsel.aesPassword`, no salt) → Base64.
  - Note wire-level double-`Bearer` quirk (`Bearer Bearer <base64>`) in `telbot` — verify on first live test before altering.
  - No refresh token: `401` triggers single-flight OTP re-login with cooldown.
- **Endpoints (`https://tdw.telkomsel.com`, success envelope `status == "00000"`):**
  - Profile/Balance: `GET /api/attributes/getprofile`, `GET /api/subscriber/loyalty-info`, `GET /api/subscriber/profile-balance`
  - Quota: `POST /api/subscriber/v5/bonuses` (`{"isPrepaid":true,"location":"","roaming":false}`)
  - Offers: `POST /api/offers/recommended/v2` (`fetchSpecialAreaPackage: true`), `GET /api/paket-details/v2/{offerID}`
  - Checkout: `POST /api/payment/fulfillment/v2` (`paymentMethod`: `"qris"` or `"AIRTIME"`) → returns `orderid` + `qrURL` directly (no Midtrans SDK needed).
  - Status poll: `POST /api/payment/status` (`paid` / `expired` / `cancelled`).
- **Porting Guardrails:**
  - `telbot` uses `httpcloak` (`chrome-145` TLS fingerprint) against `tdw.telkomsel.com` — keep `HttpTransport` behind an interface and test OkHttp early.
  - **Never auto-retry `POST /api/payment/fulfillment/v2`** (prevents double charges).
  - Use tolerant JSON parsing (`ignoreUnknownKeys = true`, tolerate string/number variance).

### B. by.U (Backup) — Reference: `Najihh/EnQuota/src/providers/byu.ts`
- **Live Host (verified `HTTP/2 200` on `/v1/utility/configuration` 2026-12-23):**
  - Base URL: `https://pidaw-app.cx.byu.id` (Circles.Life CXOS; `Origin: https://pidaw-webfront.cx.byu.id`)
- **Auth & UX:**
  - `EnQuota` has no raw OTP endpoint — it authenticates via a web-session `rubyToken` JWT sent in `x-auth`, `Authorization: Bearer`, and `Cookie`.
  - **Android UX plan:** In-app Android **WebView login** to `byu.id` to capture `rubyToken` cleanly without manual copy-paste.
- **Crypto:**
  - `GET /v1/utility/configuration` → strip whitespace → Base64 decode → `iv = bytes[0..<16]`, `ciphertext = bytes[16..]` → **AES-256-CBC** (PKCS#7) with 32-byte UTF-8 key (`simvane.byu.configAesKey` in `local.properties`) → `hmacSecretKey`.
  - `X-Signature = lowercaseHex(HMAC-SHA256(hmacSecretKey, exactCompactJsonBody))` on `POST /v3/orders`.
- **Endpoints:**
  - Verify/Profile: `GET /v2/service-account/details`, `GET /v1/loyalty/member-details/{customerId}`
  - Quota: `GET /v2/account/usage?accountNumber={billingAccountId}`
  - Catalog: `GET /v1/items/grouped?productCategory=prepaid`
  - Buy/Top-up: `POST /v3/orders` (`plan_id` + `payment_method`) → returns `orderId`, `qrString` / `qrCode`, `paymentUrl`, `totalAmount`.

### C. Indosat myIM3 (Optional Wave 1/2) — Reference: `Najihh/EnQuota/src/providers/indosat.ts`
- **Gateway:** `https://myim3api1.ioh.co.id/api/v2` (verified reachable HTTP/2).
- **Crypto:** Salted SHA-512 (`x-imi-oauth`, `X-IMI-HASH` using odd-index characters of token/`uid`) + F5 WAF cookies.
- **Endpoints:** `/token/guest`, `/otp/send/v1`, `/otp/validate/v1`, `/dashboard/get/v4`, `/personalization/packs` (CVM "Hanya Untukmu"), `/packages/activate`, `/payment/payment` (QRIS via Ottocash).

---

## 3. Verified Local KMP + Android Build Environment

| Component | Verified Local Value / Version | Notes |
| :--- | :--- | :--- |
| **JDK (`JAVA_HOME`)** | Temurin JDK 17 | Temurin `17.0.21.1+2` (required for AGP) |
| **Android SDK (`sdk.dir`)** | Local Android SDK (`local.properties`) | Platforms `android-28..37.1`, build-tools `34.0.0..37.0.0` |
| **Gradle Wrapper** | `9.4.1-bin` | Cached in `~/.gradle/wrapper/dists` |
| **AGP** | `9.2.1` (or `9.3.1`), `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26` | Cached |
| **Kotlin + KSP + Serialization** | Kotlin `2.2.10`, KSP `2.2.10-2.0.2`, `kotlinx-serialization-json:1.9.0`, `coroutines:1.10.2` | Cached |
| **Android Compose UI** | `androidx.compose:compose-bom:2026.06.01`, `navigation-compose:2.9.4` | Cached |
| **HTTP & Storage** | `okhttp:4.12.0` behind KMP `HttpTransport` (or Ktor `3.1.3` once online), `room:2.8.3`, `datastore-preferences:1.1.7` | Cached |

### Target Module Layout
```text
kuotadeck/
├── docs/
│   ├── multi-isp-app-plan.pdf   # 3-page executive blueprint
│   ├── multi-isp-app-plan.tex
│   └── PHASE0-SPEC.md           # This file
├── core/
│   ├── telco/                   # Pure KMP (commonMain + jvmMain; iosMain later)
│   └── scoring/                 # Pure KMP quota normalizer & cross-SIM ranker
├── androidApp/                  # Native Jetpack Compose Android app (Phase 1-2)
└── sketches/                    # Disposable HTML UI/UX previews before Compose
```

---

## 4. Immediate Next Step (In New Project Thread)
1. **UI/UX Preview Gate:** Generate 3 genuinely distinct, interactive anti-AI-slop mobile HTML mockups (`sketches/`) and render inline via `html_preview` + `html_render` covering: Multi-SIM Card Dashboard, Cross-SIM Promo Ranker, Session/eSIM Expiry Banner, and QRIS Checkout Sheet.
2. **Lock Design System (`design.md` / `Tokens.kt`)** from the user's chosen variant.
3. **Phase 1 Core Spike:** Scaffold Gradle + `:core:telco` + `:core:scoring` + `:androidApp`, implement `by.U` + `Telkomsel` drivers with unit tests & user-approved live verification.
