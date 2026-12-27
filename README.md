# Simvane

A personal Android app for tracking quota across multiple SIMs and eSIMs, comparing personalized carrier promos by usable Rp/GB, and checking out via QRIS or balance.

## Why I made Simvane

Managing more than one SIM or eSIM shouldn't mean opening three heavy carrier apps just to figure out which line has a decent promo today.

Each carrier app is built to keep you inside its own ecosystem—crowded with streaming tabs, games, popups, and headline offers like "20 GB" where half the quota is city-locked or app-only. None of them will tell you when your backup eSIM actually has a cheaper usable Rp/GB rate than your main SIM, or remind you before an inactive eSIM's login token expires.

Simvane puts all of my lines on one quiet screen, scores personal offers by actual usable quota, and lets me check out via QRIS or account balance with a clear confirmation step before anything gets charged or overwritten.

## What it does

- **Multi-SIM & eSIM Deck:** View remaining data, burn-rate runway, quota expiry, SIM active validity, and balance across active physical SIMs and switched-off eSIMs (while their session tokens remain valid).
- **Normalized Promo Ranker:** Compares personal CVM offers across connected lines by effective Rp/GB after weighting local, app-only, night, and FUP buckets—with a quick toggle for whether city-local quota counts right now.
- **Gated Checkout:** Supports QRIS and balance payment with explicit overwrite warnings, a separate confirmation step for irreversible balance deductions, and no automatic retries on order creation.
- **Session & eSIM Hygiene:** Tracks token expiry per line and links directly to Android SIM settings when an inactive eSIM needs to be toggled on briefly for OTP renewal.

## Scope & caveats

Simvane is built for **personal use** (sideloaded APK). Personalized promo catalogs rely on private mobile carrier protocols that can change without notice. All tokens and session state stay strictly on-device (`android:allowBackup="false"`).

## Architecture

Kotlin Multiplatform core (`:core:scoring`, `:core:telco`) with a native Jetpack Compose Android client (`:androidApp`):

```text
core/
├── scoring/    # Quota normalizer, cross-SIM ranker, burn-rate calculator (KMP)
└── telco/      # Prefix router, crypto signers, session vault, checkout state machine, pluggable carrier drivers (KMP)
androidApp/     # Jetpack Compose UI (Split Grid Deck + Unified Sheet Promos, Dark/Light Sky)
design.md       # Locked 3-tier design tokens, layout rules, and accessibility contract
```

## Build & test

Requires **JDK 17** and **Android SDK (API 36)**. Copy `local.properties.example` to `local.properties` (gitignored) and set `sdk.dir` (plus optional carrier client parameters for live-mode sync):

```bash
# Run KMP core & Android unit tests (set JAVA_HOME to JDK 17 if your default JDK is newer)
./gradlew :core:scoring:jvmTest :core:telco:jvmTest :androidApp:testDebugUnitTest

# Build debug APK
./gradlew :androidApp:assembleDebug
```

Output: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`
