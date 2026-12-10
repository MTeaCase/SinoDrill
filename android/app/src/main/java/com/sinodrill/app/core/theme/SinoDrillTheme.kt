package com.sinodrill.app.core.theme

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.TokensLoader.toSinoDrillColors
import com.sinodrill.app.core.theme.TokensLoader.toSinoDrillRadii

val LocalSinoDrillColors = staticCompositionLocalOf<SinoDrillColors> {
    error("LocalSinoDrillColors not provided")
}

val LocalSinoDrillRadii = staticCompositionLocalOf<SinoDrillRadii> {
    error("LocalSinoDrillRadii not provided")
}

val LocalSinoDrillStyle = staticCompositionLocalOf { ThemeStyle.PAPER }

fun SinoDrillColors.toMaterial3ColorScheme(isDark: Boolean): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = textSecondary,
        outline = border,
        outlineVariant = divider,
        error = error,
        onError = onPrimary,
        errorContainer = errorBg,
        onErrorContainer = error
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = textSecondary,
        outline = border,
        outlineVariant = divider,
        error = error,
        onError = onPrimary,
        errorContainer = errorBg,
        onErrorContainer = error
    )
}

fun buildSinoDrillTypography(themeStyle: ThemeStyle): Typography {
    val readingFamily = if (themeStyle == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif
    val uiFamily = FontFamily.SansSerif
    return Typography(
        displayMedium = TextStyle(
            fontFamily = readingFamily,
            fontSize = 40.sp,
            lineHeight = 48.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        ),
        headlineLarge = TextStyle(
            fontFamily = readingFamily,
            fontSize = 26.sp,
            lineHeight = 35.sp,
            fontWeight = FontWeight.SemiBold
        ),
        headlineSmall = TextStyle(
            fontFamily = readingFamily,
            fontSize = 22.sp,
            lineHeight = 40.7.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.88.sp
        ),
        titleMedium = TextStyle(
            fontFamily = readingFamily,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold
        ),
        bodyLarge = TextStyle(
            fontFamily = readingFamily,
            fontSize = 18.sp,
            lineHeight = 35.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.54.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = uiFamily,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Normal
        ),
        labelLarge = TextStyle(
            fontFamily = uiFamily,
            fontSize = 16.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Medium
        ),
        bodySmall = TextStyle(
            fontFamily = uiFamily,
            fontSize = 13.sp,
            lineHeight = 18.2.sp,
            fontWeight = FontWeight.Normal
        ),
        labelSmall = TextStyle(
            fontFamily = uiFamily,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium
        )
    )
}

@Composable
fun SinoDrillTheme(
    themeStyle: ThemeStyle,
    colorMode: ColorMode,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val tokensDoc = remember(context) {
        runCatching { TokensLoader.loadFromAssets(context) }.getOrNull()
    }

    val resolved = remember(themeStyle, colorMode, systemDark) {
        ThemeResolver.resolve(themeStyle, colorMode, systemDark)
    }

    val tokenTheme = tokensDoc?.themes?.get(resolved.themeKey)
    val palette = remember(resolved.themeKey, tokenTheme) {
        tokenTheme?.colors?.toSinoDrillColors() ?: TokensLoader.defaultPalette(resolved.themeKey)
    }
    val radii = remember(themeStyle, tokensDoc) {
        tokensDoc?.styles?.get(themeStyle.wireValue)?.radii?.toSinoDrillRadii()
            ?: TokensLoader.defaultRadii(themeStyle)
    }
    val m3Scheme = remember(palette, resolved.resolvedIsDark) {
        palette.toMaterial3ColorScheme(resolved.resolvedIsDark)
    }
    val typography = remember(themeStyle) { buildSinoDrillTypography(themeStyle) }

    val lightStatusIcons = tokenTheme?.statusBar?.androidIsAppearanceLightStatusBars
        ?: resolved.androidIsAppearanceLightStatusBars
    val lightNavIcons = tokenTheme?.statusBar?.androidIsAppearanceLightNavigationBars
        ?: resolved.androidIsAppearanceLightNavigationBars

    val activity = context as? ComponentActivity
    DisposableEffect(activity, lightStatusIcons, lightNavIcons) {
        runCatching {
            activity?.enableEdgeToEdge(
                statusBarStyle = if (lightStatusIcons) {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                },
                navigationBarStyle = if (lightNavIcons) {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                }
            )
        }
        onDispose {}
    }

    CompositionLocalProvider(
        LocalSinoDrillColors provides palette,
        LocalSinoDrillRadii provides radii,
        LocalSinoDrillStyle provides themeStyle
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = typography,
            content = content
        )
    }
}
