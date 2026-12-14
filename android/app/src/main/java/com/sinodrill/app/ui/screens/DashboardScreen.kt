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
import androidx.compose.foundation.shape.CircleShape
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
import com.sinodrill.app.ui.viewmodel.DashboardUiState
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

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    DashboardScreenContent(
        state = state,
        onStartStudy = onStartStudy,
        onOpenLexicon = onOpenLexicon,
        onOpenPassages = onOpenPassages,
        onOpenWordbooks = onOpenWordbooks,
        onOpenSettings = onOpenSettings
    )
}

@Composable
fun DashboardScreenContent(
    state: DashboardUiState,
    onStartStudy: (mode: String, wordbookId: String?) -> Unit,
    onOpenLexicon: () -> Unit,
    onOpenPassages: () -> Unit,
    onOpenWordbooks: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif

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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.accentSeal,
                    shadowElevation = 1.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "文",
                            fontFamily = FontFamily.Serif,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimary
                        )
                    }
                }
                Column {
                    Text(
                        text = "SinoDrill 文言精练",
                        fontFamily = readingFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "初高中一体化 · FSRS-6 智能复习",
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(radii.pill),
                    color = colors.successBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(colors.success, CircleShape)
                        )
                        Text("离线可用", fontSize = 11.sp, color = colors.success, fontWeight = FontWeight.SemiBold)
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
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(radii.lg))
                    .height(IntrinsicSize.Min)
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(colors.primary)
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
                        Text("当前学习词书", fontSize = 12.sp, color = colors.textMuted)
                        Surface(
                            onClick = onOpenWordbooks,
                            shape = RoundedCornerShape(radii.pill),
                            color = colors.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("切换词书", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.onPrimaryContainer)
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = active?.wordbook?.title ?: "加载中…",
                            fontFamily = readingFont,
                            fontSize = 21.sp,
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
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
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
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp,
                            drawStopIndicator = {}
                        )
                    }

                    if (state.examLabel != null && state.examCountdown != null) {
                        val cd = state.examCountdown
                        Surface(
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(radii.md),
                            color = colors.primaryContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.28f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "目标冲刺 · ${state.examLabel}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer
                                )
                                Text(
                                    text = cd.statusLabel,
                                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                    color = colors.primary
                                )
                            }
                        }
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

        // Core Wordbook Practice Modes
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "词书核心刷题",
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
                subtitle = "18 虚词、倒装判断被动、词类活用与古今异义",
                onClick = { onStartStudy("grammar_drill", active?.wordbook?.wordbookId) }
            )
        }

        // Exam Special Breakthrough (Punctuation & Dictation + Mistake Retest)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "中高考专项突破",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary
            )

            val punctTotal = state.punctDrillsCount.takeIf { it > 0 } ?: 250
            val dictTotal = state.dictationDrillsCount.takeIf { it > 0 } ?: 300
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = { onStartStudy("punctuation_drill", null) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(shape = RoundedCornerShape(radii.xs), color = colors.secondaryContainer) {
                                Text("新高考", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.onSecondaryContainer, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                            Text(
                                text = "待练 ${state.punctTodayPending} 题",
                                style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = colors.secondary
                            )
                        }
                        Text("文言断句", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text(
                            text = "已掌握 ${state.punctMasteredCount}/$punctTotal · 自由/涂卡",
                            style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    onClick = { onStartStudy("dictation_drill", null) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(shape = RoundedCornerShape(radii.xs), color = colors.primaryContainer) {
                                Text("名篇名句", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                            Text(
                                text = "待练 ${state.dictTodayPending} 题",
                                style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = colors.primary
                            )
                        }
                        Text("情景默写", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text(
                            text = "已掌握 ${state.dictMasteredCount}/$dictTotal · 挖空/盲写",
                            style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (state.activeMistakeCount > 0) {
                Surface(
                    onClick = { onStartStudy("mistakes", null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.errorBg.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "当前有 ${state.activeMistakeCount} 条待清零活跃错题",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.error
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("一键重练", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.error)
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.error, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // Quick Links
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onOpenLexicon,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp),
                shape = RoundedCornerShape(radii.md),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(radii.sm),
                        color = colors.primaryContainer,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = colors.accentSeal, modifier = Modifier.size(18.dp))
                        }
                    }
                    Column {
                        Text("说文小篆图谱", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Text("274 词 · 241 小篆", fontSize = 11.sp, color = colors.textMuted)
                    }
                }
            }

            Surface(
                onClick = onOpenPassages,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp),
                shape = RoundedCornerShape(radii.md),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(radii.sm),
                        color = colors.secondaryContainer,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Description, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Column {
                        Text("统编版课文精读", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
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
        color = colors.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = TextStyle(
                    fontSize = 19.sp,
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
            .heightIn(min = 58.dp),
        shape = RoundedCornerShape(radii.md),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = colors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}
