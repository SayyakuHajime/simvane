# KuotaDeck — HCI, Cognitive Psychology, Design Systems & Competitor Research

> Evidence-grounded design foundation combining **Wicklux's tactile Compose architecture** with **primary-source HCI/psychology principles** and a **feature teardown of Indonesian carrier + global multi-eSIM/fintech apps**.
> Verified & compiled: **2026-12-23**.

---

## 1. HCI, Psychology & Visual Perception Rules (Primary Sources)

| Pillar | Primary Source | Concrete Rule for KuotaDeck |
| :--- | :--- | :--- |
| **Perceptual Accuracy** | Cleveland & McGill (1984), *JASA* ([doi:10.1080/01621459.1984.10478080](https://doi.org/10.1080/01621459.1984.10478080)); Tufte (1983) | Use **aligned horizontal stacked bars on one shared `deckMaxGb` scale** across all SIM cards (rank #1 accuracy). Ban radial/donut gauges (rank #4–#5) and rotated corner watermarks. Pair with `tabular-nums` (`tnum`) everywhere. |
| **Thumb-Zone & Motor Control** | Fitts (1954); Hoober (2013, UXmatters — 49% one-handed); Android Accessibility / WCAG 2.2 SC 2.5.8 | Place primary navigation (`GlassTabs`) and money actions (`WickBottomSheet`) in the bottom thumb zone. Enforce **`48dp × 48dp` minimum touch targets** on all interactive controls (`minimumInteractiveComponentSize()`). |
| **Cognitive Load & Choice Overload** | Hick (1952) / Hyman (1953); Iyengar & Lepper (2000); Sweller (1988); Cowan (2001 — ~4 chunks) | Reject carrier apps' 50-offer carousels. Lead with **1 plain-language Cross-SIM Verdict** and **Top 3 ranked promos**. Cap resting SIM cards to **≤ 4 chunks**, collapsed by default; reveal MSISDN, drain order, and dual validity on expand. |
| **Behavioral Friction & Anchoring** | Kahneman (2011) System 1/2; Kahneman & Tversky (1979) Prospect Theory; Tversky & Kahneman (1974) Anchoring | **Zero friction** for read/compare; **deliberate System 2 friction** for irreversible spend/overwrite (`Overwrites X GB` amber callout + explicit checkbox gate + separate Pulsa confirmation + zero auto-retry). Break carrier `"20 GB!"` anchors by leading with **`15.0 GB usable` & `Rp/effective GB`**. |
| **Perceived Performance** | Doherty & Thadani (1982, <400 ms); Nielsen (1993, 0.1s/1s/10s); RFC 5861 Stale-While-Revalidate | Render Room-cached SIM balances instantaneously on launch with `Synced Xm ago` and silent background refresh (never blocking spinners). Show per-SIM cache age on `eSIM OFF` cards (`Cached 6h ago · radio OFF`). |
| **Accessibility (WCAG 2.2)** | W3C WCAG 2.2 SC 1.4.1, 1.4.3, 1.4.4, 1.4.11, 2.3.3 | Text `≥ 4.5:1`, UI/bar segments `≥ 3.0:1` in both Dark Sky & Light Sky. Never color-only: encode `eSIM OFF` with **dashed border + radio-off icon + explicit text badge**. Hard typography floor `11sp`. Respect reduced motion (`Calm` spring mode) + **Solid Glass Dock** high-contrast toggle. |
| **Design Token Architecture** | W3C DTCG; Material 3 3-Tier Tokens + Wicklux `WickTheme.kt` / `WickMotion.kt` | Strict 3-tier tokens in `Tokens.kt` (**Primitive → Semantic `WickColors` → Component**), `4dp/8dp` spatial grid, 5 type roles max, and asymmetric spring physics (presses rebound; exits & color settles critically damped `dampingRatio = 1f`). |

---

## 2. Competitor Feature Teardown & Cherry-Pick Matrix

### Apps Audited
- **Indonesian Carriers:** MyTelkomsel (Standard & Basic), by.U, myIM3, myXL, AXISnet, bima+ (Tri)
- **Global Multi-eSIM, Data & FinTech Benchmarks:** Airalo, Saily, Roamless, GlassWire / My Data Manager / Data Counter Widget, Wise, Monzo, Bank Jago

### Master Cherry-Pick Decisions

| Tier | Cherry-Picked Feature | Inspired By | How KuotaDeck Implements It |
| :--- | :--- | :--- | :--- |
| **Tier 1 (MVP)** | **Burn-Rate Runway + Ideal-Pace Tick** | My Data Manager / Data Counter Widget | Horizontal shared-scale bar + vertical ideal-pace tick + `0.8 GB/day · ~4d left` (amber only when runway < calendar expiry). |
| **Tier 1 (MVP)** | **Wise-Style True `Rp/GB` Comparator + Truth Strip** | Wise + MyTelkomsel/myIM3 CVM | Leads with usable GB & `Rp/GB`, savings delta vs. regular, and a 3-chip truth strip (`National/Local` · `Stacks/Overwrites` · `FUP`). |
| **Tier 1 (MVP)** | **Drain Order + Dual Validity (Quota vs. SIM *Masa Aktif*)** | Fixing myIM3 & bima+ top pain points | Expanded SIM drawer shows numbered consumption priority (`1. Main → 2. Local → 3. App`) and side-by-side **Quota Expiry** vs. **SIM Masa Aktif**. |
| **Tier 1 (MVP)** | **SIM Role Tag + Airalo Lifecycle States + Guided eSIM Switch** | Bank Jago Pockets + Airalo | Role label (`Main Data`, `Backup`, `OTP Vault`), explicit `ACTIVE DATA` / `STANDBY eSIM` / `eSIM OFF` badges, and a compact 3-step Android SIM-Settings deep-link sheet. |
| **Tier 1 (MVP)** | **1-Tap "Buy Again" Shortcut** | myXL / AXISnet (*Beli Lagi*) | Compact repeat-last pill in Promos so routine monthly top-ups take 2 taps (`Repeat → Confirm QRIS`). |
| **Tier 1 (MVP)** | **3-Stage Provisioning State Machine** | Wise + fixing bima+ silent desync | `QRIS Generated (14:58)` → `Verifying with Carrier…` → `Confirmed (+X GB active)` with explicit manual re-check on timeout (never auto-retry). |
| **Tier 1 (MVP)** | **Threshold Alerts (75%/90% Quota + T-3d Token Expiry)** | Airalo / Saily | Actionable non-blocking banner before connectivity drops or OTP sessions expire. |
| **Tier 2 (V1.1)** | **Wicklux-Style Resizable Android Widget (`2×1`–`4×2`) + Quick Settings Tile** | Wicklux + AXISnet / Data Counter Widget | Glanceable multi-SIM quota + runway with explicit sync timestamp directly on home screen. |
| **Tier 2 (V1.1)** | **Pulsa-Safe Status Indicator** | AXISnet *Lock Button* | Tracks/surfaces whether carrier *jaga pulsa* is active beside pulsa balance (preventing *pulsa terpotong*). |
| **Tier 2 (V1.1)** | **90-Day Spend & CVM Arbitrage Savings Log** | Bank Jago Spend Analysis + Wise | Lightweight local receipt history validating real cross-SIM savings. |
| **Banned (Never)** | **Super-App Bloat** | MyTelkomsel / bima+ / Saily anti-patterns | Zero video/music streaming, games, *pinjol*/paylater, marketplaces, step trackers, loyalty-point casinos, VPNs, or launch popups. |

---

## 3. Wicklux Foundation Adaptations (Kept vs. Refined)
- **Kept verbatim:** Dark Sky (`#0B0E17` / `#131826`) & Light Sky (`#EDF1F8` / `#FAFBFD`) tokens, `BentoTone` semantic surfaces, inverted `PrimaryActionPill`, floating `GlassTabs` capsule dock + **Solid Glass Dock** mode, `WickMotion` (`Calm` / `Bouncy` / `Jelly`) asymmetric springs, `WickHaptics` (`TAP` / `TICK` / `TOGGLE` / `CONFIRM`), `28dp` `WickBottomSheet`, and subtle `SkyBackground` geometric arcs.
- **Refined for KuotaDeck:** Zero corner decorative watermarks; solid vs. dashed SIM card edges for active radio vs. eSIM OFF; bottom scrim clearance above floating dock; `48dp` minimum hit targets; strict WCAG 1.4.11 bar contrast (`≥ 3:1`) and `11sp` typography floor.
