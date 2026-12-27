package com.sinodrill.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.ui.components.SmoothProgressBar
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.viewmodel.StatsUiState
import com.sinodrill.app.ui.viewmodel.StatsViewModel

@Composable
fun StatsScreen(
    onOpenSettings: () -> Unit,
    onOpenEntry: (entryId: String) -> Unit,
    onOpenPassage: (passageId: String) -> Unit,
    onStartRetest: (modeFilter: String) -> Unit = {},
    onStartBookmarkDrill: () -> Unit = {},
    viewModel: StatsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    StatsScreenContent(
        state = state,
        onOpenSettings = onOpenSettings,
        onOpenEntry = onOpenEntry,
        onOpenPassage = onOpenPassage,
        onStartRetest = onStartRetest,
        onStartBookmarkDrill = onStartBookmarkDrill
    )
}

@Composable
fun StatsScreenContent(
    state: StatsUiState,
    onOpenSettings: () -> Unit,
    onOpenEntry: (entryId: String) -> Unit,
    onOpenPassage: (passageId: String) -> Unit,
    onStartRetest: (modeFilter: String) -> Unit = {},
    onStartBookmarkDrill: () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val maxDayCount = (state.sevenDayCounts.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)

    var selectedTab by remember { mutableStateOf("badges") } // "badges" | "mistakes" | "diagnosis" | "bookmarks"
    var mistakeModeFilter by remember { mutableStateOf("all") } // "all" | "vocab" | "grammar" | "punctuation" | "dictation" | "translation" | "culture"
    val snackbarHostState = remember { SnackbarHostState() }
    var lastSeenUnlockedIds by remember { mutableStateOf<Set<String>?>(null) }

    LaunchedEffect(state.badges) {
        if (state.badges.isEmpty()) return@LaunchedEffect
        val currentUnlocked = state.badges.filter { it.unlocked }.map { it.badge.badgeId }.toSet()
        val prev = lastSeenUnlockedIds
        if (prev != null) {
            val newlyUnlocked = currentUnlocked - prev
            if (newlyUnlocked.isNotEmpty()) {
                val newestTitle = state.badges.firstOrNull { it.badge.badgeId in newlyUnlocked }?.badge?.title
                if (newestTitle != null) {
                    val msg = if (newlyUnlocked.size > 1) {
                        "新解锁 ${newlyUnlocked.size} 枚勋章：$newestTitle 等"
                    } else {
                        "新解锁勋章：$newestTitle"
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
        lastSeenUnlockedIds = currentUnlocked
    }

    val filteredMistakes = remember(state.mistakes, mistakeModeFilter) {
        state.mistakes.filter { m ->
            when (mistakeModeFilter) {
                "vocab" -> m.exerciseMode.wireValue in setOf("context_choice", "same_char_compare")
                "grammar" -> m.exerciseMode.wireValue == "grammar_drill"
                "punctuation" -> m.exerciseMode.wireValue == "punctuation_drill"
                "dictation" -> m.exerciseMode.wireValue == "dictation_drill"
                "translation" -> m.exerciseMode.wireValue == "translation_drill"
                "culture" -> m.exerciseMode.wireValue == "culture_drill"
                else -> true
            }
        }
    }
    val filteredActiveCount = filteredMistakes.count { it.status == "active" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "统计",
                    fontFamily = readingFont,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Surface(
                    shape = RoundedCornerShape(radii.pill),
                    color = colors.primaryContainer
                ) {
                    Text(
                        text = "勋章 ${state.unlockedBadgeCount}/${state.badges.size.takeIf { it > 0 } ?: 14}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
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
                        icon = Icons.AutoMirrored.Outlined.TrendingUp,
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
                                val reducedBar = rememberReducedMotion()
                                var barEntered by remember(d.count) { mutableStateOf(reducedBar) }
                                LaunchedEffect(d.count) {
                                    if (!reducedBar) {
                                        kotlinx.coroutines.delay(idx * 35L)
                                        barEntered = true
                                    }
                                }
                                val animatedFrac by animateFloatAsState(
                                    targetValue = if (barEntered) frac else 0.04f,
                                    animationSpec = if (reducedBar) {
                                        tween(0)
                                    } else {
                                        tween(SinoDrillMotion.EMPHASIS_MS + 80, easing = SinoDrillMotion.EasingStandard)
                                    },
                                    label = "stats_bar_$idx"
                                )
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
                                                .fillMaxHeight(animatedFrac)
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
                val tabs = listOf(
                    "badges" to "勋章墙",
                    "mistakes" to "错题本(${state.activeMistakeCount})",
                    "diagnosis" to "易错点",
                    "bookmarks" to "收藏(${state.bookmarks.size})"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { idx, (key, label) ->
                        val selected = selectedTab == key
                        SegmentedButton(
                            selected = selected,
                            onClick = { selectedTab = key },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = colors.primaryContainer,
                                activeContentColor = colors.onPrimaryContainer,
                                inactiveContainerColor = colors.surface,
                                inactiveContentColor = colors.textSecondary,
                                activeBorderColor = colors.primary.copy(alpha = 0.45f),
                                inactiveBorderColor = colors.border
                            )
                        ) {
                            Text(label, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }

            when (selectedTab) {
                "badges" -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "已解锁 ${state.unlockedBadgeCount} / ${state.badges.size.takeIf { it > 0 } ?: 14} 枚印章勋章",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary
                            )
                            val rows = state.badges.chunked(2)
                            rows.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    pair.forEach { eval ->
                                        val b = eval.badge
                                        val sealColor = when {
                                            !eval.unlocked -> colors.textMuted
                                            b.accent == "accentSeal" -> colors.accentSeal
                                            b.accent == "secondary" -> colors.secondary
                                            else -> colors.primary
                                        }
                                        Surface(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(radii.md),
                                            color = if (eval.unlocked) colors.surface else colors.surfaceVariant.copy(alpha = 0.55f),
                                            border = BorderStroke(
                                                width = if (eval.unlocked) 1.2.dp else 1.dp,
                                                color = if (eval.unlocked) sealColor.copy(alpha = 0.55f) else colors.border
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    modifier = Modifier.size(40.dp),
                                                    shape = RoundedCornerShape(radii.sm),
                                                    color = if (eval.unlocked) sealColor.copy(alpha = 0.14f) else colors.background,
                                                    border = BorderStroke(1.2.dp, sealColor.copy(alpha = if (eval.unlocked) 0.85f else 0.35f))
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Text(
                                                            text = b.sealText,
                                                            fontFamily = readingFont,
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = sealColor
                                                        )
                                                    }
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Text(
                                                        text = b.title,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (eval.unlocked) colors.textPrimary else colors.textSecondary,
                                                        maxLines = 1
                                                    )
                                                    Text(
                                                        text = "${eval.metricValue}/${b.threshold}",
                                                        style = TextStyle(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                                        color = colors.textMuted
                                                    )
                                                    SmoothProgressBar(
                                                        targetProgress = eval.progress,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(4.dp)
                                                            .clip(RoundedCornerShape(999.dp)),
                                                        color = sealColor,
                                                        trackColor = colors.surfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                "mistakes" -> {
                    item {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(end = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "all" to "全部",
                                    "vocab" to "实词",
                                    "grammar" to "虚词与句式",
                                    "punctuation" to "断句",
                                    "dictation" to "默写",
                                    "translation" to "翻译",
                                    "culture" to "常识"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = mistakeModeFilter == key,
                                        onClick = { mistakeModeFilter = key },
                                        label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = colors.secondaryContainer,
                                            selectedLabelColor = colors.onSecondaryContainer
                                        )
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(28.dp)
                                    .height(40.dp)
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, colors.background)
                                        )
                                    )
                            )
                        }
                    }

                    if (filteredActiveCount > 0) {
                        item {
                            Button(
                                onClick = { onStartRetest(mistakeModeFilter) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.md),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("一键重练活跃错题（$filteredActiveCount 题）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (filteredMistakes.isEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.md),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "该题型暂无错题记录，答错的题目会自动进入这里待重练清零。",
                                        fontSize = 12.sp,
                                        color = colors.textMuted
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredMistakes, key = { "${it.targetType}:${it.targetId}" }) { m ->
                            val isActive = m.status == "active"
                            Surface(
                                onClick = { m.entryIdForNav?.let(onOpenEntry) },
                                enabled = m.entryIdForNav != null,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.md),
                                color = colors.surface,
                                border = BorderStroke(1.dp, if (isActive) colors.error.copy(alpha = 0.4f) else colors.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(13.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Surface(
                                                shape = RoundedCornerShape(radii.xs),
                                                color = if (isActive) colors.errorBg else colors.successBg
                                            ) {
                                                Text(
                                                    text = if (isActive) "活跃" else "已消",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isActive) colors.error else colors.success,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Surface(shape = RoundedCornerShape(radii.xs), color = colors.surfaceVariant) {
                                                Text(
                                                    text = m.modeLabel,
                                                    fontSize = 10.sp,
                                                    color = colors.textSecondary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text(m.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                        }
                                        Text(m.subtitle, fontSize = 12.sp, color = colors.textMuted)
                                    }
                                    if (m.entryIdForNav != null) {
                                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                "diagnosis" -> {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(radii.lg),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("各专项正确率诊断", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                state.modeDiagnostics.forEach { d ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(d.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                            Text(
                                                text = if (d.totalCount > 0) "${d.accuracyPercent}% · 活跃错题 ${d.activeMistakeCount}" else "暂无答题",
                                                fontSize = 12.sp,
                                                color = if (d.activeMistakeCount > 0) colors.primary else colors.textMuted
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { (d.accuracyPercent / 100f).coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(7.dp)
                                                .clip(RoundedCornerShape(999.dp)),
                                            color = if (d.accuracyPercent >= 80) colors.success else colors.primary,
                                            trackColor = colors.surfaceVariant,
                                            strokeCap = StrokeCap.Round,
                                            gapSize = 0.dp,
                                            drawStopIndicator = {}
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.weakTags.isNotEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.lg),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.border)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = colors.accentSeal, modifier = Modifier.size(16.dp))
                                        Text("高频薄弱知识点", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    }
                                    state.weakTags.forEach { tag ->
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("• ${tag.label}", fontSize = 13.sp, color = colors.textPrimary)
                                            Text("累计失误 ${tag.errorCount} 次", fontSize = 12.sp, color = colors.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    val playableCount = state.playableVocabBookmarkCount
                    if (playableCount > 0) {
                        item {
                            Button(
                                onClick = onStartBookmarkDrill,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.md),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary)
                            ) {
                                Icon(Icons.Outlined.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("专项重练收藏生词（$playableCount 词）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (state.referenceOnlyBookmarkCount > 0) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.md),
                                color = colors.surfaceVariant.copy(alpha = 0.7f),
                                border = BorderStroke(1.dp, colors.border)
                            ) {
                                Text(
                                    text = "其中 ${state.referenceOnlyBookmarkCount} 项为无例句或扩展词典收藏，仅查阅 · 不入刷题队列。",
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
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
                                    text = "暂无收藏记录，刷题或精读课文点查时点击「收藏生词」即可收录到此。",
                                    fontSize = 12.sp,
                                    color = colors.textMuted,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        items(state.bookmarks, key = { "${it.entity.targetType}:${it.entity.targetId}" }) { bm ->
                            val navEntry = bm.entryIdForNav
                            val isPassage = bm.entity.targetType == "passage"
                            val clickable = navEntry != null || isPassage
                            Surface(
                                onClick = {
                                    if (navEntry != null) onOpenEntry(navEntry)
                                    else if (isPassage) onOpenPassage(bm.entity.targetId)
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
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(bm.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                            if (bm.isReferenceOnly) {
                                                Surface(shape = RoundedCornerShape(radii.xs), color = colors.surfaceVariant) {
                                                    Text(
                                                        text = "仅查阅 · 不入刷题队列",
                                                        fontSize = 9.sp,
                                                        color = colors.textMuted,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        val subText = listOfNotNull(
                                            bm.subtitle,
                                            "收藏于 ${bm.entity.createdAtIso.take(10)}"
                                        ).joinToString(" · ")
                                        Text(subText, fontSize = 11.sp, color = colors.textMuted)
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
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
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
