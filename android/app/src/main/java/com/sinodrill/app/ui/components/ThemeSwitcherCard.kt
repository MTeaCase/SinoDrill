package com.sinodrill.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.SinoDrillMotion

/**
 * Compact inline 2x2 appearance switcher matching `04_wordbooks_minimal_light.png`.
 */
@Composable
fun ThemeSwitcherCard(
    themeStyle: ThemeStyle,
    colorMode: ColorMode,
    onSelectStyle: (ThemeStyle) -> Unit,
    onSelectColorMode: (ColorMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val colorSpec = tween<androidx.compose.ui.graphics.Color>(
        if (reducedMotion) 0 else SinoDrillMotion.FAST_MS,
        easing = SinoDrillMotion.EasingStandard
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(radii.lg),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "外观主题设置",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )

            // Style row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "风格",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.width(56.dp)
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(radii.md))
                        .background(colors.surfaceVariant)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf(
                        ThemeStyle.PAPER to "素雅纸墨",
                        ThemeStyle.MINIMAL to "极简"
                    ).forEach { (style, label) ->
                        val active = themeStyle == style
                        val pillBg by animateColorAsState(if (active) colors.surfaceElevated else colors.surfaceVariant, colorSpec, label = "style_bg")
                        val labelFg by animateColorAsState(if (active) colors.primary else colors.textSecondary, colorSpec, label = "style_fg")
                        Surface(
                            onClick = {
                                if (!active) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectStyle(style)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp),
                            shape = RoundedCornerShape(radii.sm),
                            color = pillBg,
                            border = if (active) BorderStroke(1.dp, colors.border) else null,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = labelFg
                                )
                            }
                        }
                    }
                }
            }

            // Color mode row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "色彩模式",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.width(56.dp)
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(radii.md))
                        .background(colors.surfaceVariant)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf(
                        ColorMode.LIGHT to "亮色",
                        ColorMode.DARK to "深色",
                        ColorMode.SYSTEM to "跟随系统"
                    ).forEach { (mode, label) ->
                        val active = colorMode == mode
                        val pillBg by animateColorAsState(if (active) colors.surfaceElevated else colors.surfaceVariant, colorSpec, label = "mode_bg")
                        val labelFg by animateColorAsState(if (active) colors.primary else colors.textSecondary, colorSpec, label = "mode_fg")
                        Surface(
                            onClick = {
                                if (!active) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectColorMode(mode)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp),
                            shape = RoundedCornerShape(radii.sm),
                            color = pillBg,
                            border = if (active) BorderStroke(1.dp, colors.border) else null,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = labelFg,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
