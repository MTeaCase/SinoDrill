package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.sinodrill.app.BuildConfig
import androidx.compose.ui.platform.testTag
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
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.core.unicode.PinyinNormalizer
import com.sinodrill.app.data.study.WordbookSummary
import com.sinodrill.app.ui.components.TextbookLabels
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
        onToggleTextbooksExpanded = viewModel::toggleTextbooksExpanded,
        onPreviewWordbook = viewModel::openWordbookPreview,
        onPreviewSearchChange = viewModel::setPreviewSearchQuery,
        onPreviewMasteryFilterChange = viewModel::setPreviewMasteryFilter,
        onDismissPreview = viewModel::dismissWordbookPreview,
        onSelectStyle = viewModel::setThemeStyle,
        onSelectColorMode = viewModel::setColorMode
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordbooksScreenContent(
    state: WordbooksUiState,
    onSelectStageFilter: (String) -> Unit,
    onSelectWordbook: (String) -> Unit,
    onStartStudy: (wordbookId: String) -> Unit,
    onInstallPack: (RegistryPackItem) -> Unit,
    onUninstallPack: (String) -> Unit,
    onInstallAllDevPacks: () -> Unit,
    onToggleTextbooksExpanded: () -> Unit = {},
    onPreviewWordbook: (WordbookSummary) -> Unit = {},
    onPreviewSearchChange: (String) -> Unit = {},
    onPreviewMasteryFilterChange: (String) -> Unit = {},
    onDismissPreview: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onSelectStyle: (ThemeStyle) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onSelectColorMode: (ColorMode) -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = LocalSinoDrillReadingFont.current
    val barColor = if (style == ThemeStyle.PAPER) colors.secondary else colors.primary

    val activeSummary = state.summaries.firstOrNull { it.wordbook.wordbookId == state.activeWordbookId }
        ?: state.summaries.firstOrNull()

    val filteredWordbooks = state.summaries.filter { s ->
        when (state.stageFilter) {
            "grammar_special" -> s.wordbook.kind == "grammar_special"
            "junior" -> s.wordbook.stage == "junior"
            else -> s.wordbook.stage == "senior"
        }
    }
    val shelfRows = filteredWordbooks.chunked(2)

    val stageTextbookPacks = when (state.stageFilter) {
        "junior" -> state.textbookPacks.filter { it.textbookVolume?.startsWith("g") == true }
        "senior" -> state.textbookPacks.filter { it.textbookVolume?.startsWith("hs_") == true }
        else -> state.textbookPacks
    }
    val downloadableSectionPacks = if (state.stageFilter == "grammar_special") {
        state.extraPacks + stageTextbookPacks
    } else {
        stageTextbookPacks + state.extraPacks
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        // Header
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
                    text = "词书书架 · 分册管理",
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
                    Text("已装 ${state.installedPackIds.size} 包", fontSize = 11.sp, color = colors.success, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("wordbooks_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Pinned Hero Card: Active Wordbook
            if (activeSummary != null) {
                item(key = "active_hero") {
                    val wb = activeSummary.wordbook
                    val pct = if (activeSummary.totalTargets > 0) {
                        ((activeSummary.masteredCount * 100f) / activeSummary.totalTargets).toInt()
                    } else 0

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.lg),
                        color = colors.surface,
                        border = BorderStroke(1.2.dp, colors.primary.copy(alpha = 0.5f)),
                        shadowElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(radii.lg))
                                .height(IntrinsicSize.Min)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(5.dp)
                                    .fillMaxHeight()
                                    .background(colors.primary)
                            )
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Outlined.BookmarkAdded, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                                        Text("当前在学", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.primary)
                                    }
                                    Surface(shape = RoundedCornerShape(radii.pill), color = colors.primaryContainer) {
                                        Text(
                                            text = "今日待复习 ${activeSummary.dueCount} 项",
                                            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                            color = colors.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = wb.title,
                                        fontFamily = readingFont,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = wb.description,
                                        fontSize = 12.sp,
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "已掌握 ${activeSummary.masteredCount} / ${activeSummary.totalTargets} 义项",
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
                                            .height(7.dp)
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
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (wb.entryIds.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = { onPreviewWordbook(activeSummary) },
                                            modifier = Modifier
                                                .weight(0.85f)
                                                .heightIn(min = 42.dp),
                                            shape = RoundedCornerShape(radii.md),
                                            border = BorderStroke(1.dp, colors.border)
                                        ) {
                                            Icon(Icons.Outlined.Visibility, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text("预览词表", fontSize = 12.sp, color = colors.textPrimary)
                                        }
                                    }
                                    Button(
                                        onClick = { onStartStudy(wb.wordbookId) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp),
                                        shape = RoundedCornerShape(radii.md),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.primary,
                                            contentColor = colors.onPrimary
                                        )
                                    ) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("继续刷题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Stage Tabs
            item(key = "stage_tabs") {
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
                            color = if (active) colors.surfaceElevated else colors.surfaceVariant,
                            border = if (active) BorderStroke(1.dp, colors.border) else null,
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

            // 2-Column Shelf Cards for Wordbooks in Active Stage
            items(shelfRows, key = { row -> row.joinToString("_") { it.wordbook.wordbookId } }) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { summary ->
                        WordbookShelfBookCard(
                            summary = summary,
                            isActive = state.activeWordbookId == summary.wordbook.wordbookId,
                            readingFont = readingFont,
                            onSelectAsActive = { onSelectWordbook(summary.wordbook.wordbookId) },
                            onPreview = { onPreviewWordbook(summary) },
                            onStartStudy = {
                                onSelectWordbook(summary.wordbook.wordbookId)
                                onStartStudy(summary.wordbook.wordbookId)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                    if (row.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            // Collapsible Stage-Filtered Textbook & Dictionary Pack Section
            item(key = "packs_header") {
                Spacer(Modifier.height(2.dp))
                Surface(
                    onClick = onToggleTextbooksExpanded,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val sectionTitle = when (state.stageFilter) {
                                "junior" -> "统编版初中分册 (${stageTextbookPacks.size} 册)"
                                "senior" -> "统编版高中分册 (${stageTextbookPacks.size} 册)"
                                else -> "扩展词典与教材分册 (${downloadableSectionPacks.size} 项)"
                            }
                            Text(
                                text = sectionTitle,
                                fontFamily = readingFont,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "按需离线下载，卸载后保留学习记录",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                        Icon(
                            imageVector = if (state.textbooksExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (state.textbooksExpanded) "收起" else "展开",
                            tint = colors.textSecondary
                        )
                    }
                }
                AnimatedVisibility(visible = BuildConfig.DEBUG && state.textbooksExpanded && state.hasLocalDevTextbooks) {
                    OutlinedButton(
                        onClick = onInstallAllDevPacks,
                        border = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .drawWithContent {
                                drawContent()
                                drawRoundRect(
                                    color = colors.primary.copy(alpha = 0.55f),
                                    cornerRadius = CornerRadius(radii.md.toPx(), radii.md.toPx()),
                                    style = Stroke(
                                        width = 1.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                    )
                                )
                            },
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

            if (state.textbooksExpanded) {
                items(downloadableSectionPacks, key = { it.packId }) { pack ->
                    val installed = pack.packId in state.installedPackIds
                    val dl = state.downloadStatuses[pack.packId]
                    val sizeLabel = UxParityHelpers.formatPackSizeLabel(pack.totalSizeBytes)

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
                                val countsLabel = UxParityHelpers.formatPackCountsSubtitle(pack.countsPreview)
                                val detailText = listOfNotNull(
                                    countsLabel.takeIf { it.isNotBlank() },
                                    sizeLabel
                                ).joinToString(" · ")
                                Text(
                                    text = detailText,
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
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.success, modifier = Modifier.size(13.dp))
                                            Text("已安装", fontSize = 11.sp, color = colors.success, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    IconButton(
                                        onClick = { onUninstallPack(pack.packId) },
                                        modifier = Modifier.size(34.dp)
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
                                    modifier = Modifier.heightIn(min = 38.dp),
                                    shape = RoundedCornerShape(radii.sm),
                                    border = BorderStroke(1.dp, colors.primary)
                                ) {
                                    Icon(Icons.Outlined.Download, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("下载", fontSize = 12.sp, color = colors.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Wordbook Vocabulary Preview Sheet
    val previewWb = state.previewWordbook
    if (previewWb != null) {
        ModalBottomSheet(
            onDismissRequest = onDismissPreview,
            containerColor = colors.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${previewWb.wordbook.title} · 词表预览",
                            fontFamily = readingFont,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "共 ${previewWb.wordbook.entryIds.size} 核心词 · ${previewWb.totalTargets} 考纲义项",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                    Button(
                        onClick = {
                            onSelectWordbook(previewWb.wordbook.wordbookId)
                            onDismissPreview()
                            onStartStudy(previewWb.wordbook.wordbookId)
                        },
                        shape = RoundedCornerShape(radii.sm)
                    ) {
                        Text("开始刷题", fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = colors.divider)

                if (state.previewLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.primary)
                    }
                } else {
                    OutlinedTextField(
                        value = state.previewSearchQuery,
                        onValueChange = onPreviewSearchChange,
                        placeholder = { Text("搜索汉字、拼音（如 ai）或释义", fontSize = 12.sp, color = colors.textMuted) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(radii.md),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "all" to "全部",
                            "mastered" to "已掌握",
                            "learning" to "学习中",
                            "new" to "未学"
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = state.previewMasteryFilter == key,
                                onClick = { onPreviewMasteryFilterChange(key) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.primaryContainer,
                                    selectedLabelColor = colors.onPrimaryContainer
                                )
                            )
                        }
                    }

                    val q = state.previewSearchQuery.trim()
                    val asciiQ = if (PinyinNormalizer.isAsciiPinyinQuery(q)) PinyinNormalizer.normalize(q).split(' ').firstOrNull().orEmpty() else ""
                    val filteredPreview = state.previewEntries.filter { row ->
                        val status = state.previewMasteryStatusByEntryId[row.entryId] ?: "new"
                        val matchesStatus = state.previewMasteryFilter == "all" || status == state.previewMasteryFilter
                        val matchesQuery = q.isEmpty() ||
                            row.char.contains(q) ||
                            row.tradForms.contains(q) ||
                            row.previewGloss.contains(q, ignoreCase = true) ||
                            row.pinyinsDisplay.contains(q, ignoreCase = true) ||
                            (asciiQ.isNotEmpty() && row.pinyinNorm.contains(asciiQ, ignoreCase = true))
                        matchesStatus && matchesQuery
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (filteredPreview.isEmpty()) {
                            item {
                                Text(
                                    text = "没有符合筛选条件的词条",
                                    fontSize = 12.sp,
                                    color = colors.textMuted,
                                    modifier = Modifier.padding(vertical = 16.dp)
                                )
                            }
                        } else {
                            items(filteredPreview, key = { it.entryId }) { row ->
                                val status = state.previewMasteryStatusByEntryId[row.entryId] ?: "new"
                                val (statusText, statusBg, statusFg) = when (status) {
                                    "mastered" -> Triple("已掌握", colors.successBg, colors.success)
                                    "learning" -> Triple("学习中", colors.primaryContainer, colors.onPrimaryContainer)
                                    else -> Triple("未学", colors.surface, colors.textMuted)
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.sm),
                                    color = colors.surfaceVariant.copy(alpha = 0.6f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = row.char,
                                            fontFamily = readingFont,
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primary
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = row.pinyinsDisplay,
                                                fontSize = 11.sp,
                                                color = colors.textSecondary
                                            )
                                            Text(
                                                text = row.previewGloss,
                                                fontSize = 12.sp,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Surface(shape = RoundedCornerShape(radii.xs), color = statusBg) {
                                                Text(
                                                    text = statusText,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = statusFg,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                            Text(
                                                text = "${row.senseCount} 义",
                                                fontSize = 10.sp,
                                                color = colors.textMuted
                                            )
                                        }
                                    }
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
private fun WordbookShelfBookCard(
    summary: WordbookSummary,
    isActive: Boolean,
    readingFont: FontFamily,
    onSelectAsActive: () -> Unit,
    onPreview: () -> Unit,
    onStartStudy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val wb = summary.wordbook
    val pct = if (summary.totalTargets > 0) {
        ((summary.masteredCount * 100f) / summary.totalTargets).toInt()
    } else 0
    val barColor = if (style == ThemeStyle.PAPER) colors.secondary else colors.primary

    Surface(
        modifier = modifier.animateContentSize(),
        shape = RoundedCornerShape(radii.md),
        color = colors.surface,
        border = BorderStroke(1.dp, if (isActive) colors.primary else colors.border),
        shadowElevation = if (isActive) 1.dp else 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(radii.xs),
                    color = if (isActive) colors.primaryContainer else colors.surfaceVariant
                ) {
                    Text(
                        text = if (wb.kind == "grammar_special") "语法专项" else "核心词书",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isActive) colors.onPrimaryContainer else colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                if (wb.entryIds.isNotEmpty()) {
                    Surface(
                        onClick = onPreview,
                        shape = RoundedCornerShape(radii.xs),
                        color = colors.surfaceVariant
                    ) {
                        Text(
                            text = "词表",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            val cleanTitle = wb.title.substringBefore("（").trim()
            val countSubtitle = wb.title.substringAfter("（", "").removeSuffix("）").trim()
            Column(modifier = Modifier.heightIn(min = 56.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = cleanTitle,
                    fontFamily = readingFont,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (countSubtitle.isNotEmpty()) {
                    Text(
                        text = countSubtitle,
                        fontSize = 11.sp,
                        color = colors.textMuted,
                        maxLines = 1
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${summary.masteredCount}/${summary.totalTargets}",
                        style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                        color = colors.textMuted
                    )
                    Text(
                        text = "$pct%",
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        color = barColor
                    )
                }
                LinearProgressIndicator(
                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = barColor,
                    trackColor = colors.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(12.dp))
                Text(
                    text = "待复习 ${summary.dueCount} 项",
                    style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                    color = colors.textSecondary
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    onClick = onSelectAsActive,
                    enabled = !isActive,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp),
                    shape = RoundedCornerShape(radii.sm),
                    color = if (isActive) colors.successBg else colors.surfaceVariant,
                    border = if (!isActive) BorderStroke(1.dp, colors.border) else null
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isActive) "在学 ✓" else "设为在学",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isActive) colors.success else colors.textPrimary
                        )
                    }
                }
                Surface(
                    onClick = onStartStudy,
                    modifier = Modifier
                        .weight(0.85f)
                        .heightIn(min = 34.dp),
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.primary
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "刷题",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onPrimary
                        )
                    }
                }
            }
        }
    }
}
