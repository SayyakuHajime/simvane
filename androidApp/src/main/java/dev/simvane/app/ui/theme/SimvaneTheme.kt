package dev.simvane.app.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

val LocalSimvaneColors = compositionLocalOf { DarkSkyColors }
val LocalMotionPreset = compositionLocalOf { MotionPreset.BOUNCY }
val LocalAnimatorScale = compositionLocalOf { 1f }
val LocalSolidDock = compositionLocalOf { false }
val LocalHapticsEnabled = compositionLocalOf { true }

val simvaneColors: SimvaneColors
    @Composable
    @ReadOnlyComposable
    get() = LocalSimvaneColors.current

private fun readAnimatorScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    )
}.getOrDefault(1f)

@Composable
fun SimvaneTheme(
    themeMode: SkyThemeMode = SkyThemeMode.DARK,
    motionPreset: MotionPreset = MotionPreset.BOUNCY,
    solidDock: Boolean = false,
    hapticsEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        SkyThemeMode.DARK -> true
        SkyThemeMode.LIGHT -> false
        SkyThemeMode.SYSTEM -> systemDark
    }
    val colors = if (useDark) DarkSkyColors else LightSkyColors

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var animatorScale by remember(context) { mutableFloatStateOf(readAnimatorScale(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                animatorScale = readAnimatorScale(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val effectiveMotion = if (animatorScale <= 0.5f) MotionPreset.CALM else motionPreset

    val materialScheme = if (useDark) {
        darkColorScheme(
            background = colors.ground,
            surface = colors.surface,
            surfaceVariant = colors.surfaceAlt,
            primary = colors.actionBg,
            onPrimary = colors.actionInk,
            secondaryContainer = colors.navIndicatorBg,
            onSecondaryContainer = colors.navIndicatorInk,
            onBackground = colors.ink,
            onSurface = colors.ink,
            onSurfaceVariant = colors.inkSoft,
            outline = colors.lineStrong,
            outlineVariant = colors.line,
            scrim = colors.scrim,
        )
    } else {
        lightColorScheme(
            background = colors.ground,
            surface = colors.surface,
            surfaceVariant = colors.surfaceAlt,
            primary = colors.actionBg,
            onPrimary = colors.actionInk,
            secondaryContainer = colors.navIndicatorBg,
            onSecondaryContainer = colors.navIndicatorInk,
            onBackground = colors.ink,
            onSurface = colors.ink,
            onSurfaceVariant = colors.inkSoft,
            outline = colors.lineStrong,
            outlineVariant = colors.line,
            scrim = colors.scrim,
        )
    }

    CompositionLocalProvider(
        LocalSimvaneColors provides colors,
        LocalMotionPreset provides effectiveMotion,
        LocalAnimatorScale provides animatorScale,
        LocalSolidDock provides solidDock,
        LocalHapticsEnabled provides hapticsEnabled,
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content,
        )
    }
}
