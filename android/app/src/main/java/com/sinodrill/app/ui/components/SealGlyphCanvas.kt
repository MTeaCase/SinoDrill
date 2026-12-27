package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.core.unicode.UnicodeSpan
import kotlin.math.min

/**
 * Renders Small Seal glyph (`glyphs_seal.json` viewBox 1000x1000) as a carved vermilion/ink stamp
 * matching `02_etymology_paper_light.png`.
 */
@Composable
fun SealGlyphCanvas(
    glyphKey: String?,
    tradForm: String,
    pathD: String?,
    size: Dp = 64.dp,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current

    val parsedPath = remember(glyphKey, pathD) {
        if (pathD.isNullOrBlank()) {
            null
        } else {
            runCatching {
                PathParser().parsePathString(pathD).toPath()
            }.getOrNull()
        }
    }

    val stampBg = if (style == ThemeStyle.PAPER) colors.accentSeal else colors.primaryContainer
    val stampInk = if (style == ThemeStyle.PAPER) colors.onPrimary else colors.sealGlyphFill
    val stampBorder = if (style == ThemeStyle.PAPER) colors.accentSeal else colors.primary.copy(alpha = 0.35f)
    val innerBorder = if (style == ThemeStyle.PAPER) {
        colors.onPrimary.copy(alpha = 0.25f)
    } else {
        colors.primary.copy(alpha = 0.18f)
    }

    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(radii.md),
        color = stampBg,
        border = BorderStroke(1.dp, stampBorder),
        shadowElevation = if (size >= 60.dp) 2.dp else 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding((size * 0.1f).coerceAtLeast(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = innerBorder,
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 0.8.dp.toPx())
                )
                if (parsedPath != null) {
                    val scale = min(this.size.width, this.size.height) / 1000f
                    val offsetX = (this.size.width - 1000f * scale) / 2f
                    val offsetY = (this.size.height - 1000f * scale) / 2f
                    val scaledPath = Path().apply {
                        addPath(parsedPath)
                        transform(
                            Matrix().apply {
                                translate(offsetX, offsetY)
                                scale(scale, scale)
                            }
                        )
                    }
                    drawPath(
                        path = scaledPath,
                        color = stampInk
                    )
                }
            }
            if (parsedPath == null) {
                val safeTrad = UnicodeSpan.normalizeDisplayCjk(tradForm)
                val cpCount = safeTrad.codePointCount(0, safeTrad.length).coerceAtLeast(1)
                val fontScale = when {
                    cpCount >= 3 -> 0.23f
                    cpCount == 2 -> 0.30f
                    else -> 0.44f
                }
                Text(
                    text = safeTrad,
                    fontFamily = LocalSinoDrillReadingFont.current,
                    fontSize = (size.value * fontScale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    color = stampInk
                )
            }
        }
    }
}
