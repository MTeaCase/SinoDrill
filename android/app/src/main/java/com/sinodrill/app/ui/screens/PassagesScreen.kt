package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import com.sinodrill.app.BuildConfig
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.ui.components.TextbookLabels
import com.sinodrill.app.ui.viewmodel.PassagesUiState
import com.sinodrill.app.ui.viewmodel.PassagesViewModel

@Composable
fun PassagesScreen(
    onOpenPassage: (passageId: String) -> Unit,
    onOpenWordbooks: () -> Unit,
    embeddedInLearn: Boolean = false,
    viewModel: PassagesViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    PassagesScreenContent(
        state = state,
        onSelectStageTab = viewModel::setStageTab,
        onOpenPassage = onOpenPassage,
        onOpenWordbooks = onOpenWordbooks,
        onInstallPack = viewModel::installTextbookPack,
        onInstallAllDevPacks = viewModel::installAllDevTextbookPacks,
        onSelectVolumeFilter = viewModel::setVolumeFilter,
        onSearchQueryChange = viewModel::setSearchQuery,
        embeddedInLearn = embeddedInLearn
    )
}

@Composable
fun PassagesScreenContent(
    state: PassagesUiState,
    onSelectStageTab: (String) -> Unit,
    onOpenPassage: (passageId: String) -> Unit,
    onOpenWordbooks: () -> Unit,
    onInstallPack: (RegistryPackItem) -> Unit,
    onInstallAllDevPacks: () -> Unit,
    onSelectVolumeFilter: (String) -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    embeddedInLearn: Boolean = false
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    var filtersExpanded by rememberSaveable { mutableStateOf(false) }

    val missingPacks = state.textbookPacks.filter { it.packId !in state.installedPackIds }
    val volumeChips = buildList {
        add("all" to "全部")
        if (state.stageTab != "senior") {
            add("g7a" to "七上")
            add("g7b" to "七下")
            add("g8a" to "八上")
            add("g8b" to "八下")
            add("g9a" to "九上")
            add("g9b" to "九下")
        }
        if (state.stageTab != "junior") {
            add("hs_req1" to "必修上")
            add("hs_req2" to "必修下")
            add("hs_opt1" to "选必上")
            add("hs_opt2" to "选必中")
            add("hs_opt3" to "选必下")
        }
    }

    val stageLabel = when (state.stageTab) {
        "junior" -> "初中"
        "senior" -> "高中"
        else -> "全部学段"
    }
    val volumeLabel = volumeChips.firstOrNull { it.first == state.volumeFilter }?.second ?: "全部"
    val hasActiveFilter = state.stageTab != "all" || state.volumeFilter != "all"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .then(if (embeddedInLearn) Modifier else Modifier.statusBarsPadding())
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "统编版初高中课文精读",
                        fontFamily = readingFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(radii.pill),
                    color = colors.surfaceVariant
                ) {
                    Text(
                        text = "已装 ${state.passages.size} 篇",
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        "搜索篇名、作者或朝代（如：苏轼）",
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = colors.textMuted
                    )
                },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.textMuted)
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "清空", tint = colors.textMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(radii.md),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface,
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.border,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // Collapsible Stage & Volume Filter Bar (collapsed by default)
            Surface(
                onClick = { filtersExpanded = !filtersExpanded },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                color = if (hasActiveFilter) colors.primaryContainer.copy(alpha = 0.55f) else colors.surface,
                border = BorderStroke(
                    1.dp,
                    if (hasActiveFilter) colors.primary.copy(alpha = 0.4f) else colors.border
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = null,
                            tint = if (hasActiveFilter) colors.primary else colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "选段筛选：$stageLabel · $volumeLabel",
                            fontSize = 12.sp,
                            fontWeight = if (hasActiveFilter) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (hasActiveFilter) colors.onPrimaryContainer else colors.textSecondary
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (filtersExpanded) "收起" else "展开",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                        Icon(
                            imageVector = if (filtersExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (filtersExpanded) "收起筛选" else "展开筛选",
                            tint = colors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = filtersExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Stage Tabs
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "all" to "全部学段",
                            "junior" to "初中七—九年级",
                            "senior" to "高中必修/选必"
                        ).forEach { (key, label) ->
                            val active = state.stageTab == key
                            Surface(
                                onClick = { onSelectStageTab(key) },
                                modifier = Modifier.heightIn(min = 34.dp),
                                shape = RoundedCornerShape(radii.pill),
                                color = if (active) colors.primaryContainer else colors.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) colors.primary.copy(alpha = 0.5f) else colors.border
                                )
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) colors.onPrimaryContainer else colors.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    // Volume Pills Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        volumeChips.forEach { (vol, label) ->
                            val active = state.volumeFilter == vol
                            Surface(
                                onClick = { onSelectVolumeFilter(vol) },
                                shape = RoundedCornerShape(radii.sm),
                                color = if (active) colors.secondaryContainer else colors.surfaceVariant,
                                border = if (active) BorderStroke(1.dp, colors.secondary.copy(alpha = 0.45f)) else null
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) colors.onSecondaryContainer else colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val lastRead = state.lastReadPassage
            if (lastRead != null && state.searchQuery.isBlank()) {
                item(key = "continue_reading") {
                    Surface(
                        onClick = { onOpenPassage(lastRead.passageId) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.primaryContainer.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Outlined.HistoryEdu,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("继续上次精读", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                                Text(
                                    text = "《${lastRead.title}》 · ${lastRead.author} · ${TextbookLabels.shortLabel(lastRead.textbookVolume)}",
                                    fontFamily = readingFont,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.primary)
                        }
                    }
                }
            }

            if (state.passages.isEmpty()) {
                item(key = "empty_passages") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.lg),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(radii.md),
                                color = colors.primaryContainer,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.MenuBook,
                                        contentDescription = null,
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) {
                                        "未找到匹配「${state.searchQuery}」的课文"
                                    } else {
                                        "尚未安装该学段/册次课文分册"
                                    },
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "可在下方按册下载统编版课文包（全 11 册共 101 篇原文 + 5,590 条课下注释）。",
                                    fontSize = 12.sp,
                                    color = colors.textMuted
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.passages, key = { it.passageId }) { p ->
                    val annotationCount = p.paragraphs.sumOf { it.annotations.size }
                    Surface(
                        onClick = { onOpenPassage(p.passageId) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = p.title,
                                        fontFamily = readingFont,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.surfaceVariant
                                    ) {
                                        Text(
                                            text = TextbookLabels.shortLabel(p.textbookVolume),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.textSecondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${p.dynasty} · ${p.author} · ${p.paragraphs.size} 段 · $annotationCount 条注释",
                                    fontSize = 12.sp,
                                    color = colors.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted)
                        }
                    }
                }
            }

            if (missingPacks.isNotEmpty()) {
                item(key = "missing_header") {
                    Spacer(Modifier.heightIn(min = 4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "按需下载统编版分册（${missingPacks.size} 册）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textSecondary
                        )
                        Surface(
                            onClick = onOpenWordbooks,
                            color = colors.background,
                            shape = RoundedCornerShape(radii.xs)
                        ) {
                            Text(
                                text = "分册管理 >",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.primary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (BuildConfig.DEBUG && state.hasLocalDevTextbooks) {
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
                            Text("开发模式：一键导入本地全部 11 册课文", fontSize = 12.sp, color = colors.primary)
                        }
                    }
                }

                items(missingPacks, key = { it.packId }) { pack ->
                    val sizeLabel = if (pack.totalSizeBytes >= 1024 * 1024) {
                        String.format(java.util.Locale.US, "%.2f MB", pack.totalSizeBytes / (1024.0 * 1024.0))
                    } else {
                        "${(pack.totalSizeBytes / 1024L).coerceAtLeast(1L)} KB"
                    }
                    val dl = state.downloadStatuses[pack.packId]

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
                                    Text(text = dl.error, fontSize = 11.sp, color = colors.error)
                                }
                            }
                            if (dl?.isRunning == true) {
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
}
