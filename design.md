# Simvane — Locked Design System (`design.md`)

> **Brand Name:** **Simvane** (`dev.simvane.app`)
> **Status:** LIVE-VERIFIED ON DEVICE & AUDITED (`2026-12-23`) — Single source of truth for `:androidApp` Jetpack Compose UI (`Tokens.kt`, primitives, icons, and screens).
> **Visual Identity:** **Industrial Copper** (`Carbon` dark `#101113` / `Ceramic` light `#E7E9EC` + Signal Copper `#F25C19` / `#C93F04`) with **Physical Chamfered SIM Cards**, **Material 3 Expressive Icon-Only Navigation**, and **Unified Sheet (`Promos` & `Feel`)**.
> **Privacy Rule:** Public copy, preview fixtures, and design docs strictly censor real carrier trademarks and city names (`Line Red` / `Line Blue` / `Line Amber`, `"Local area"`).

---

## 1. Visual Direction & Hard Anti-Pattern Bans

### Core Philosophy
Machined hardware RF instrument utility on Android — zero WickLux blue-slate monochrome, zero Claude warm beige/terracotta, zero carrier super-app bloat. Combines cool carbon/ceramic surfaces, Dieter Rams Signal Copper primary actions, physical nano-SIM silhouettes with non-overlapping ISO-7816 contact chip plates, flush hairline-ruled spec strips, and native Material 3 icon navigation.

### Permanent Hard Bans (Never Emit in Compose or HTML)
1. **No full-width pastel-tinted rounded box stacks** or warm beige/brown-charcoal AI dashboard palettes.
2. **No left vertical accent stripes** (`2–6dp` colored left border on cards or verdict rows).
3. **No text-obscuring background watermarks or overlapping contact-pad lines** behind numbers or bars.
4. **No AI gradients, aurora blobs, colored glow shadows, or pure `#000000`/`#FFFFFF` surfaces or scrims.**
5. **No card-in-card nesting** (use flush hairline-ruled strips and recessed dividers instead of nested rounded tiles).
6. **No carrier super-app bloat:** zero streaming, games, paylater/loans, marketplaces, loyalty-point casinos, VPNs, or launch popups.
7. **No carrier brand leakage** in public preview fixtures, UI strings, or public documentation.
8. **No `deslop-ui` violations:** zero middle-dot (`·`) text separator chains, zero all-caps eyebrow/section headers, monospace reserved strictly for literal machine text (order IDs, masked numbers, QR payloads, slot/scale ticks), exception-only badges, and zero over-explaining sublabels.

---

## 2. Screen-by-Screen Layout Architecture

### Screen 1 — `Deck` (Uniform Equal-Height Physical SIM Cards)
- **Top Bar:** Bespoke `SimvaneLogoMark` (`34dp`, matching the adaptive launcher icon: carbon squircle, chamfered nano-SIM, etched gold ISO-7816 contact pads, Signal Copper + ivory compass vane, Rollover Mint pivot) + freshness line + `24sp ExtraBold` `Simvane` title (`heading()`) + `48dp` `GlassCircleButton` manual sync trigger.
- **Cross-SIM Telemetry Strip:** Flush hairline-ruled 2-column summary (`Total N lines` | `Rollover pool` or `Total pulsa`) — zero nested boxes.
- **Uniform Equal-Height Physical SIM Cards (`14dp` corners + smooth-filleted `28dp` bottom-left 45° chamfer):**
  - Every SIM card renders at **identical vertical height** (`44dp` header strip, `62dp` hero row, calibrated `SharedQuotaBar` with exact `0 / 33% / 67% / 100%` Canvas tick ruler, single-line `QuotaBreakdownRow`, and flush hairline-ruled 3-column spec footer `Expiry | Pulsa | Points/Pulsa-Safe` with `32dp` left chamfer clearance).
  - **Dedicated Non-Overlapping Chip Plate (`SimContactChipPlate`):** Seated in the right hero zone opposite the bottom-left chamfer (`Gold chip`, `Titanium`, `Copper PCB`, or `Clean` — dashed outline when `eSIM off`).
  - **Active Rollover Highlighter:** Triggered only on observed rollover drain (`remainingGb < totalGb`), depleted main quota (`mainGb <= 0.05`), or active IM3 rollover-first drain without explicit untouched rollover totals — lights the chamfered rim in Rollover Mint (`barRollover`), shows a compact `Rollover` pill in the `44dp` header, draws an active top rail over the Rollover bar segment, and highlights the Rollover breakdown tag.
  - **Tap → Modal (`SecondarySimDetailSheet`):** Tapping any SIM card opens its detail modal directly (never stretches the physical card inline): per-package `remaining / total GB` bars (`0%` empty when depleted), Calls & SMS formatted with thousands grouping, straight-line square-mark Usage Trend chart, **Card finish & motif customizer** (6 WCAG-verified finishes × 4 chip motifs, `48dp` touch targets in `FlowRow`), 1-tap **Link again** recovery for expired sessions, and **See Promos**.
- **Borderless Bottom Verdict Strip:** `1dp` top hairline, `Best usable GB today`, and Signal Copper `Compare promos` pill. `124dp` bottom scroll clearance above the floating M3 navbar.

### Screen 2 — `Promos` (Unified Sheet with Progressive Disclosure)
- **Controls:** Clean `Promos` header + `Buy X GB` quick-repeat pill, search bar, primary category chip rail (`All`, `Rollover`, `5G`, `Stacks`, `30d`, `Short` + dynamically shown `Local`, `App & Video`, `Night`, `Calls & SMS`, `Roaming`), and compact secondary line/local row (live mode shows only active/linked operators + inline `Local 50%` toggle chip; selected operator chips use high-contrast `actionInk` dots).
- **Unified Offer Sheet (`10dp` radius, inset `16dp` hairlines, deduplicated offers):**
  - **Resting 2-level hierarchy:** Hero `Usable GB` + `Rp/effective GB` + `Best` (row #1) over `OperatorDot` + `offer.title` + `Xd` + exception-only Rollover swatch/warning icon + chevron; right-aligned `Rp X` Buy pill.
  - **Inline Detail Dropdown:** Tapping any row body expands its `surfaceAlt` breakdown in place (quota split, operator, categories, stacking rule, zone, FUP, `plainReason`, regular price savings, and masked MSISDN) while keeping neighboring offers visible for comparison.

### Screen 3 — `Feel & Settings` (Unified Sheet)
- Single grouped sheet with tonal copper-bordered segmented controls (reserving full solid Signal Copper for primary action CTAs):
  - **Button & dock motion:** `Calm` / `Bouncy` / `Jelly`.
  - **Theme:** `Carbon` / `Ceramic` / `System`.
  - **High-contrast dock:** Elevates and switches M3 navbar indicator to solid `actionBg`.
  - **Haptic feedback:** Toggle + animated 2×2 detent test pills (`Tap`, `Tick`, `Toggle`, `Confirm`).
  - **Connected lines:** Live status, `Unlink`, and `Link another line` (`124dp` bottom scroll clearance).

### Navigation & Modal Sheets
- **Material 3 Expressive Icon-Only Floating Navigation Bar (`GlassTabs.kt`):** Compact centered `64dp` `CircleShape` `Surface` (`216–252dp` wide, M3 tonal + shadow elevation, native `ripple`, zero visual text labels, full TalkBack `contentDescription` + `testTag = "tab_${item.id}"`), sliding `52–68dp × 40dp` M3 active-icon pill indicator (`navIndicatorBg` / `navIndicatorInk`), horizontal drag + flick support, and `22dp` crisp Canvas icons.
- **`SimvaneBottomSheet` (`24dp` top radius, tinted scrim, `testTagsAsResourceId = true`):** Hosts `SecondarySimDetailSheet`, `EsimSwitchGuideSheet`, `LinkLineSheet`, and the 7-state `CheckoutSheet` (`Review` → `CreatingOrder` → `PulsaFinalConfirm` | `QrAwaitingPayment` → `VerifyingCarrier` → `Activated` | `FailedOrExpired` with non-retrying `ManualStatusCheck`).

---

## 3. 3-Tier Design Tokens (`Tokens.kt` — WCAG 2.2 AA & 1.4.11 Verified)

| Semantic Token | Carbon (Dark) | Ceramic (Light) | Verified Contrast |
| :--- | :--- | :--- | :--- |
| `ground` | `#101113` | `#E7E9EC` | Canvas (zero `#000000`/`#FFFFFF`) |
| `surface` / `surfaceAlt` | `#181A1D` / `#22252A` | `#F7F8FA` / `#DCE0E6` | Cards, sheets, disclosure |
| `ink` / `inkSoft` / `inkMuted` | `#F2F4F7` / `#C2C8D0` / `#8E97A4` | `#121519` / `#363D47` / `#505966` | **≥ 5.0:1** AA across all 6 finishes |
| `actionBg` / `actionInk` | `#F25C19` / `#101113` | `#C93F04` / `#F7F8FA` | **5.69:1** (Dark) / **4.71:1** (Light) |
| `navIndicatorBg` / `navIndicatorInk` | `0x33F25C19` / `#FF7A3D` | `0x24C93F04` / `#992D00` | **4.95:1** (Dark) / **5.20:1** (Light) |
| `accentInk` | `#FF7A3D` | `#A63000` | **≥ 5.21:1** on all surfaces |
| `barMain` / `barRollover` / `barFiveG` | `#F2F4F7` / `#18C996` / `#2DB7F5` | `#121519` / `#046C4E` / `#025E91` | **≥ 5.26:1** on `surfaceAlt` |
| `barLocal` / `barNight` / `barApp` | `#F25C19` / `#A78BFA` / `#7B8494` | `#C93F04` / `#6D28D9` / `#5E6775` | Separated by `2dp` knockout gaps |
| `line` / `lineStrong` | `0x1FF2F4F7` / `0x5CF2F4F7` | `0x21121519` / `0x7A121519` | `lineStrong` **≥ 3.17:1** UI (1.4.11) |
| **Per-SIM Finishes (`SimCardFinish`)** | `Carbon`, `Copper`, `Saffron`, `Crimson`, `Pine`, `Cobalt` | Harmonized daylight anodized tones | All `>= 5.0:1` AA text contrast |
