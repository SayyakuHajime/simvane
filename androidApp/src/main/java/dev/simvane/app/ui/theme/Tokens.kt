package dev.simvane.app.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.simvane.core.telco.Operator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Tier 1 — Primitives (`SimvanePalette`) calibrated for Industrial Copper (Cool Carbon / Raw Ceramic).
 * WCAG 2.2 AA (>= 4.5:1 text) & 1.4.11 (>= 3.0:1 UI); zero pure black/white, zero warm beige/terracotta.
 */
object SimvanePalette {
    val LogoBase = Color(0xFF141619)
    val LogoRim = Color(0x4DF25C19)
    val LogoHousing = Color(0xFF22262C)
    val LogoEdge = Color(0x47F2F4F7)
    val LogoPad = Color(0x1CF0C46B)
    val LogoEtch = Color(0x4AF0C46B)
    val GoldDark = listOf(Color(0x4AF6D88C), Color(0x2ED9A644), Color(0x3DF0C46B))
    val GoldLight = listOf(Color(0x70F3D587), Color(0x52D19A36), Color(0x66E7BE62))
    val TitaniumDark = listOf(Color(0x3DE2E8F0), Color(0x2294A3B8), Color(0x35CBD5E1))
    val TitaniumLight = listOf(Color(0x66CBD5E1), Color(0x4794A3B8), Color(0x59E2E8F0))
    val CopperDark = listOf(Color(0x47F28B50), Color(0x29C94F18), Color(0x3BE87236))
    val CopperLight = listOf(Color(0x66F29A63), Color(0x47C94F18), Color(0x59E0743A))
    val GoldEtchDark = Color(0x75F5D487)
    val GoldEtchLight = Color(0x8A7A5310)
    val TitaniumEtchDark = Color(0x70CBD5E1)
    val TitaniumEtchLight = Color(0x85475569)
    val CopperEtchDark = Color(0x80F2783C)
    val CopperEtchLight = Color(0x8C9A3408)
    // Dark Carbon (Industrial Copper)
    val DarkGround = Color(0xFF101113)
    val DarkSurface = Color(0xFF181A1D)
    val DarkSurfaceAlt = Color(0xFF22252A)
    val DarkSheetBg = Color(0xFF15171A)
    val DarkLine = Color(0x1FF2F4F7)
    val DarkLineStrong = Color(0x5CF2F4F7)
    val DarkInk = Color(0xFFF2F4F7)
    val DarkInkSoft = Color(0xFFC2C8D0)
    val DarkInkMuted = Color(0xFF8E97A4)
    val DarkActionBg = Color(0xFFF25C19)
    val DarkActionInk = Color(0xFF101113)
    val DarkNavIndicatorBg = Color(0x33F25C19)
    val DarkNavIndicatorInk = Color(0xFFFF7A3D)
    val DarkBarMain = Color(0xFFF2F4F7)
    val DarkBarRollover = Color(0xFF18C996)
    val DarkBarFiveG = Color(0xFF2DB7F5)
    val DarkBarLocal = Color(0xFFF25C19)
    val DarkBarNight = Color(0xFFA78BFA)
    val DarkBarApp = Color(0xFF7B8494)
    val DarkTrack = Color(0xFF272B32)
    val DarkPaceTick = Color(0xFF2DB7F5)
    val DarkWarnInk = Color(0xFFFBBF24)
    val DarkAccentInk = Color(0xFFFF7A3D)
    val DarkOkInk = Color(0xFF22D3A0)
    val DarkOpRed = Color(0xFFFF5E57)
    val DarkOpBlue = Color(0xFF2DB7F5)
    val DarkOpAmber = Color(0xFFF7B731)
    val DarkChipStroke = Color(0x1CF0C46B)
    val DarkChipFill = Color(0x08F0C46B)
    val DarkGlassBar = Color(0xF01C1F24)
    val DarkGlassBorder = Color(0x2BF2F4F7)
    val DarkScrim = Color(0x99101113)

    // Light Ceramic (Industrial Copper)
    val LightGround = Color(0xFFE7E9EC)
    val LightSurface = Color(0xFFF7F8FA)
    val LightSurfaceAlt = Color(0xFFDCE0E6)
    val LightSheetBg = Color(0xFFF4F6F9)
    val LightLine = Color(0x21121519)
    val LightLineStrong = Color(0x7A121519)
    val LightInk = Color(0xFF121519)
    val LightInkSoft = Color(0xFF363D47)
    val LightInkMuted = Color(0xFF505966)
    val LightActionBg = Color(0xFFC93F04)
    val LightActionInk = Color(0xFFF7F8FA)
    val LightNavIndicatorBg = Color(0x24C93F04)
    val LightNavIndicatorInk = Color(0xFF992D00)
    val LightBarMain = Color(0xFF121519)
    val LightBarRollover = Color(0xFF046C4E)
    val LightBarFiveG = Color(0xFF025E91)
    val LightBarLocal = Color(0xFFC93F04)
    val LightBarNight = Color(0xFF6D28D9)
    val LightBarApp = Color(0xFF5E6775)
    val LightTrack = Color(0xFFCFD5DE)
    val LightPaceTick = Color(0xFF0369A1)
    val LightWarnInk = Color(0xFF92400E)
    val LightAccentInk = Color(0xFFA63000)
    val LightOkInk = Color(0xFF046C4E)
    val LightOpRed = Color(0xFFC81E1E)
    val LightOpBlue = Color(0xFF0275B8)
    val LightOpAmber = Color(0xFFB45309)
    val LightChipStroke = Color(0x249A6A16)
    val LightChipFill = Color(0x0ED9A742)
    val LightGlassBar = Color(0xF2F7F8FA)
    val LightGlassBorder = Color(0x2E121519)
    val LightScrim = Color(0x66121519)

    // Spatial constants (strict 4dp/8dp grid)
    val Space4 = 4.dp
    val Space8 = 8.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val Space20 = 20.dp
    val Space24 = 24.dp
    val Space28 = 28.dp

    val ContainerRadius = 10.dp
    val SimChamferCut = 14.dp
    val SheetTopRadius = 24.dp
}

enum class SkyThemeMode(val label: String) {
    DARK("Carbon"),
    LIGHT("Ceramic"),
    SYSTEM("System"),
}

enum class MotionPreset(val label: String) {
    CALM("Calm"),
    BOUNCY("Bouncy"),
    JELLY("Jelly"),
}

/**
 * Per-SIM hardware card surface finish (all WCAG 2.2 AA/AAA verified in both Carbon and Ceramic).
 */
enum class SimCardFinish(
    val label: String,
    val darkSurface: Color,
    val darkHeader: Color,
    val darkRim: Color,
    val lightSurface: Color,
    val lightHeader: Color,
    val lightRim: Color,
    val swatchDark: Color,
    val swatchLight: Color,
) {
    CARBON(
        label = "Carbon",
        darkSurface = SimvanePalette.DarkSurface,
        darkHeader = SimvanePalette.DarkSurfaceAlt,
        darkRim = Color(0x6BF2F4F7),
        lightSurface = SimvanePalette.LightSurface,
        lightHeader = SimvanePalette.LightSurfaceAlt,
        lightRim = Color(0x52121519),
        swatchDark = Color(0xFF2B2F36),
        swatchLight = Color(0xFFD5DAE2),
    ),
    COPPER(
        label = "Copper",
        darkSurface = Color(0xFF201815),
        darkHeader = Color(0xFF2B201B),
        darkRim = Color(0x8AF25C19),
        lightSurface = Color(0xFFFAF2EC),
        lightHeader = Color(0xFFF0DFD4),
        lightRim = Color(0x78C93F04),
        swatchDark = Color(0xFFF25C19),
        swatchLight = Color(0xFFC93F04),
    ),
    SAFFRON(
        label = "Saffron",
        darkSurface = Color(0xFF201C12),
        darkHeader = Color(0xFF2B2517),
        darkRim = Color(0x8AF7B731),
        lightSurface = Color(0xFFFAF5E6),
        lightHeader = Color(0xFFF0E4C4),
        lightRim = Color(0x78B45309),
        swatchDark = Color(0xFFF7B731),
        swatchLight = Color(0xFFB45309),
    ),
    CRIMSON(
        label = "Crimson",
        darkSurface = Color(0xFF211618),
        darkHeader = Color(0xFF2D1D20),
        darkRim = Color(0x8AFF5E57),
        lightSurface = Color(0xFFFBF1F2),
        lightHeader = Color(0xFFF2DCE0),
        lightRim = Color(0x78C81E1E),
        swatchDark = Color(0xFFFF5E57),
        swatchLight = Color(0xFFC81E1E),
    ),
    PINE(
        label = "Pine",
        darkSurface = Color(0xFF131F1B),
        darkHeader = Color(0xFF1B2C26),
        darkRim = Color(0x8A18C996),
        lightSurface = Color(0xFFEDF7F3),
        lightHeader = Color(0xFFD7ECE3),
        lightRim = Color(0x78046C4E),
        swatchDark = Color(0xFF18C996),
        swatchLight = Color(0xFF046C4E),
    ),
    COBALT(
        label = "Cobalt",
        darkSurface = Color(0xFF141B26),
        darkHeader = Color(0xFF1C2636),
        darkRim = Color(0x8A2DB7F5),
        lightSurface = Color(0xFFEEF4FC),
        lightHeader = Color(0xFFD8E6F7),
        lightRim = Color(0x780275B8),
        swatchDark = Color(0xFF2DB7F5),
        swatchLight = Color(0xFF0275B8),
    );

    fun surface(isDark: Boolean): Color = if (isDark) darkSurface else lightSurface
    fun header(isDark: Boolean): Color = if (isDark) darkHeader else lightHeader
    fun rim(isDark: Boolean): Color = if (isDark) darkRim else lightRim
    fun swatch(isDark: Boolean): Color = if (isDark) swatchDark else swatchLight
}

enum class SimChipMotif(val label: String) {
    GOLD_ISO("Gold chip"),
    TITANIUM("Titanium"),
    COPPER_PCB("Copper PCB"),
    MINIMAL("Clean"),
}

@Immutable
data class SimCardStyle(
    val finish: SimCardFinish = SimCardFinish.CARBON,
    val motif: SimChipMotif = SimChipMotif.GOLD_ISO,
) {
    fun encode(): String = "${finish.name}:${motif.name}"

    companion object {
        fun decode(raw: String?): SimCardStyle {
            if (raw.isNullOrBlank()) return SimCardStyle()
            val parts = raw.split(':')
            val f = runCatching { SimCardFinish.valueOf(parts.getOrNull(0).orEmpty()) }
                .getOrDefault(SimCardFinish.CARBON)
            val m = runCatching { SimChipMotif.valueOf(parts.getOrNull(1).orEmpty()) }
                .getOrDefault(SimChipMotif.GOLD_ISO)
            return SimCardStyle(finish = f, motif = m)
        }
    }
}

/**
 * Tier 2 — Semantic Tokens (`SimvaneColors`) delivered via `CompositionLocalProvider`.
 */
@Immutable
data class SimvaneColors(
    val isDark: Boolean,
    val ground: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val sheetBg: Color,
    val line: Color,
    val lineStrong: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkMuted: Color,
    val actionBg: Color,
    val actionInk: Color,
    val navIndicatorBg: Color,
    val navIndicatorInk: Color,
    val barMain: Color,
    val barRollover: Color,
    val barFiveG: Color,
    val barLocal: Color,
    val barNight: Color,
    val barApp: Color,
    val track: Color,
    val paceTick: Color,
    val warnInk: Color,
    val accentInk: Color,
    val okInk: Color,
    val opRed: Color,
    val opBlue: Color,
    val opAmber: Color,
    val chipStroke: Color,
    val chipFill: Color,
    val glassBar: Color,
    val glassBorder: Color,
    val scrim: Color,
) {
    fun operatorDot(operator: Operator): Color = when (operator) {
        Operator.TELKOMSEL -> opRed
        Operator.BYU -> opBlue
        Operator.IM3 -> opAmber
    }

    fun quotaColor(category: dev.simvane.core.telco.QuotaCategory): Color = when (category) {
        dev.simvane.core.telco.QuotaCategory.MAIN -> barMain
        dev.simvane.core.telco.QuotaCategory.ROLLOVER -> barRollover
        dev.simvane.core.telco.QuotaCategory.FIVE_G -> barFiveG
        dev.simvane.core.telco.QuotaCategory.LOCAL -> barLocal
        dev.simvane.core.telco.QuotaCategory.NIGHT -> barNight
        dev.simvane.core.telco.QuotaCategory.APP -> barApp
    }
}

val DarkSkyColors = SimvaneColors(
    isDark = true,
    ground = SimvanePalette.DarkGround,
    surface = SimvanePalette.DarkSurface,
    surfaceAlt = SimvanePalette.DarkSurfaceAlt,
    sheetBg = SimvanePalette.DarkSheetBg,
    line = SimvanePalette.DarkLine,
    lineStrong = SimvanePalette.DarkLineStrong,
    ink = SimvanePalette.DarkInk,
    inkSoft = SimvanePalette.DarkInkSoft,
    inkMuted = SimvanePalette.DarkInkMuted,
    actionBg = SimvanePalette.DarkActionBg,
    actionInk = SimvanePalette.DarkActionInk,
    navIndicatorBg = SimvanePalette.DarkNavIndicatorBg,
    navIndicatorInk = SimvanePalette.DarkNavIndicatorInk,
    barMain = SimvanePalette.DarkBarMain,
    barRollover = SimvanePalette.DarkBarRollover,
    barFiveG = SimvanePalette.DarkBarFiveG,
    barLocal = SimvanePalette.DarkBarLocal,
    barNight = SimvanePalette.DarkBarNight,
    barApp = SimvanePalette.DarkBarApp,
    track = SimvanePalette.DarkTrack,
    paceTick = SimvanePalette.DarkPaceTick,
    warnInk = SimvanePalette.DarkWarnInk,
    accentInk = SimvanePalette.DarkAccentInk,
    okInk = SimvanePalette.DarkOkInk,
    opRed = SimvanePalette.DarkOpRed,
    opBlue = SimvanePalette.DarkOpBlue,
    opAmber = SimvanePalette.DarkOpAmber,
    chipStroke = SimvanePalette.DarkChipStroke,
    chipFill = SimvanePalette.DarkChipFill,
    glassBar = SimvanePalette.DarkGlassBar,
    glassBorder = SimvanePalette.DarkGlassBorder,
    scrim = SimvanePalette.DarkScrim,
)

val LightSkyColors = SimvaneColors(
    isDark = false,
    ground = SimvanePalette.LightGround,
    surface = SimvanePalette.LightSurface,
    surfaceAlt = SimvanePalette.LightSurfaceAlt,
    sheetBg = SimvanePalette.LightSheetBg,
    line = SimvanePalette.LightLine,
    lineStrong = SimvanePalette.LightLineStrong,
    ink = SimvanePalette.LightInk,
    inkSoft = SimvanePalette.LightInkSoft,
    inkMuted = SimvanePalette.LightInkMuted,
    actionBg = SimvanePalette.LightActionBg,
    actionInk = SimvanePalette.LightActionInk,
    navIndicatorBg = SimvanePalette.LightNavIndicatorBg,
    navIndicatorInk = SimvanePalette.LightNavIndicatorInk,
    barMain = SimvanePalette.LightBarMain,
    barRollover = SimvanePalette.LightBarRollover,
    barFiveG = SimvanePalette.LightBarFiveG,
    barLocal = SimvanePalette.LightBarLocal,
    barNight = SimvanePalette.LightBarNight,
    barApp = SimvanePalette.LightBarApp,
    track = SimvanePalette.LightTrack,
    paceTick = SimvanePalette.LightPaceTick,
    warnInk = SimvanePalette.LightWarnInk,
    accentInk = SimvanePalette.LightAccentInk,
    okInk = SimvanePalette.LightOkInk,
    opRed = SimvanePalette.LightOpRed,
    opBlue = SimvanePalette.LightOpBlue,
    opAmber = SimvanePalette.LightOpAmber,
    chipStroke = SimvanePalette.LightChipStroke,
    chipFill = SimvanePalette.LightChipFill,
    glassBar = SimvanePalette.LightGlassBar,
    glassBorder = SimvanePalette.LightGlassBorder,
    scrim = SimvanePalette.LightScrim,
)

/**
 * Tier 3 — Motion (`SimvaneMotion`).
 * Releases and morphs use preset springs; press-in, exits, and color settles are critically damped (`dampingRatio = 1f`).
 */
object SimvaneMotion {
    private const val REST = 0.0005f

    fun pressScale(preset: MotionPreset, animatorScale: Float = 1f): Float {
        if (animatorScale <= 0f) return 1f
        return when (preset) {
            MotionPreset.CALM -> 0.97f
            MotionPreset.BOUNCY -> 0.93f
            MotionPreset.JELLY -> 0.89f
        }
    }

    fun cardPressScale(preset: MotionPreset, animatorScale: Float = 1f): Float {
        if (animatorScale <= 0f) return 1f
        return when (preset) {
            MotionPreset.CALM -> 0.985f
            MotionPreset.BOUNCY -> 0.965f
            MotionPreset.JELLY -> 0.95f
        }
    }

    fun blobSwell(preset: MotionPreset, animatorScale: Float = 1f): Float {
        if (animatorScale <= 0f) return 1f
        return when (preset) {
            MotionPreset.CALM -> 1.03f
            MotionPreset.BOUNCY -> 1.10f
            MotionPreset.JELLY -> 1.18f
        }
    }

    fun pop(preset: MotionPreset, animatorScale: Float = 1f): FiniteAnimationSpec<Float> {
        if (animatorScale <= 0f) return snap()
        return when (preset) {
            MotionPreset.CALM -> spring(dampingRatio = 0.92f, stiffness = 700f, visibilityThreshold = REST)
            MotionPreset.BOUNCY -> spring(dampingRatio = 0.48f, stiffness = 500f, visibilityThreshold = REST)
            MotionPreset.JELLY -> spring(dampingRatio = 0.36f, stiffness = 420f, visibilityThreshold = REST)
        }
    }

    fun morph(preset: MotionPreset, animatorScale: Float = 1f): FiniteAnimationSpec<Float> {
        if (animatorScale <= 0f) return snap()
        return when (preset) {
            MotionPreset.CALM -> spring(dampingRatio = 0.96f, stiffness = 620f, visibilityThreshold = REST)
            MotionPreset.BOUNCY -> spring(dampingRatio = 0.58f, stiffness = 420f, visibilityThreshold = REST)
            MotionPreset.JELLY -> spring(dampingRatio = 0.44f, stiffness = 360f, visibilityThreshold = REST)
        }
    }

    /** Exits, press-in, and alpha/color transitions are critically damped — never bounce. */
    fun <T> settle(animatorScale: Float = 1f): FiniteAnimationSpec<T> =
        if (animatorScale <= 0f) snap() else spring(dampingRatio = 1f, stiffness = 600f)
}

enum class Feel {
    TAP,
    TICK,
    TOGGLE,
    CONFIRM,
}

object SimvaneHaptics {
    fun constantFor(feel: Feel): Int = when (feel) {
        Feel.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
        Feel.TICK -> HapticFeedbackConstants.CLOCK_TICK
        Feel.TOGGLE -> HapticFeedbackConstants.CONTEXT_CLICK
        Feel.CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
    }
}

@Composable
fun rememberFeel(): (Feel) -> Unit {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) {
        { feel ->
            if (enabled) {
                view.performHapticFeedback(SimvaneHaptics.constantFor(feel))
            }
        }
    }
}

/**
 * Typography helpers adhering to 5 roles and 11sp hard floor, with `tnum` tabular numerals.
 */
object SimvaneType {
    private val noPad = PlatformTextStyle(includeFontPadding = false)

    val tnum: TextStyle = TextStyle(
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val displayMetric: TextStyle = TextStyle(
        fontSize = 32.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val gridMetric: TextStyle = TextStyle(
        fontSize = 22.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val screenTitle: TextStyle = TextStyle(
        fontSize = 24.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.48).sp,
        platformStyle = noPad,
    )

    val sectionTitle: TextStyle = TextStyle(
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val body: TextStyle = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val bodySemiBold: TextStyle = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val label: TextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    val caption: TextStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )

    /** Monospace reserved strictly for literal machine text (order IDs, masked numbers, QR payloads). */
    val monoLabel: TextStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        platformStyle = noPad,
    )
}

/**
 * Formats Indonesian Rupiah with dot thousands separators, e.g. `Rp 25.000`.
 */
fun formatIdr(amount: Long): String {
    val negative = amount < 0L
    val digits = if (amount == Long.MIN_VALUE) {
        "9223372036854775808"
    } else {
        abs(amount).toString()
    }
    val grouped = buildString {
        for (i in digits.indices) {
            append(digits[i])
            val remaining = digits.length - 1 - i
            if (remaining > 0 && remaining % 3 == 0) {
                append('.')
            }
        }
    }
    return if (negative) "-Rp $grouped" else "Rp $grouped"
}

/**
 * Formats effective Rupiah per GB safely without `Long.MAX_VALUE` overflow on non-finite or huge values.
 */
fun formatIdrPerGb(value: Double): String =
    if (value.isFinite() && abs(value) <= 1e15) "${formatIdr(value.roundToLong())}/GB" else "—/GB"

/**
 * Formats gigabytes to 1 decimal place using invariant decimal point, e.g. `3.2`.
 */
fun formatGb(gb: Double): String {
    if (!gb.isFinite()) return "0.0"
    val roundedTenths = (gb * 10.0).roundToInt()
    val formatted = String.format(Locale.US, "%.1f", roundedTenths / 10.0)
    return if (abs(roundedTenths) >= 1000) formatted.removeSuffix(".0") else formatted
}
