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
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import kotlin.math.min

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

    val parsedPath = remember(glyphKey, pathD) {
        if (pathD.isNullOrBlank()) {
            null
        } else {
            runCatching {
                PathParser().parsePathString(pathD).toPath()
            }.getOrNull()
        }
    }

    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(radii.md),
        color = colors.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.5.dp, colors.accentSeal.copy(alpha = 0.65f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            if (parsedPath != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val scale = min(this.size.width, this.size.height) / 1000f
                    val scaledPath = Path().apply {
                        addPath(parsedPath)
                        transform(Matrix().apply { scale(scale, scale) })
                    }
                    drawPath(
                        path = scaledPath,
                        color = colors.sealGlyphFill
                    )
                }
            } else {
                Text(
                    text = tradForm,
                    fontFamily = FontFamily.Serif,
                    fontSize = (size.value * 0.48f).sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.sealGlyphFill
                )
            }
        }
    }
}
