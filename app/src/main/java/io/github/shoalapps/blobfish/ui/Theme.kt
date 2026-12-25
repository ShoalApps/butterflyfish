@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.blobfish.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.shoalapps.blobfish.Graph
import io.github.shoalapps.blobfish.data.Settings

// Fallback palette: CuttleFeed's colour, generated with Material's colour utilities.
// Used on Android 11 and below, or with dynamic colour turned off.
private val Light = lightColorScheme(
    primary = Color(0xFF005DB7), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF00468C),
    secondary = Color(0xFF555F71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAE2F9), onSecondaryContainer = Color(0xFF3E4758),
    tertiary = Color(0xFF876B8C), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF876B8C), onTertiaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF191C20),
    surface = Color(0xFFF9F9FF), onSurface = Color(0xFF191C20), onSurfaceVariant = Color(0xFF44474E),
    surfaceContainerLow = Color(0xFFF3F3FA), surfaceContainer = Color(0xFFEDEDF4),
    surfaceContainerHigh = Color(0xFFE7E8EE), surfaceContainerHighest = Color(0xFFE2E2E9),
    outline = Color(0xFF72747D), outlineVariant = Color(0xFFC4C6CF), inversePrimary = Color(0xFFA9C7FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C7FF), onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF00468C), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFBDC7DC), onSecondary = Color(0xFF283141),
    secondaryContainer = Color(0xFF40495B), onSecondaryContainer = Color(0xFFDAE2F9),
    tertiary = Color(0xFFDCBCE1), onTertiary = Color(0xFF3F2845),
    tertiaryContainer = Color(0xFFA487A9), onTertiaryContainer = Color(0xFF000000),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9), onSurfaceVariant = Color(0xFFC4C6CF),
    surfaceContainerLow = Color(0xFF191C20), surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474E), inversePrimary = Color(0xFF005DB7),
)

/**
 * True black for OLED screens, from your wallpaper's colours or the fallback ones. Higher containers
 * (tiles, menus, unread rows) keep their dark greys, so they still stand out.
 */
internal fun pitchBlack(scheme: ColorScheme): ColorScheme = scheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
)

/** Your chosen size for post text, multiplying the size Android's own setting gives. */
@Composable
internal fun postTextScale(): Float = when (Graph.store.settings.collectAsState().value.postTextSize) {
    0 -> 0.875f
    2 -> 1.15f
    3 -> 1.3f
    else -> 1f
}

/** The dark colours, for what's dark in every theme. */
internal fun darkColours(context: android.content.Context, settings: Settings): ColorScheme =
    if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamicDarkColorScheme(context) else Dark

@Composable
fun SocialTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val colours = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) darkColours(context, settings) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val black = dark && settings.pitchBlack
    val scheme = if (black) pitchBlack(colours) else colours

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            // Behind the app and the system bars, where a dark grey would show at the edges.
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if (black) android.graphics.Color.BLACK else scheme.background.toArgb()))
            // Android otherwise lays a grey veil behind the navigation buttons.
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = !black
        }
    }

    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
