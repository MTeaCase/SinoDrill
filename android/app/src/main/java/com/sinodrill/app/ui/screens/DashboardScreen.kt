package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.ExamScopeFilter
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.core.theme.sinoDrillSliderColors
import com.sinodrill.app.ui.components.AnimatedIntText
import com.sinodrill.app.ui.components.ExamScopeSheet
import com.sinodrill.app.ui.components.SmoothProgressBar
import com.sinodrill.app.ui.components.StaggeredReveal
import com.sinodrill.app.ui.components.pressScale
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.viewmodel.DashboardUiState
import com.sinodrill.app.ui.viewmodel.DashboardViewModel

@Composable
fun DashboardScreen(
    onStartStudy: (mode: String, wordbookId: String?, includeMixedModules: Boolean) -> Unit,
    onOpenWordbooks: () -> Unit,
    onOpenProfile: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    DashboardScreenContent(
        state = state,
        onSelectPracticeTab = viewModel::selectPracticeTab,
        onStartStudy = onStartStudy,
        onOpenWordbooks = onOpenWordbooks,
        onOpenProfile = onOpenProfile,
        onSetDailyNewLimit = viewModel::setDailyNewLimit,
        onSetDailyReviewLimit = viewModel::setDailyReviewLimit,
        onSetDailyMixedExamPerMode = viewModel::setDailyMixedExamPerMode,
        onToggleMixedModule = viewModel::toggleMixedModule,
        onSetExamScope = viewModel::setExamScope,
        onDownloadExtraExamV2 = viewModel::downloadExtraExamV2
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreenContent(
    state: DashboardUiState,
    onSelectPracticeTab: (String) -> Unit = {},
    onStartStudy: (mode: String, wordbookId: String?, includeMixedModules: Boolean) -> Unit,
    onOpenWordbooks: () -> Unit,
    onOpenProfile: () -> Unit,
    onSetDailyNewLimit: (Int) -> Unit = {},
    onSetDailyReviewLimit: (Int) -> Unit = {},
    onSetDailyMixedExamPerMode: (Int) -> Unit = {},
    onToggleMixedModule: (String) -> Unit = {},
    onSetExamScope: (String, ExamScopePref) -> Unit = { _, _ -> },
    onDownloadExtraExamV2: () -> Unit = {},
    initialQuotaSheetOpen: Boolean = false
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val segColorSpec = tween<Color>(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)

    var showQuotaSheet by remember { mutableStateOf(initialQuotaSheetOpen) }
    var editingScopeMode by remember { mutableStateOf<ExerciseMode?>(null) }

    val active = state.activeSummary
    val activeStage = active?.wordbook?.stage ?: "senior"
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
        // Header (no top-right settings gear in v1.3.0 — moved to Profile tab 我的)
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
                    color = colors.accentSeal
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "文",
                            fontFamily = FontFamily.Serif,
                            fontSize = 19.sp,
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
                        text = "初高中一体 · 智能复习计划",
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                }
            }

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
        }

        // Top Segmented Toggle: 综合模式 | 专项练习
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.md),
            color = colors.surfaceVariant
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("mixed" to "综合模式", "special" to "专项练习").forEach { (key, label) ->
                    val selected = state.practiceTab == key
                    val pillColor by animateColorAsState(if (selected) colors.surfaceElevated else Color.Transparent, segColorSpec, label = "dash_tab_bg")
                    val textColor by animateColorAsState(if (selected) colors.primary else colors.textSecondary, segColorSpec, label = "dash_tab_fg")
                    Surface(
                        onClick = {
                            if (!selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectPracticeTab(key)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(radii.sm),
                        color = pillColor,
                        border = if (selected) BorderStroke(1.dp, colors.border) else null,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = textColor
                            )
                        }
                    }
                }
            }
        }

        // Learn -> Practice Next-Day Reminder Banner
        if (state.yesterdayLearnDueCount > 0) {
            Surface(
                onClick = { onStartStudy("mixed", active?.wordbook?.wordbookId, true) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                color = colors.primaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "昨天新学了 ${state.yesterdayLearnDueCount} 个内容，今天来巩固一下",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                }
            }
        }

        AnimatedContent(
            targetState = state.practiceTab,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    val forward = targetState == "special"
                    (slideInHorizontally(tween(SinoDrillMotion.NORMAL_MS, easing = SinoDrillMotion.EasingStandard)) {
                        if (forward) it / 8 else -it / 8
                    } + fadeIn(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))) togetherWith
                        (slideOutHorizontally(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)) {
                            if (forward) -it / 10 else it / 10
                        } + fadeOut(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)))
                }
            },
            label = "dashboard_practice_tab"
        ) { currentPracticeTab ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (currentPracticeTab == "mixed") {
            // Active Wordbook Hero Card
            StaggeredReveal(offsetYPx = 16) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radii.lg))
                        .drawBehind {
                            drawRect(
                                color = colors.primary,
                                size = Size(4.dp.toPx(), size.height)
                            )
                        }
                        .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("当前在学词书", fontSize = 12.sp, color = colors.textMuted)
                            Surface(
                                onClick = onOpenWordbooks,
                                shape = RoundedCornerShape(radii.pill),
                                color = colors.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("切换词书 / 专项书架", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.onPrimaryContainer)
                                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(14.dp))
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
                                AnimatedIntText(
                                    value = pct,
                                    suffix = "%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.secondary
                                )
                            }
                            SmoothProgressBar(
                                targetProgress = (pct / 100f).coerceIn(0f, 1f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = colors.secondary,
                                trackColor = colors.surfaceVariant
                            )
                        }

                        if (state.examLabel != null && state.examCountdown != null) {
                            Surface(
                                onClick = onOpenProfile,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(radii.md),
                                color = colors.primaryContainer.copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.25f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "考试目标 · ${state.examLabel}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onPrimaryContainer
                                    )
                                    Text(
                                        text = state.examCountdown.statusLabel,
                                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                        color = colors.primary
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatMiniTile(
                                value = "${state.dueCount}",
                                label = "今日待复习",
                                valueColor = colors.primary,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            StatMiniTile(
                                value = "${state.newCount}",
                                label = "新学配额",
                                valueColor = colors.secondary,
                                showEditIcon = true,
                                onClick = { showQuotaSheet = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            StatMiniTile(
                                value = "${state.todayDone}",
                                label = "今日已完成",
                                valueColor = colors.textPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "本轮综合包含内容",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary
                            )
                            TextButton(onClick = { showQuotaSheet = true }) {
                                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("调配额", fontSize = 12.sp)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val chips = listOf(
                                Triple("vocab_core", "词书核心", true),
                                Triple("punctuation_drill", "文言断句", true),
                                Triple("dictation_drill", "名句默写", true),
                                Triple("translation_drill", "句子翻译", state.extraExamV2Installed),
                                Triple("culture_drill", "文化常识", state.extraExamV2Installed)
                            )
                            chips.forEach { (key, label, installed) ->
                                val selected = key in state.mixedSessionModules && installed
                                val displayLabel = if (!installed) "$label(待下载)" else label
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (!installed) {
                                            onDownloadExtraExamV2()
                                        } else {
                                            onToggleMixedModule(key)
                                        }
                                    },
                                    label = { Text(displayLabel, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.primaryContainer,
                                        selectedLabelColor = colors.onPrimaryContainer
                                    )
                                )
                            }
                        }

                        val ctaInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStartStudy("mixed", active?.wordbook?.wordbookId, true)
                            },
                            enabled = state.totalSessionCount > 0,
                            interactionSource = ctaInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .pressScale(ctaInteraction, 0.975f),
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
                                    "开始今天的练习（${state.totalSessionCount} 题）"
                                } else {
                                    "今日练习已全部完成"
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
        } else {
            // 专项练习: Clean 2-column compact grid (3 wordbook single modes + 4 exam specials)
            Text(
                text = "词书单题型",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompactSpecialCard(
                    badge = "语境",
                    title = "语境选义",
                    subtitle = "结合例句选出正确释义",
                    statusText = "跟随词书",
                    onClick = { onStartStudy("context_choice", active?.wordbook?.wordbookId, false) },
                    modifier = Modifier.weight(1f)
                )
                CompactSpecialCard(
                    badge = "对照",
                    title = "同字辨析",
                    subtitle = "对比两句中的同一个字",
                    statusText = "跟随词书",
                    onClick = { onStartStudy("same_char_compare", active?.wordbook?.wordbookId, false) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                CompactSpecialCard(
                    badge = "语法",
                    title = "虚词与句式",
                    subtitle = "常见虚词与特殊句式专项突破",
                    statusText = "专项词书",
                    onClick = { onStartStudy("grammar_drill", active?.wordbook?.wordbookId, false) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Text(
                text = "中高考专项",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 4.dp)
            )
            val punctPref = state.examScopes[ExerciseMode.PUNCTUATION_DRILL.wireValue] ?: ExamScopePref()
            val dictPref = state.examScopes[ExerciseMode.DICTATION_DRILL.wireValue] ?: ExamScopePref()
            val transPref = state.examScopes[ExerciseMode.TRANSLATION_DRILL.wireValue] ?: ExamScopePref()
            val cultPref = state.examScopes[ExerciseMode.CULTURE_DRILL.wireValue] ?: ExamScopePref()

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompactSpecialCard(
                    badge = "断句",
                    title = "文言断句",
                    subtitle = "已掌握 ${state.punctMasteredCount}/${state.punctDrillsCount} · 待练 ${state.punctTodayPending}",
                    statusText = "${ExamScopeFilter.formatScopePillLabel(punctPref, activeStage, ExerciseMode.PUNCTUATION_DRILL)} ▾",
                    onStatusClick = { editingScopeMode = ExerciseMode.PUNCTUATION_DRILL },
                    onClick = { onStartStudy("punctuation_drill", null, false) },
                    modifier = Modifier.weight(1f)
                )
                CompactSpecialCard(
                    badge = "默写",
                    title = "名句默写",
                    subtitle = "已掌握 ${state.dictMasteredCount}/${state.dictationDrillsCount} · 待练 ${state.dictTodayPending}",
                    statusText = "${ExamScopeFilter.formatScopePillLabel(dictPref, activeStage, ExerciseMode.DICTATION_DRILL)} ▾",
                    onStatusClick = { editingScopeMode = ExerciseMode.DICTATION_DRILL },
                    onClick = { onStartStudy("dictation_drill", null, false) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompactSpecialCard(
                    badge = if (state.extraExamV2Installed) "翻译" else "待下载",
                    title = "句子翻译",
                    subtitle = if (state.extraExamV2Installed) {
                        "已掌握 ${state.transMasteredCount}/${state.translationDrillsCount} · 待练 ${state.transTodayPending}"
                    } else {
                        "点击下载专项包"
                    },
                    statusText = if (state.extraExamV2Installed) {
                        "${ExamScopeFilter.formatScopePillLabel(transPref, activeStage, ExerciseMode.TRANSLATION_DRILL)} ▾"
                    } else {
                        "下载后可用"
                    },
                    onStatusClick = if (state.extraExamV2Installed) ({ editingScopeMode = ExerciseMode.TRANSLATION_DRILL }) else null,
                    onClick = {
                        if (state.extraExamV2Installed) {
                            onStartStudy("translation_drill", null, false)
                        } else {
                            onDownloadExtraExamV2()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                CompactSpecialCard(
                    badge = if (state.extraExamV2Installed) "常识" else "待下载",
                    title = "文化常识",
                    subtitle = if (state.extraExamV2Installed) {
                        "已掌握 ${state.cultMasteredCount}/${state.cultureDrillsCount} · 待练 ${state.cultTodayPending}"
                    } else {
                        "点击下载专项包"
                    },
                    statusText = if (state.extraExamV2Installed) {
                        "${ExamScopeFilter.formatScopePillLabel(cultPref, activeStage, ExerciseMode.CULTURE_DRILL)} ▾"
                    } else {
                        "下载后可用"
                    },
                    onStatusClick = if (state.extraExamV2Installed) ({ editingScopeMode = ExerciseMode.CULTURE_DRILL }) else null,
                    onClick = {
                        if (state.extraExamV2Installed) {
                            onStartStudy("culture_drill", null, false)
                        } else {
                            onDownloadExtraExamV2()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        }
        }

        // Active mistakes shortcut
        if (state.activeMistakeCount > 0) {
            Surface(
                onClick = { onStartStudy("mistakes", null, false) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                color = colors.errorBg.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "当前有 ${state.activeMistakeCount} 道待巩固错题",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.error
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("重练错题", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.error)
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.error, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    if (showQuotaSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQuotaSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("调节每日练习配额", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

                var draftNew by remember(state.dailyNewLimit) { mutableFloatStateOf(state.dailyNewLimit.toFloat()) }
                var draftReview by remember(state.dailyReviewLimit) { mutableFloatStateOf(state.dailyReviewLimit.toFloat()) }
                var draftPerMode by remember(state.dailyMixedExamPerMode) { mutableFloatStateOf(state.dailyMixedExamPerMode.toFloat()) }

                Column {
                    Text("每日新学上限：${draftNew.toInt()} 题", fontSize = 13.sp, color = colors.textSecondary)
                    Slider(
                        value = draftNew,
                        onValueChange = { draftNew = it },
                        onValueChangeFinished = { onSetDailyNewLimit(draftNew.toInt()) },
                        valueRange = 5f..60f,
                        colors = sinoDrillSliderColors(colors, colors.primary)
                    )
                }
                Column {
                    Text("每日复习上限：${draftReview.toInt()} 题", fontSize = 13.sp, color = colors.textSecondary)
                    Slider(
                        value = draftReview,
                        onValueChange = { draftReview = it },
                        onValueChangeFinished = { onSetDailyReviewLimit(draftReview.toInt()) },
                        valueRange = 20f..250f,
                        colors = sinoDrillSliderColors(colors, colors.primary)
                    )
                }
                Column {
                    Text("综合模式每项专项穿插：${draftPerMode.toInt()} 题", fontSize = 13.sp, color = colors.textSecondary)
                    Slider(
                        value = draftPerMode,
                        onValueChange = { draftPerMode = it },
                        onValueChangeFinished = { onSetDailyMixedExamPerMode(draftPerMode.toInt()) },
                        valueRange = 1f..15f,
                        colors = sinoDrillSliderColors(colors, colors.secondary)
                    )
                }

                HorizontalDivider(color = colors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        showQuotaSheet = false
                        onOpenProfile()
                    }) {
                        Text("更多设置 >", fontSize = 13.sp, color = colors.primary)
                    }
                    Button(
                        onClick = { showQuotaSheet = false },
                        shape = RoundedCornerShape(radii.md),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                    ) {
                        Text("完成", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    val scopeMode = editingScopeMode
    if (scopeMode != null) {
        ExamScopeSheet(
            mode = scopeMode,
            currentPref = state.examScopes[scopeMode.wireValue] ?: ExamScopePref(),
            activeWordbookStage = activeStage,
            onApply = { pref -> onSetExamScope(scopeMode.wireValue, pref) },
            onDismiss = { editingScopeMode = null }
        )
    }
}

@Composable
private fun StatMiniTile(
    value: String,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    showEditIcon: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.fillMaxSize()) {
            if (showEditIcon) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "调节配额",
                    tint = colors.secondary.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(12.dp)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                AnimatedIntText(
                    value = value.toIntOrNull() ?: 0,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = valueColor,
                    maxLines = 1
                )
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(radii.md),
            color = colors.surfaceVariant.copy(alpha = 0.65f),
            border = BorderStroke(0.8.dp, colors.border)
        ) { content() }
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(radii.md),
            color = colors.surfaceVariant.copy(alpha = 0.65f),
            border = BorderStroke(0.8.dp, colors.border.copy(alpha = 0.75f))
        ) { content() }
    }
}

@Composable
private fun CompactSpecialCard(
    badge: String,
    title: String,
    subtitle: String,
    statusText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onStatusClick: (() -> Unit)? = null
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 98.dp)
            .pressScale(interactionSource, 0.965f),
        shape = RoundedCornerShape(radii.md),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(radii.xs),
                    color = if (badge == "待下载") colors.errorBg else colors.secondaryContainer
                ) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (badge == "待下载") colors.error else colors.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                if (onStatusClick != null) {
                    Surface(
                        onClick = onStatusClick,
                        shape = RoundedCornerShape(radii.pill),
                        color = colors.surfaceVariant
                    ) {
                        Text(
                            text = statusText,
                            fontSize = 10.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                } else {
                    Text(
                        text = statusText,
                        fontSize = 10.sp,
                        color = colors.textMuted,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                color = colors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
