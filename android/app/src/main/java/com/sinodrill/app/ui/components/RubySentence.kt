package com.sinodrill.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ContextPinyinItem
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.unicode.UnicodeSpan

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RubySentence(
    text: String,
    highlightSpan: List<Int>? = null,
    contextPinyin: List<ContextPinyinItem> = emptyList(),
    showPinyin: Boolean = true,
    fontSize: TextUnit = 22.sp,
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Center,
    perCharHighlightColors: Map<Int, Color> = emptyMap(),
    perCharHighlightBackgrounds: Map<Int, Color> = emptyMap()
) {
    val colors = LocalSinoDrillColors.current
    val readingFamily = LocalSinoDrillReadingFont.current
    val tokens = remember(text, highlightSpan, contextPinyin) {
        UnicodeSpan.tokenizeSentenceWithRuby(text, highlightSpan, contextPinyin)
    }
    val hasAnyPinyin = showPinyin && tokens.any { it.pinyin != null }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for ((index, token) in tokens.withIndex()) {
            val customFg = perCharHighlightColors[index]
            val customBg = perCharHighlightBackgrounds[index]
            val isAccentHighlighted = token.isHighlighted || customFg != null
            val highlightColor = customFg ?: colors.highlightTarget
            val highlightBgColor = customBg ?: colors.highlightTargetBg.copy(alpha = 0.35f)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .padding(horizontal = 0.5.dp)
            ) {
                if (hasAnyPinyin) {
                    Box(
                        modifier = Modifier
                            .height(15.dp)
                            .widthIn(min = 12.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (token.pinyin != null) {
                            Text(
                                text = token.pinyin,
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 11.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.pinyinText,
                                maxLines = 1
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .then(
                            if (isAccentHighlighted) {
                                Modifier
                                    .background(highlightBgColor, RoundedCornerShape(4.dp))
                                    .drawBehind {
                                        val strokePx = 2.dp.toPx()
                                        val y = size.height - strokePx / 2f
                                        drawLine(
                                            color = highlightColor,
                                            start = Offset(0f, y),
                                            end = Offset(size.width, y),
                                            strokeWidth = strokePx
                                        )
                                    }
                                    .padding(horizontal = 2.dp)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Text(
                        text = token.char,
                        fontFamily = readingFamily,
                        fontSize = fontSize,
                        lineHeight = (fontSize.value * 1.45f).sp,
                        fontWeight = if (isAccentHighlighted) FontWeight.Bold else FontWeight.Medium,
                        color = if (isAccentHighlighted) highlightColor else colors.textPrimary
                    )
                }
            }
        }
    }
}
