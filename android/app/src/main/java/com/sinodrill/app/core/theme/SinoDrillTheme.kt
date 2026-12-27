package com.sinodrill.app.core.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.TokensLoader.toSinoDrillColors
import com.sinodrill.app.core.theme.TokensLoader.toSinoDrillRadii
import kotlin.random.Random

val LocalSinoDrillColors = staticCompositionLocalOf<SinoDrillColors> {
    error("LocalSinoDrillColors not provided")
}

val LocalSinoDrillRadii = staticCompositionLocalOf<SinoDrillRadii> {
    error("LocalSinoDrillRadii not provided")
}

val LocalSinoDrillStyle = staticCompositionLocalOf { ThemeStyle.PAPER }

/**
 * Unified reading font abstraction (P0-03).
 *
 * When subsetted Source Han Serif SC fonts are placed under:
 *   - `android/app/src/main/res/font/noto_serif_sc_regular.otf`
 *   - `android/app/src/main/res/font/noto_serif_sc_semibold.otf`
 * wire them into `SinoDrillSerifFamily` here and every screen automatically switches.
 */
val SinoDrillSerifFamily: FontFamily = FontFamily.Serif

val LocalSinoDrillReadingFont = staticCompositionLocalOf<FontFamily> {
    SinoDrillSerifFamily
}

val LocalSinoDrillIsDark = staticCompositionLocalOf { false }

/**
 * Shared motion tokens matching `public/design/tokens.json#motion` (P1-11).
 */
object SinoDrillMotion {
    const val FAST_MS = 150
    const val NORMAL_MS = 200
    const val EMPHASIS_MS = 240
    val EasingStandard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun isReducedMotion(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)
}

/**
 * Cached 128×128 pre-baked paper grain tile rendered via `ImageShader` with zero per-frame
 * allocation cost when `cardSurfaceTexture == "subtle-paper-grain"` (P1-09).
 */
private object PaperGrainTileCache {
    @Volatile
    private var lightTile: ImageBitmap? = null

    @Volatile
    private var darkTile: ImageBitmap? = null

    fun tile(isDark: Boolean): ImageBitmap {
        val existing = if (isDark) darkTile else lightTile
        if (existing != null) return existing
        return synchronized(this) {
            val doubleChecked = if (isDark) darkTile else lightTile
            if (doubleChecked != null) return doubleChecked
            val size = 128
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val baseColor = if (isDark) Color(0xFFEFE8DA) else Color(0xFF8A7B66)
            val maxAlpha = if (isDark) 0.02f else 0.025f
            val rng = Random(if (isDark) 0x51A0DA2C else 0x51A017C1)
            val pixels = IntArray(size * size)
            for (i in pixels.indices) {
                val n = rng.nextFloat()
                val alpha = if (n > 0.35f) (n - 0.35f) / 0.65f * maxAlpha else 0f
                pixels[i] = baseColor.copy(alpha = alpha).toArgb()
            }
            bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
            val img = bitmap.asImageBitmap()
            if (isDark) darkTile = img else lightTile = img
            img
        }
    }
}

fun Modifier.paperGrainOverlay(enabled: Boolean = true): Modifier = composed {
    if (!enabled) return@composed this
    val style = LocalSinoDrillStyle.current
    if (style != ThemeStyle.PAPER) return@composed this
    val isDark = LocalSinoDrillIsDark.current
    val shaderBrush = remember(isDark) {
        ShaderBrush(ImageShader(PaperGrainTileCache.tile(isDark), TileMode.Repeated, TileMode.Repeated))
    }
    this.drawBehind {
        drawRect(brush = shaderBrush)
    }
}

fun buildSinoDrillShapes(radii: SinoDrillRadii): Shapes = Shapes(
    extraSmall = RoundedCornerShape(radii.xs),
    small = RoundedCornerShape(radii.sm),
    medium = RoundedCornerShape(radii.md),
    large = RoundedCornerShape(radii.lg),
    extraLarge = RoundedCornerShape(radii.xl)
)

@Composable
fun sinoDrillSwitchColors(colors: SinoDrillColors = LocalSinoDrillColors.current): SwitchColors =
    SwitchDefaults.colors(
        checkedThumbColor = colors.onPrimary,
        checkedTrackColor = colors.primary,
        checkedBorderColor = colors.primary,
        uncheckedThumbColor = colors.textMuted,
        uncheckedTrackColor = colors.surfaceVariant,
        uncheckedBorderColor = colors.border,
        disabledCheckedThumbColor = colors.onPrimary.copy(alpha = 0.6f),
        disabledCheckedTrackColor = colors.primary.copy(alpha = 0.4f),
        disabledUncheckedThumbColor = colors.textMuted.copy(alpha = 0.5f),
        disabledUncheckedTrackColor = colors.surfaceVariant.copy(alpha = 0.6f),
        disabledUncheckedBorderColor = colors.border.copy(alpha = 0.5f)
    )

@Composable
fun sinoDrillSliderColors(
    colors: SinoDrillColors = LocalSinoDrillColors.current,
    accent: Color = colors.primary
): SliderColors = SliderDefaults.colors(
    thumbColor = accent,
    activeTrackColor = accent,
    inactiveTrackColor = colors.surfaceVariant,
    activeTickColor = accent,
    inactiveTickColor = colors.surfaceVariant
)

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
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceVariant,
        surfaceContainerHighest = surfaceElevated,
        surfaceTint = Color.Transparent,
        scrim = scrim,
        outline = border,
        outlineVariant = divider,
        error = error,
        onError = onError,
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
        surfaceContainerLowest = surfaceElevated,
        surfaceContainerLow = surface,
        surfaceContainer = background,
        surfaceContainerHigh = surfaceVariant,
        surfaceContainerHighest = divider,
        surfaceTint = Color.Transparent,
        scrim = scrim,
        outline = border,
        outlineVariant = divider,
        error = error,
        onError = onError,
        errorContainer = errorBg,
        onErrorContainer = error
    )
}

fun buildSinoDrillTypography(themeStyle: ThemeStyle, readingFamily: FontFamily = SinoDrillSerifFamily): Typography {
    val activeReading = if (themeStyle == ThemeStyle.PAPER) readingFamily else FontFamily.SansSerif
    val uiFamily = FontFamily.SansSerif
    return Typography(
        displayMedium = TextStyle(
            fontFamily = activeReading,
            fontSize = 40.sp,
            lineHeight = 48.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        ),
        headlineLarge = TextStyle(
            fontFamily = activeReading,
            fontSize = 26.sp,
            lineHeight = 35.sp,
            fontWeight = FontWeight.SemiBold
        ),
        headlineSmall = TextStyle(
            fontFamily = activeReading,
            fontSize = 22.sp,
            lineHeight = 40.7.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.88.sp
        ),
        titleMedium = TextStyle(
            fontFamily = activeReading,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold
        ),
        bodyLarge = TextStyle(
            fontFamily = uiFamily,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.sp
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
    val readingFont = remember(themeStyle) {
        if (themeStyle == ThemeStyle.PAPER) SinoDrillSerifFamily else FontFamily.SansSerif
    }
    val m3Scheme = remember(palette, resolved.resolvedIsDark) {
        palette.toMaterial3ColorScheme(resolved.resolvedIsDark)
    }
    val shapes = remember(radii) { buildSinoDrillShapes(radii) }
    val typography = remember(themeStyle, readingFont) { buildSinoDrillTypography(themeStyle, readingFont) }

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
        LocalSinoDrillStyle provides themeStyle,
        LocalSinoDrillReadingFont provides readingFont,
        LocalSinoDrillIsDark provides resolved.resolvedIsDark
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            shapes = shapes,
            typography = typography,
            content = content
        )
    }
}
