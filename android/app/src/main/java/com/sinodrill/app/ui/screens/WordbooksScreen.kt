package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.ui.components.TextbookLabels
import com.sinodrill.app.ui.components.ThemeSwitcherCard
import com.sinodrill.app.ui.viewmodel.WordbooksUiState
import com.sinodrill.app.ui.viewmodel.WordbooksViewModel

@Composable
fun WordbooksScreen(
    onStartStudy: (wordbookId: String) -> Unit,
    viewModel: WordbooksViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    WordbooksScreenContent(
        state = state,
        onSelectStageFilter = viewModel::setStageFilter,
        onSelectWordbook = viewModel::selectWordbook,
        onStartStudy = onStartStudy,
        onInstallPack = { viewModel.installPack(it) },
        onUninstallPack = viewModel::uninstallPack,
        onInstallAllDevPacks = viewModel::installAllDevTextbookPacks,
        onSelectStyle = viewModel::setThemeStyle,
        onSelectColorMode = viewModel::setColorMode
    )
}

@Composable
fun WordbooksScreenContent(
    state: WordbooksUiState,
    onSelectStageFilter: (String) -> Unit,
    onSelectWordbook: (String) -> Unit,
    onStartStudy: (wordbookId: String) -> Unit,
    onInstallPack: (RegistryPackItem) -> Unit,
    onUninstallPack: (String) -> Unit,
    onInstallAllDevPacks: () -> Unit,
    onSelectStyle: (ThemeStyle) -> Unit,
    onSelectColorMode: (ColorMode) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif

    val filteredWordbooks = state.summaries.filter { s ->
        when (state.stageFilter) {
            "grammar_special" -> s.wordbook.kind == "grammar_special"
            "junior" -> s.wordbook.stage == "junior"
            else -> s.wordbook.stage == "senior"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        // Header matching 04_wordbooks_minimal_light.png
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.LibraryBooks, contentDescription = null, tint = colors.primary)
                Text(
                    text = "词书与教材分册",
                    fontFamily = readingFont,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }
            Surface(
                shape = RoundedCornerShape(radii.pill),
                color = colors.successBg
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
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
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val tabs = listOf(
                    "junior" to "初中中考",
                    "senior" to "高中高考",
                    "grammar_special" to "语法专项"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radii.md))
                        .background(colors.surfaceVariant)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    tabs.forEach { (key, label) ->
                        val active = state.stageFilter == key
                        Surface(
                            onClick = { onSelectStageFilter(key) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp),
                            shape = RoundedCornerShape(radii.sm),
                            color = if (active) colors.surface else colors.surfaceVariant,
                            shadowElevation = if (active) 1.dp else 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) colors.primary else colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            items(filteredWordbooks, key = { it.wordbook.wordbookId }) { summary ->
                val wb = summary.wordbook
                val isActive = state.activeWordbookId == wb.wordbookId
                val pct = if (summary.totalTargets > 0) {
                    ((summary.masteredCount * 100f) / summary.totalTargets).toInt()
                } else 0
                val barColor = if (style == ThemeStyle.PAPER) colors.secondary else colors.primary

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.lg),
                    color = colors.surface,
                    border = BorderStroke(1.dp, if (isActive) colors.primary.copy(alpha = 0.55f) else colors.border),
                    shadowElevation = if (isActive) 1.dp else 0.dp
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(radii.lg))
                            .height(IntrinsicSize.Min)
                    ) {
                        if (isActive) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .fillMaxHeight()
                                    .background(colors.primary)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isActive) "当前学习词书" else "可选词书",
                                    fontSize = 12.sp,
                                    color = if (isActive) colors.primary else colors.textMuted,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Surface(shape = RoundedCornerShape(radii.pill), color = colors.primaryContainer) {
                                    Text(
                                        text = when (wb.kind) {
                                            "exam_core" -> "核心考纲 · 已内置"
                                            "grammar_special" -> "语法专项 · 已内置"
                                            else -> "统编版教材"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = wb.title,
                                    fontFamily = readingFont,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Text(wb.description, fontSize = 12.sp, color = colors.textMuted)
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "已掌握 ${summary.masteredCount} / ${summary.totalTargets}",
                                        style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                        color = colors.textSecondary
                                    )
                                    Text(
                                        text = "$pct%",
                                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                        color = barColor
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = barColor,
                                    trackColor = colors.surfaceVariant,
                                    strokeCap = StrokeCap.Round,
                                    gapSize = 0.dp,
                                    drawStopIndicator = {}
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(radii.sm),
                                    color = colors.surfaceVariant
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Schedule,
                                            contentDescription = null,
                                            tint = colors.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "FSRS 今日待复习 ${summary.dueCount} 项",
                                            style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        onSelectWordbook(wb.wordbookId)
                                        onStartStudy(wb.wordbookId)
                                    },
                                    shape = RoundedCornerShape(radii.md),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary
                                    )
                                ) {
                                    Text("继续刷题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "统编版教材分册扩展包",
                        fontFamily = readingFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "共 ${state.textbookPacks.size} 册 · 按需离线下载",
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                }
                if (state.hasLocalDevTextbooks) {
                    OutlinedButton(
                        onClick = onInstallAllDevPacks,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        shape = RoundedCornerShape(radii.md)
                    ) {
                        Text("开发模式：本地导入测试全部 11 册统编分包", fontSize = 12.sp, color = colors.primary)
                    }
                }
                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        fontSize = 12.sp,
                        color = colors.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            items(state.textbookPacks, key = { it.packId }) { pack ->
                val installed = pack.packId in state.installedPackIds
                val dl = state.downloadStatuses[pack.packId]
                val sizeLabel = if (pack.totalSizeBytes >= 1024 * 1024) {
                    String.format("%.2f MB", pack.totalSizeBytes / (1024.0 * 1024.0))
                } else {
                    "${(pack.totalSizeBytes / 1024L).coerceAtLeast(1L)} KB"
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = pack.textbookVolume?.let { TextbookLabels.fullLabel(it) } ?: pack.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${pack.countsPreview?.passages ?: 0} 篇精读 · $sizeLabel",
                                fontSize = 12.sp,
                                color = colors.textMuted
                            )
                            if (dl?.error != null) {
                                Text(dl.error, fontSize = 11.sp, color = colors.error)
                            }
                        }

                        if (installed) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(shape = RoundedCornerShape(radii.pill), color = colors.successBg) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.success, modifier = Modifier.size(14.dp))
                                        Text("已安装", fontSize = 11.sp, color = colors.success, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                IconButton(
                                    onClick = { onUninstallPack(pack.packId) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "卸载", tint = colors.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        } else if (dl?.isRunning == true) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                                Text(
                                    text = "${dl.completedShards}/${dl.totalShards.coerceAtLeast(1)}",
                                    fontSize = 11.sp,
                                    color = colors.primary
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onInstallPack(pack) },
                                modifier = Modifier.heightIn(min = 40.dp),
                                shape = RoundedCornerShape(radii.sm),
                                border = BorderStroke(1.dp, colors.primary)
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("下载 $sizeLabel", fontSize = 12.sp, color = colors.primary)
                            }
                        }
                    }
                }
            }

            item {
                ThemeSwitcherCard(
                    themeStyle = state.themeStyle,
                    colorMode = state.colorMode,
                    onSelectStyle = onSelectStyle,
                    onSelectColorMode = onSelectColorMode
                )
            }
        }
    }
}
