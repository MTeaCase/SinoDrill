package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.data.pack.PackDownloadStatus
import com.sinodrill.app.data.study.LexiconScopeCounts
import com.sinodrill.app.ui.components.SealGlyphCanvas
import com.sinodrill.app.ui.viewmodel.LexiconItemSummary
import com.sinodrill.app.ui.viewmodel.LexiconViewModel
import java.text.NumberFormat
import java.util.Locale

@Composable
fun LexiconScreen(
    onOpenEntry: (entryId: String) -> Unit,
    viewModel: LexiconViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LexiconScreenContent(
        items = state.items,
        query = state.query,
        category = state.category,
        scope = state.scope,
        counts = state.counts,
        extraDictPack = state.extraDictPack,
        isExtraDictInstalled = state.isExtraDictInstalled,
        extraDictDownload = state.extraDictDownload,
        recentSearches = state.recentSearches,
        errorMessage = state.errorMessage,
        hasMore = state.hasMore,
        isLoadingMore = state.isLoadingMore,
        onQueryChange = viewModel::setQuery,
        onSelectCategory = viewModel::setCategory,
        onSelectScope = viewModel::setScope,
        onInstallExtraDict = viewModel::installExtraDict,
        onUninstallExtraDict = viewModel::uninstallExtraDict,
        onClearSearchHistory = viewModel::clearSearchHistory,
        onLoadMore = viewModel::loadNextPage,
        onOpenEntry = { eid ->
            viewModel.recordCurrentQueryIfNeeded()
            onOpenEntry(eid)
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LexiconScreenContent(
    items: List<LexiconItemSummary>,
    query: String,
    category: String,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onOpenEntry: (entryId: String) -> Unit,
    scope: String = "all",
    counts: LexiconScopeCounts = LexiconScopeCounts(total = items.size, core = items.count { it.sourceTier == 0 }, textbook = items.count { it.hasTextbookAlign }),
    extraDictPack: RegistryPackItem? = null,
    isExtraDictInstalled: Boolean = false,
    extraDictDownload: PackDownloadStatus? = null,
    recentSearches: List<String> = emptyList(),
    errorMessage: String? = null,
    hasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    onSelectScope: (String) -> Unit = {},
    onInstallExtraDict: () -> Unit = {},
    onUninstallExtraDict: () -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    onLoadMore: () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif
    var confirmUninstallExtra by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        Icons.Outlined.AccountTree,
                        contentDescription = null,
                        tint = colors.accentSeal,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (isExtraDictInstalled) "说文全库 · 字源词典" else "说文小篆 · 字源词典",
                        fontFamily = readingFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }
                Surface(shape = RoundedCornerShape(radii.pill), color = colors.surfaceVariant) {
                    val badgeLabel = if (query.isBlank()) {
                        "共 ${counts.total.coerceAtLeast(items.size)} 词条"
                    } else {
                        "命中 ${items.size} 条"
                    }
                    Text(
                        text = badgeLabel,
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        "字头 / 无声调拼音(yue) / 部首 / 释义 / 篇名",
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
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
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

            // Source Scope Filter Row (全部 / 考纲精讲 / 教材注释 / 说文全库)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val scopeTabs = listOf(
                    "all" to "全部(${counts.total.coerceAtLeast(items.size)})",
                    "core" to "考纲(${counts.core})",
                    "textbook" to "教材(${counts.textbook})",
                    "shuowen" to "说文全库"
                )
                scopeTabs.forEach { (key, label) ->
                    val active = scope == key
                    Surface(
                        onClick = { onSelectScope(key) },
                        modifier = Modifier.heightIn(min = 34.dp),
                        shape = RoundedCornerShape(radii.pill),
                        color = if (active) colors.primaryContainer else colors.surface,
                        border = BorderStroke(
                            1.dp,
                            if (active) colors.primary.copy(alpha = 0.55f) else colors.border
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
                            Text(
                                text = label,
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (active) colors.onPrimaryContainer else colors.textSecondary
                            )
                        }
                    }
                }
            }

            // Category Filter Chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "all" to "全词性",
                    "shici" to "实词",
                    "xuci" to "虚词",
                    "compound" to "复音词"
                ).forEach { (key, label) ->
                    val active = category == key
                    Surface(
                        onClick = { onSelectCategory(key) },
                        modifier = Modifier.heightIn(min = 32.dp),
                        shape = RoundedCornerShape(radii.sm),
                        color = if (active) colors.secondaryContainer else colors.surfaceVariant,
                        border = if (active) BorderStroke(1.dp, colors.secondary.copy(alpha = 0.45f)) else null
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) colors.onSecondaryContainer else colors.textSecondary
                            )
                        }
                    }
                }
            }
        }

        val listState = rememberLazyListState()
        LaunchedEffect(listState, items.size, hasMore, isLoadingMore) {
            if (!hasMore || isLoadingMore) return@LaunchedEffect
            snapshotFlow {
                val layoutInfo = listState.layoutInfo
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                val total = layoutInfo.totalItemsCount
                total > 0 && lastVisible >= total - 8
            }
                .distinctUntilChanged()
                .collect { nearEnd ->
                    if (nearEnd && hasMore && !isLoadingMore) {
                        onLoadMore()
                    }
                }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (query.isBlank() && extraDictPack != null) {
                item(key = "extra_dict_banner") {
                    ExtraDictionaryBannerCard(
                        pack = extraDictPack,
                        installed = isExtraDictInstalled,
                        downloadStatus = extraDictDownload,
                        totalLexiconCount = counts.total,
                        errorMessage = errorMessage,
                        onInstall = onInstallExtraDict,
                        onRequestUninstall = { confirmUninstallExtra = true }
                    )
                }
            }

            if (query.isBlank() && recentSearches.isNotEmpty()) {
                item(key = "recent_searches") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Outlined.History, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(14.dp))
                                Text("最近查词", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.textSecondary)
                            }
                            TextButton(
                                onClick = onClearSearchHistory,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("清空", fontSize = 11.sp, color = colors.textMuted)
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            recentSearches.forEach { term ->
                                Surface(
                                    onClick = { onQueryChange(term) },
                                    shape = RoundedCornerShape(radii.pill),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Text(
                                        text = term,
                                        fontSize = 12.sp,
                                        color = colors.textPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (items.isEmpty()) {
                item(key = "empty_state") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (query.isBlank()) "暂无匹配词条" else "未找到与「$query」匹配的词条",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            if (!isExtraDictInstalled && extraDictPack != null) {
                                val dynamicTotal = extraDictPack.countsPreview?.entries?.takeIf { it > 0 }?.let {
                                    "${NumberFormat.getIntegerInstance(Locale.US).format(it)} 词条"
                                } ?: "万余词条"
                                Text(
                                    text = "下载「《说文解字》全库扩展词典」后可扩充至 $dynamicTotal 全库查词。",
                                    fontSize = 12.sp,
                                    color = colors.textMuted
                                )
                            }
                        }
                    }
                }
            } else {
                items(items, key = { it.entry.entryId }) { item ->
                    Surface(
                        onClick = { onOpenEntry(item.entry.entryId) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SealGlyphCanvas(
                                glyphKey = item.primarySealKey,
                                tradForm = item.primaryTradForm,
                                pathD = item.primarySealPathD,
                                size = 48.dp
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = item.entry.char,
                                        fontFamily = readingFont,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    val tradTag = item.tradFormsLabel.takeIf { it.isNotBlank() && it != item.entry.char }
                                    if (tradTag != null) {
                                        Surface(
                                            shape = RoundedCornerShape(radii.xs),
                                            color = colors.grammarTagBg
                                        ) {
                                            Text(
                                                text = "正体：$tradTag",
                                                fontSize = 10.sp,
                                                color = colors.grammarTagText,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.pinyins.joinToString(" · "),
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                Text(
                                    text = item.previewGlosses.joinToString("；").ifBlank { "点击查看字源与义项" },
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = colors.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val (tierLabel, tierBg, tierFg) = when {
                                    item.sourceTier == 0 -> Triple("考纲", colors.secondaryContainer, colors.onSecondaryContainer)
                                    item.hasTextbookAlign -> Triple("教材", colors.primaryContainer, colors.onPrimaryContainer)
                                    else -> Triple("说文", colors.surfaceVariant, colors.textSecondary)
                                }
                                Surface(shape = RoundedCornerShape(radii.pill), color = tierBg) {
                                    Text(
                                        text = if (item.sourceTier == 0) {
                                            "$tierLabel ${item.masteredSenses}/${item.totalSenses}"
                                        } else {
                                            "$tierLabel · ${item.totalSenses}义"
                                        },
                                        style = TextStyle(fontSize = 10.sp, fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold),
                                        color = tierFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (isLoadingMore) {
                    item(key = "loading_more_footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = colors.primary
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmUninstallExtra) {
        AlertDialog(
            onDismissRequest = { confirmUninstallExtra = false },
            title = { Text("卸载《说文》全库扩展词典？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = { Text("卸载后将释放约 14 MB 本地存储，核心 274 考纲词库与您的学习进度、收藏记录均完全保留，随时可重新下载。", fontSize = 13.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUninstallExtra = false
                        onUninstallExtraDict()
                    }
                ) {
                    Text("确认卸载", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstallExtra = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun ExtraDictionaryBannerCard(
    pack: RegistryPackItem,
    installed: Boolean,
    downloadStatus: PackDownloadStatus?,
    totalLexiconCount: Int,
    errorMessage: String?,
    onInstall: () -> Unit,
    onRequestUninstall: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val sizeMb = String.format(java.util.Locale.US, "%.1f MB", pack.totalSizeBytes / (1024.0 * 1024.0))

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(radii.md),
        color = if (installed) colors.successBg.copy(alpha = 0.55f) else colors.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(
            1.dp,
            if (installed) colors.success.copy(alpha = 0.35f) else colors.primary.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (installed) Icons.Outlined.CheckCircle else Icons.Outlined.CloudDownload,
                contentDescription = null,
                tint = if (installed) colors.success else colors.primary,
                modifier = Modifier.size(20.dp)
            )
            val dynamicEntries = pack.countsPreview?.entries?.takeIf { it > 0 }?.let {
                "${NumberFormat.getIntegerInstance(Locale.US).format(it)} 词条"
            } ?: "万余词条"
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (installed) {
                        "已启用《说文》全库（共 ${NumberFormat.getIntegerInstance(Locale.US).format(totalLexiconCount)} 词条）"
                    } else {
                        "《说文》全库（+$dynamicEntries）"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Text(
                    text = if (installed) {
                        "含万余说文反切/段注与 11 册教材注释聚合，不干扰考纲刷题"
                    } else {
                        "按需下载 ($sizeMb)，支持万字秒查与点字即查，不污染刷题队列"
                    },
                    fontSize = 11.sp,
                    color = colors.textSecondary
                )
                val err = downloadStatus?.error ?: errorMessage
                if (err != null) {
                    Text(text = err, fontSize = 11.sp, color = colors.error)
                }
            }
            if (installed) {
                IconButton(onClick = onRequestUninstall, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "卸载扩展词典",
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (downloadStatus?.isRunning == true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                    Text(
                        text = "${downloadStatus.completedShards}/${downloadStatus.totalShards.coerceAtLeast(1)}",
                        fontSize = 11.sp,
                        color = colors.primary
                    )
                }
            } else {
                Surface(
                    onClick = onInstall,
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.primary
                ) {
                    Text(
                        text = "下载全库",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}
