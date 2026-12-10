package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.ui.viewmodel.DashboardViewModel

@Composable
fun DashboardScreen(
    onStartStudy: (mode: String, wordbookId: String?) -> Unit,
    onOpenLexicon: () -> Unit,
    onOpenPassages: () -> Unit,
    onOpenWordbooks: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    val active = state.activeSummary
    val pct = if (active != null && active.totalTargets > 0) {
        ((active.masteredCount * 100f) / active.totalTargets).toInt()
    } else {
        0
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.primary
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "文",
                            fontFamily = FontFamily.Serif,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimary
                        )
                    }
                }
                Column {
                    Text(
                        text = "SinoDrill 文言精练",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "统编版初高中一体化 · FSRS-6 记忆",
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.successBg,
                    border = BorderStroke(1.dp, colors.success.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.WifiOff,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(14.dp)
                        )
                        Text("离线可用", fontSize = 11.sp, color = colors.success, fontWeight = FontWeight.Medium)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Settings,
                            contentDescription = "设置与备份",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Active Wordbook Hero Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.lg),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.border),
            shadowElevation = 2.dp
        ) {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .padding(vertical = 16.dp)
                        .background(colors.primary, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("当前学习词书", fontSize = 12.sp, color = colors.textSecondary)
                        Surface(
                            onClick = onOpenWordbooks,
                            color = colors.surface
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("切换词书", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.primary)
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = active?.wordbook?.title ?: "加载中…",
                            fontFamily = readingFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = active?.wordbook?.description.orEmpty(),
                            fontSize = 12.sp,
                            color = colors.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "已掌握 ${active?.masteredCount ?: 0} / ${active?.totalTargets ?: 0} 义项",
                                style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                color = colors.textSecondary
                            )
                            Text(
                                text = "$pct%",
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = colors.secondary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = colors.secondary,
                            trackColor = colors.surfaceVariant,
                            strokeCap = StrokeCap.Round
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatMiniTile(
                            value = "${state.dueCount}",
                            label = "今日待复习",
                            valueColor = colors.primary,
                            modifier = Modifier.weight(1f)
                        )
                        StatMiniTile(
                            value = "${state.newCount}",
                            label = "今日新学配额",
                            valueColor = colors.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        StatMiniTile(
                            value = "${state.todayDone}",
                            label = "今日已完成",
                            valueColor = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = { onStartStudy("mixed", active?.wordbook?.wordbookId) },
                        enabled = state.totalSessionCount > 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(radii.md),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        )
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.totalSessionCount > 0) {
                                "开始今日混合刷题（${state.totalSessionCount} 题）"
                            } else {
                                "今日复习配额已全部完成"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Three Core Practice Modes
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "三大核心专项训练",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary
            )

            PracticeModeCard(
                badge = "题型一",
                badgeBg = colors.primaryContainer,
                badgeText = colors.onPrimaryContainer,
                icon = Icons.Outlined.BookmarkBorder,
                iconTint = colors.primary,
                title = "语境四选一",
                subtitle = "同词异义陷阱 + 近3次例句防重复轮换",
                onClick = { onStartStudy("context_choice", active?.wordbook?.wordbookId) }
            )
            PracticeModeCard(
                badge = "题型二",
                badgeBg = colors.secondaryContainer,
                badgeText = colors.onSecondaryContainer,
                icon = Icons.Outlined.Layers,
                iconTint = colors.secondary,
                title = "同字异句辨析",
                subtitle = "动态合成「1 课内 + 1 课外」高考王牌对照题",
                onClick = { onStartStudy("same_char_compare", active?.wordbook?.wordbookId) }
            )
            PracticeModeCard(
                badge = "题型三",
                badgeBg = colors.grammarTagBg,
                badgeText = colors.grammarTagText,
                icon = Icons.Outlined.LocalFireDepartment,
                iconTint = colors.accentSeal,
                title = "虚词与特殊句式",
                subtitle = "18虚词、倒装判断被动、词类活用与古今异义",
                onClick = { onStartStudy("grammar_drill", active?.wordbook?.wordbookId) }
            )
        }

        // Quick Links
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onOpenLexicon,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(radii.md),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = colors.accentSeal)
                    Column {
                        Text("说文小篆图谱", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Text("274 词 · 241 小篆", fontSize = 11.sp, color = colors.textMuted)
                    }
                }
            }

            Surface(
                onClick = onOpenPassages,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(radii.md),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null, tint = colors.primary)
                    Column {
                        Text("统编版课文精读", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Text("已装 ${state.installedPassagesCount} 篇 · 点字出注", fontSize = 11.sp, color = colors.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatMiniTile(
    value: String,
    label: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(radii.md),
        color = colors.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = TextStyle(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = valueColor
            )
            Text(text = label, fontSize = 11.sp, color = colors.textMuted)
        }
    }
}

@Composable
private fun PracticeModeCard(
    badge: String,
    badgeBg: androidx.compose.ui.graphics.Color,
    badgeText: androidx.compose.ui.graphics.Color,
    icon: ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        shape = RoundedCornerShape(radii.md),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(shape = RoundedCornerShape(radii.xs), color = badgeBg) {
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeText,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                Text(subtitle, fontSize = 12.sp, color = colors.textMuted)
            }
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        }
    }
}
