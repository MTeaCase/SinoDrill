package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.ui.viewmodel.StatsUiState
import com.sinodrill.app.ui.viewmodel.StatsViewModel

@Composable
fun StatsScreen(
    onOpenSettings: () -> Unit,
    onOpenEntry: (entryId: String) -> Unit,
    onOpenPassage: (passageId: String) -> Unit,
    viewModel: StatsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    StatsScreenContent(
        state = state,
        onOpenSettings = onOpenSettings,
        onOpenEntry = onOpenEntry,
        onOpenPassage = onOpenPassage
    )
}

@Composable
fun StatsScreenContent(
    state: StatsUiState,
    onOpenSettings: () -> Unit,
    onOpenEntry: (entryId: String) -> Unit,
    onOpenPassage: (passageId: String) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif
    val maxDayCount = (state.sevenDayCounts.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "学习统计与收藏夹",
                fontFamily = readingFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            OutlinedButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(radii.md),
                border = BorderStroke(1.dp, colors.border)
            ) {
                Icon(Icons.Outlined.Settings, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("设置 / 备份", fontSize = 12.sp, color = colors.textSecondary)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricBox(
                        icon = Icons.Outlined.CheckCircle,
                        iconTint = colors.success,
                        label = "已掌握义项",
                        value = "${state.masteredSenses}/${state.totalSenses}",
                        valueColor = colors.success,
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        icon = Icons.Outlined.TrendingUp,
                        iconTint = colors.secondary,
                        label = "综合正确率",
                        value = "${state.accuracyPercent}%",
                        valueColor = colors.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        icon = Icons.Outlined.Schedule,
                        iconTint = colors.secondary,
                        label = "总复习次数",
                        value = "${state.totalReviews}",
                        valueColor = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.lg),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "近 7 日刷题量",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            state.sevenDayCounts.forEachIndexed { idx, d ->
                                val isToday = idx == state.sevenDayCounts.lastIndex
                                val frac = if (d.count == 0) {
                                    0.06f
                                } else {
                                    (d.count.toFloat() / maxDayCount).coerceIn(0.14f, 1f)
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom
                                ) {
                                    Text(
                                        text = "${d.count}",
                                        style = TextStyle(
                                            fontSize = 10.sp,
                                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = if (isToday) colors.primary else colors.textMuted
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(24.dp)
                                            .weight(1f)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(colors.surfaceVariant.copy(alpha = 0.7f)),
                                        contentAlignment = Alignment.BottomCenter
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(frac)
                                                .background(
                                                    when {
                                                        d.count == 0 -> colors.border
                                                        isToday -> colors.primary
                                                        else -> colors.secondary
                                                    }
                                                )
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = d.label,
                                        style = TextStyle(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                        color = colors.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Bookmark, contentDescription = null, tint = colors.accentSeal, modifier = Modifier.size(18.dp))
                    Text(
                        text = "疑难收藏夹（${state.bookmarks.size}）",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                }
            }

            if (state.bookmarks.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Text(
                            text = "暂无收藏记录，刷题或阅读课文时点击右上角书签即可加入疑难本。",
                            fontSize = 12.sp,
                            color = colors.textMuted,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(state.bookmarks, key = { "${it.entity.targetType}:${it.entity.targetId}" }) { bm ->
                    val clickable = bm.entity.targetType == "entry" || bm.entity.targetType == "passage"
                    Surface(
                        onClick = {
                            when (bm.entity.targetType) {
                                "entry" -> onOpenEntry(bm.entity.targetId)
                                "passage" -> onOpenPassage(bm.entity.targetId)
                            }
                        },
                        enabled = clickable,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(bm.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                Text(
                                    text = "收藏时间 ${bm.entity.createdAtIso.take(10)}",
                                    fontSize = 11.sp,
                                    color = colors.textMuted
                                )
                            }
                            if (clickable) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text("查看", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBox(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(radii.md),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(14.dp))
                Text(label, fontSize = 11.sp, color = colors.textMuted)
            }
            Text(
                text = value,
                style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = valueColor
            )
        }
    }
}
