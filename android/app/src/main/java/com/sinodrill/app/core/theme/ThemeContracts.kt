package com.sinodrill.app.core.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import kotlinx.serialization.Serializable

@Serializable
data class TokenColorsDto(
    val background: String,
    val surface: String,
    val surfaceVariant: String,
    val surfaceElevated: String,
    val textPrimary: String,
    val textSecondary: String,
    val textMuted: String,
    val border: String,
    val divider: String,
    val primary: String,
    val onPrimary: String,
    val primaryContainer: String,
    val onPrimaryContainer: String,
    val secondary: String,
    val onSecondary: String,
    val secondaryContainer: String,
    val onSecondaryContainer: String,
    val accentSeal: String,
    val highlightTarget: String,
    val highlightTargetBg: String,
    val success: String,
    val successBg: String,
    val warning: String,
    val warningBg: String,
    val error: String,
    val onError: String,
    val errorBg: String,
    val info: String,
    val infoBg: String,
    val grammarTagBg: String,
    val grammarTagText: String,
    val pinyinText: String,
    val sealGlyphFill: String,
    val graphNodeRootBg: String,
    val graphNodeRootBorder: String,
    val graphNodeBg: String,
    val graphNodeBorder: String,
    val graphEdge: String,
    val scrim: String
)

@Serializable
data class TokenStatusBarDto(
    val lightStatusBarIcons: Boolean,
    val androidIsAppearanceLightStatusBars: Boolean,
    val androidIsAppearanceLightNavigationBars: Boolean,
    val webThemeColor: String
)

@Serializable
data class TokenThemeDto(
    val style: String,
    val mode: String,
    val label: String,
    val statusBar: TokenStatusBarDto,
    val colors: TokenColorsDto
)

@Serializable
data class TokenRadiiDto(
    val xs: Int,
    val sm: Int,
    val md: Int,
    val lg: Int,
    val xl: Int,
    val pill: Int
)

@Serializable
data class TokenStyleDto(
    val label: String,
    val description: String,
    val fontRole: String,
    val radii: TokenRadiiDto,
    val borderWidthPx: Int = 1,
    val cardSurfaceTexture: String = "none"
)

@Serializable
data class TokensDocument(
    val schema_version: Int,
    val version: String,
    val styles: Map<String, TokenStyleDto>,
    val themes: Map<String, TokenThemeDto>
)

@Immutable
data class SinoDrillColors(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceElevated: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val border: Color,
    val divider: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val accentSeal: Color,
    val highlightTarget: Color,
    val highlightTargetBg: Color,
    val success: Color,
    val successBg: Color,
    val warning: Color,
    val warningBg: Color,
    val error: Color,
    val onError: Color,
    val errorBg: Color,
    val info: Color,
    val infoBg: Color,
    val grammarTagBg: Color,
    val grammarTagText: Color,
    val pinyinText: Color,
    val sealGlyphFill: Color,
    val graphNodeRootBg: Color,
    val graphNodeRootBorder: Color,
    val graphNodeBg: Color,
    val graphNodeBorder: Color,
    val graphEdge: Color,
    val scrim: Color
)

@Immutable
data class SinoDrillRadii(
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val lg: Dp,
    val xl: Dp,
    val pill: Dp
)

data class ResolvedThemeInfo(
    val themeStyle: ThemeStyle,
    val colorMode: ColorMode,
    val resolvedIsDark: Boolean,
    val themeKey: String,
    val lightStatusBarIcons: Boolean,
    val androidIsAppearanceLightStatusBars: Boolean,
    val androidIsAppearanceLightNavigationBars: Boolean
)

object ThemeResolver {
    fun resolve(
        themeStyle: ThemeStyle,
        colorMode: ColorMode,
        systemIsDark: Boolean
    ): ResolvedThemeInfo {
        val isDark = when (colorMode) {
            ColorMode.LIGHT -> false
            ColorMode.DARK -> true
            ColorMode.SYSTEM -> systemIsDark
        }
        val modeKey = if (isDark) "dark" else "light"
        val themeKey = "${themeStyle.wireValue}-$modeKey"
        return ResolvedThemeInfo(
            themeStyle = themeStyle,
            colorMode = colorMode,
            resolvedIsDark = isDark,
            themeKey = themeKey,
            lightStatusBarIcons = isDark,
            androidIsAppearanceLightStatusBars = !isDark,
            androidIsAppearanceLightNavigationBars = !isDark
        )
    }
}
