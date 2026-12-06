package tech.xerife.teledisco.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import tech.xerife.teledisco.data.prefs.ThemeMode

/** Whether the current window uses the dark (AMOLED) palette. */
val LocalIsDark = staticCompositionLocalOf { false }

/**
 * Root theme of the app.
 *
 * - `SYSTEM`: Material You dynamic color on Android 12+ (falls back to the
 *   built-in clean light scheme).
 * - `LIGHT`: the clean light scheme.
 * - `DARK`: the custom AMOLED dark scheme (true black surfaces).
 *
 * The whole composition is forced to right-to-left layout direction so every
 * screen, drawer, progress bar and swipe gesture aligns natively for Arabic.
 */
@Composable
fun TeleDiscoTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colorScheme = remember(themeMode, darkTheme) {
        when {
            themeMode == ThemeMode.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            darkTheme -> amoledDarkColorScheme()
            else -> cleanLightColorScheme()
        }
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalIsDark provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = XerifeTypography,
            shapes = XerifeShapes,
            content = content,
        )
    }
}

private fun cleanLightColorScheme() = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    secondary = LightSecondary,
    onSecondary = Color.White,
    tertiary = LightTertiary,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    primaryContainer = Color(0xFFCFE9E6),
    onPrimaryContainer = Color(0xFF062B2A),
    secondaryContainer = Color(0xFFD4F4EC),
    onSecondaryContainer = Color(0xFF04302B),
)

private fun amoledDarkColorScheme() = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color(0xFF002027),
    secondary = DarkSecondary,
    onSecondary = Color(0xFF00301E),
    tertiary = DarkTertiary,
    onTertiary = Color(0xFF2E2200),
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    primaryContainer = Color(0xFF004A55),
    onPrimaryContainer = Color(0xFFC7F4FF),
    secondaryContainer = Color(0xFF00543A),
    onSecondaryContainer = Color(0xFFB8F4D9),
    error = Color(0xFFFF7B72),
)
