package com.sinodrill.app.core.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sinodrill.app.core.model.ThemeStyle
import kotlinx.serialization.json.Json

object TokensLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseTokens(rawJson: String): TokensDocument = json.decodeFromString(rawJson)

    fun loadFromAssets(context: Context): TokensDocument {
        val raw = context.assets.open("design/tokens.json").bufferedReader().use { it.readText() }
        return parseTokens(raw)
    }

    fun parseColor(value: String): Color {
        val trimmed = value.trim()
        if (trimmed.startsWith("#")) {
            val hex = trimmed.removePrefix("#")
            val argb = when (hex.length) {
                6 -> 0xFF000000L or hex.toLong(16)
                8 -> hex.toLong(16)
                else -> error("Unsupported hex color: $value")
            }
            return Color(argb)
        }
        if (trimmed.startsWith("rgba(", ignoreCase = true) && trimmed.endsWith(")")) {
            val parts = trimmed.substring(5, trimmed.length - 1).split(",").map { it.trim() }
            if (parts.size == 4) {
                val r = parts[0].toInt()
                val g = parts[1].toInt()
                val b = parts[2].toInt()
                val a = parts[3].toFloat().coerceIn(0f, 1f)
                return Color(red = r / 255f, green = g / 255f, blue = b / 255f, alpha = a)
            }
        }
        error("Unsupported color token: $value")
    }

    fun TokenColorsDto.toSinoDrillColors(): SinoDrillColors = SinoDrillColors(
        background = parseColor(background),
        surface = parseColor(surface),
        surfaceVariant = parseColor(surfaceVariant),
        surfaceElevated = parseColor(surfaceElevated),
        textPrimary = parseColor(textPrimary),
        textSecondary = parseColor(textSecondary),
        textMuted = parseColor(textMuted),
        border = parseColor(border),
        divider = parseColor(divider),
        primary = parseColor(primary),
        onPrimary = parseColor(onPrimary),
        primaryContainer = parseColor(primaryContainer),
        onPrimaryContainer = parseColor(onPrimaryContainer),
        secondary = parseColor(secondary),
        onSecondary = parseColor(onSecondary),
        secondaryContainer = parseColor(secondaryContainer),
        onSecondaryContainer = parseColor(onSecondaryContainer),
        accentSeal = parseColor(accentSeal),
        highlightTarget = parseColor(highlightTarget),
        highlightTargetBg = parseColor(highlightTargetBg),
        success = parseColor(success),
        successBg = parseColor(successBg),
        warning = parseColor(warning),
        warningBg = parseColor(warningBg),
        error = parseColor(error),
        onError = parseColor(onError),
        errorBg = parseColor(errorBg),
        info = parseColor(info),
        infoBg = parseColor(infoBg),
        grammarTagBg = parseColor(grammarTagBg),
        grammarTagText = parseColor(grammarTagText),
        pinyinText = parseColor(pinyinText),
        sealGlyphFill = parseColor(sealGlyphFill),
        graphNodeRootBg = parseColor(graphNodeRootBg),
        graphNodeRootBorder = parseColor(graphNodeRootBorder),
        graphNodeBg = parseColor(graphNodeBg),
        graphNodeBorder = parseColor(graphNodeBorder),
        graphEdge = parseColor(graphEdge),
        scrim = parseColor(scrim)
    )

    fun TokenRadiiDto.toSinoDrillRadii(): SinoDrillRadii = SinoDrillRadii(
        xs = xs.dp,
        sm = sm.dp,
        md = md.dp,
        lg = lg.dp,
        xl = xl.dp,
        pill = if (pill >= 999) 999.dp else pill.dp
    )

    /**
     * Exact fallback palettes matching `public/design/tokens.json` v1.3.5 so previews and
     * headless tests always have identical hex parity even without Context assets.
     */
    fun defaultPalette(themeKey: String): SinoDrillColors = when (themeKey) {
        "paper-light" -> SinoDrillColors(
            background = Color(0xFFF7F3EA),
            surface = Color(0xFFFFFDF8),
            surfaceVariant = Color(0xFFEFE8DA),
            surfaceElevated = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF231F1A),
            textSecondary = Color(0xFF575046),
            textMuted = Color(0xFF6B6256),
            border = Color(0xFFDFD6C5),
            divider = Color(0xFFE9E1D2),
            primary = Color(0xFF9E2A22),
            onPrimary = Color(0xFFFFFDF8),
            primaryContainer = Color(0xFFF6E2DF),
            onPrimaryContainer = Color(0xFF5C1611),
            secondary = Color(0xFF2E5A4C),
            onSecondary = Color(0xFFFFFDF8),
            secondaryContainer = Color(0xFFE1EFEA),
            onSecondaryContainer = Color(0xFF19382E),
            accentSeal = Color(0xFFB33A2E),
            highlightTarget = Color(0xFFA6261E),
            highlightTargetBg = Color(0xFFF9E5E1),
            success = Color(0xFF2D6A4F),
            successBg = Color(0xFFE3F2EA),
            warning = Color(0xFF8A550F),
            warningBg = Color(0xFFFBF0DA),
            error = Color(0xFFB42318),
            onError = Color(0xFFFFFDF8),
            errorBg = Color(0xFFFCE4E2),
            info = Color(0xFF2C5282),
            infoBg = Color(0xFFE4EEF8),
            grammarTagBg = Color(0xFFEFE6D5),
            grammarTagText = Color(0xFF5E492C),
            pinyinText = Color(0xFF7A6A58),
            sealGlyphFill = Color(0xFF8C251C),
            graphNodeRootBg = Color(0xFFF6E2DF),
            graphNodeRootBorder = Color(0xFF9E2A22),
            graphNodeBg = Color(0xFFFFFDF8),
            graphNodeBorder = Color(0xFFC9BEA9),
            graphEdge = Color(0xFF8A7F6E),
            scrim = Color(0x6B231F1A)
        )
        "paper-dark" -> SinoDrillColors(
            background = Color(0xFF1A1815),
            surface = Color(0xFF24211D),
            surfaceVariant = Color(0xFF2F2B25),
            surfaceElevated = Color(0xFF353029),
            textPrimary = Color(0xFFEFE8DA),
            textSecondary = Color(0xFFBFB5A4),
            textMuted = Color(0xFFA39888),
            border = Color(0xFF3E3830),
            divider = Color(0xFF312C26),
            primary = Color(0xFFE06D60),
            onPrimary = Color(0xFF1F1210),
            primaryContainer = Color(0xFF4C231E),
            onPrimaryContainer = Color(0xFFFADBD7),
            secondary = Color(0xFF67B397),
            onSecondary = Color(0xFF0E241C),
            secondaryContainer = Color(0xFF1F3B31),
            onSecondaryContainer = Color(0xFFD3EFE4),
            accentSeal = Color(0xFFE37164),
            highlightTarget = Color(0xFFF28477),
            highlightTargetBg = Color(0xFF46231F),
            success = Color(0xFF6AC296),
            successBg = Color(0xFF1C382B),
            warning = Color(0xFFE6B35A),
            warningBg = Color(0xFF3D2F16),
            error = Color(0xFFF27970),
            onError = Color(0xFF1F1210),
            errorBg = Color(0xFF45201D),
            info = Color(0xFF7FB2E6),
            infoBg = Color(0xFF1D3147),
            grammarTagBg = Color(0xFF363026),
            grammarTagText = Color(0xFFDFCFAF),
            pinyinText = Color(0xFFB4A690),
            sealGlyphFill = Color(0xFFE06D60),
            graphNodeRootBg = Color(0xFF4C231E),
            graphNodeRootBorder = Color(0xFFE06D60),
            graphNodeBg = Color(0xFF24211D),
            graphNodeBorder = Color(0xFF524A3F),
            graphEdge = Color(0xFF948A7A),
            scrim = Color(0xA6000000)
        )
        "minimal-light" -> SinoDrillColors(
            background = Color(0xFFF8F9FB),
            surface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFFF0F2F6),
            surfaceElevated = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF111827),
            textSecondary = Color(0xFF4B5563),
            textMuted = Color(0xFF5B6472),
            border = Color(0xFFE2E6EE),
            divider = Color(0xFFEDF0F5),
            primary = Color(0xFF2563EB),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFDBEAFE),
            onPrimaryContainer = Color(0xFF1E3A8A),
            secondary = Color(0xFF0F766E),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFCCFBF1),
            onSecondaryContainer = Color(0xFF134E4A),
            accentSeal = Color(0xFFDC2626),
            highlightTarget = Color(0xFF1D4ED8),
            highlightTargetBg = Color(0xFFDBEAFE),
            success = Color(0xFF15803D),
            successBg = Color(0xFFDCFCE7),
            warning = Color(0xFFB45309),
            warningBg = Color(0xFFFEF3C7),
            error = Color(0xFFB91C1C),
            onError = Color(0xFFFFFFFF),
            errorBg = Color(0xFFFEE2E2),
            info = Color(0xFF0369A1),
            infoBg = Color(0xFFE0F2FE),
            grammarTagBg = Color(0xFFEEF2F7),
            grammarTagText = Color(0xFF334155),
            pinyinText = Color(0xFF64748B),
            sealGlyphFill = Color(0xFF1E293B),
            graphNodeRootBg = Color(0xFFDBEAFE),
            graphNodeRootBorder = Color(0xFF2563EB),
            graphNodeBg = Color(0xFFFFFFFF),
            graphNodeBorder = Color(0xFFCBD5E1),
            graphEdge = Color(0xFF94A3B8),
            scrim = Color(0x73111827)
        )
        else -> SinoDrillColors( // minimal-dark
            background = Color(0xFF0E1014),
            surface = Color(0xFF161920),
            surfaceVariant = Color(0xFF1F242E),
            surfaceElevated = Color(0xFF2A3140),
            textPrimary = Color(0xFFF3F4F6),
            textSecondary = Color(0xFFB4BDC9),
            textMuted = Color(0xFF8590A2),
            border = Color(0xFF2B3240),
            divider = Color(0xFF212733),
            primary = Color(0xFF60A5FA),
            onPrimary = Color(0xFF0B192C),
            primaryContainer = Color(0xFF1E3A5F),
            onPrimaryContainer = Color(0xFFDBEAFE),
            secondary = Color(0xFF2DD4BF),
            onSecondary = Color(0xFF042F2E),
            secondaryContainer = Color(0xFF134E4A),
            onSecondaryContainer = Color(0xFFCCFBF1),
            accentSeal = Color(0xFFF87171),
            highlightTarget = Color(0xFF93C5FD),
            highlightTargetBg = Color(0xFF1E3A5F),
            success = Color(0xFF4ADE80),
            successBg = Color(0xFF143524),
            warning = Color(0xFFFBBF24),
            warningBg = Color(0xFF3B2C11),
            error = Color(0xFFF87171),
            onError = Color(0xFF1F1210),
            errorBg = Color(0xFF421B1D),
            info = Color(0xFF38BDF8),
            infoBg = Color(0xFF123247),
            grammarTagBg = Color(0xFF242B38),
            grammarTagText = Color(0xFFCBD5E1),
            pinyinText = Color(0xFF94A3B8),
            sealGlyphFill = Color(0xFFE2E8F0),
            graphNodeRootBg = Color(0xFF1E3A5F),
            graphNodeRootBorder = Color(0xFF60A5FA),
            graphNodeBg = Color(0xFF161920),
            graphNodeBorder = Color(0xFF3B4457),
            graphEdge = Color(0xFF64748B),
            scrim = Color(0xB3000000)
        )
    }

    fun defaultRadii(style: ThemeStyle): SinoDrillRadii = when (style) {
        ThemeStyle.PAPER -> SinoDrillRadii(
            xs = 4.dp, sm = 6.dp, md = 10.dp, lg = 14.dp, xl = 20.dp, pill = 999.dp
        )
        ThemeStyle.MINIMAL -> SinoDrillRadii(
            xs = 4.dp, sm = 8.dp, md = 12.dp, lg = 16.dp, xl = 24.dp, pill = 999.dp
        )
    }
}
