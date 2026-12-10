package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii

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
                text = "2×2 界面主题与护眼模式",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )

            // Style row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "视觉风格",
                    fontSize = 12.sp,
                    color = colors.textMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ThemeStyle.PAPER to "素雅纸墨",
                        ThemeStyle.MINIMAL to "现代极简"
                    ).forEach { (style, label) ->
                        val active = themeStyle == style
                        Surface(
                            onClick = { onSelectStyle(style) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp),
                            shape = RoundedCornerShape(radii.md),
                            color = if (active) colors.primaryContainer else colors.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (active) colors.primary else colors.border
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) colors.onPrimaryContainer else colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Color mode row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "色彩模式",
                    fontSize = 12.sp,
                    color = colors.textMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ColorMode.LIGHT to "亮色",
                        ColorMode.DARK to "深色",
                        ColorMode.SYSTEM to "跟随系统"
                    ).forEach { (mode, label) ->
                        val active = colorMode == mode
                        Surface(
                            onClick = { onSelectColorMode(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp),
                            shape = RoundedCornerShape(radii.md),
                            color = if (active) colors.secondaryContainer else colors.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (active) colors.secondary else colors.border
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) colors.onSecondaryContainer else colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
