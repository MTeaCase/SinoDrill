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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.ui.components.ExtraExamV2DownloadCard
import com.sinodrill.app.ui.components.RubySentence
import com.sinodrill.app.ui.components.SealGlyphCanvas
import com.sinodrill.app.ui.components.SmoothProgressBar
import com.sinodrill.app.ui.components.pressScale
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.viewmodel.LearnUiState
import com.sinodrill.app.ui.viewmodel.LearnViewModel

@Composable
fun LearnScreen(
    onOpenPassage: (passageId: String) -> Unit,
    onOpenWordbooks: () -> Unit,
    onStartWarmup: (mode: String, targetIds: List<String>) -> Unit,
    viewModel: LearnViewModel = hiltViewModel()
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    LearnScreenContent(
        state = state,
        onSelectSubTab = viewModel::selectSubTab,
        onVocabLearnAction = viewModel::learnVocabAction,
        onStartNextVocabGroup = viewModel::startNextVocabGroup,
        onOpenCultureCategory = viewModel::openCultureCategory,
        onCloseCultureCategory = viewModel::closeCultureCategory,
        onCultureLearnAction = viewModel::learnCultureAction,
        onDownloadExtraExamV2 = viewModel::downloadExtraExamV2,
        onSpeak = viewModel::speak,
        onStartWarmup = onStartWarmup,
        passagesContent = {
            PassagesScreen(
                onOpenPassage = onOpenPassage,
                onOpenWordbooks = onOpenWordbooks,
                embeddedInLearn = true
            )
        }
    )
}

@Composable
fun LearnScreenContent(
    state: LearnUiState,
    onSelectSubTab: (String) -> Unit,
    onVocabLearnAction: (String) -> Unit,
    onStartNextVocabGroup: () -> Unit,
    onOpenCultureCategory: (String) -> Unit,
    onCloseCultureCategory: () -> Unit,
    onCultureLearnAction: (String) -> Unit,
    onDownloadExtraExamV2: () -> Unit,
    onSpeak: (text: String, ttsText: String, audioKey: String) -> Unit,
    onStartWarmup: (mode: String, targetIds: List<String>) -> Unit,
    passagesContent: @Composable () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val segSpec = tween<Color>(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        // Header + 3 sub-tabs: 文言字词 | 文化常识 | 课文精读
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "学习",
                fontFamily = readingFont,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                color = colors.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf(
                        "vocab" to "文言字词",
                        "culture" to "文化常识",
                        "passages" to "课文精读"
                    )
                    tabs.forEach { (key, label) ->
                        val active = state.activeSubTab == key
                        val pillBg by animateColorAsState(if (active) colors.surfaceElevated else Color.Transparent, segSpec, label = "learn_tab_bg")
                        val pillFg by animateColorAsState(if (active) colors.primary else colors.textSecondary, segSpec, label = "learn_tab_fg")
                        Surface(
                            onClick = {
                                if (!active) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectSubTab(key)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(radii.sm),
                            color = pillBg,
                            border = if (active) BorderStroke(1.dp, colors.border) else null,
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
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = pillFg
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = state.activeSubTab,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    fadeIn(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)) togetherWith
                        fadeOut(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))
                }
            },
            label = "learn_subtab_transition"
        ) { currentSubTab ->
        when (currentSubTab) {
            "passages" -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    passagesContent()
                }
            }
            "culture" -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    if (!state.extraExamV2Installed) {
                        Spacer(Modifier.height(12.dp))
                        ExtraExamV2DownloadCard(
                            pack = state.extraExamV2Pack,
                            downloadStatus = state.extraExamV2Status,
                            onDownload = onDownloadExtraExamV2
                        )
                    } else if (state.activeCultureCategory == null) {
                        Text(
                            text = "按六大专题挑选常识卡片，学会后次日进入练习巩固",
                            fontSize = 12.sp,
                            color = colors.textMuted,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(state.cultureCategories, key = { it.category }) { cat ->
                                val pct = if (cat.totalCount > 0) (cat.learnedCount * 100f / cat.totalCount).toInt() else 0
                                Surface(
                                    onClick = { onOpenCultureCategory(cat.category) },
                                    shape = RoundedCornerShape(radii.md),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = cat.label,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = "已学 ${cat.learnedCount} / ${cat.totalCount} · 已掌握 ${cat.masteredCount}",
                                            fontSize = 11.sp,
                                            color = colors.textMuted
                                        )
                                        LinearProgressIndicator(
                                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(999.dp)),
                                            color = colors.secondary,
                                            trackColor = colors.surfaceVariant,
                                            strokeCap = StrokeCap.Round,
                                            gapSize = 0.dp,
                                            drawStopIndicator = {}
                                        )
                                    }
                                }
                            }
                        }
                    } else if (state.cultureGroupFinished) {
                        GroupFinishedCard(
                            title = "本组常识已学完",
                            subtitle = "已为你安排在明天复习巩固",
                            warmupLabel = "趁热练 5 题",
                            nextLabel = "继续本专题",
                            onWarmup = { onStartWarmup("culture_drill", state.lastCultureGroupIds) },
                            onNext = { onOpenCultureCategory(state.activeCultureCategory) },
                            onBack = onCloseCultureCategory
                        )
                    } else if (state.cultureCards.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(44.dp))
                                Text("本专题常识已全部学完", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text("可返回挑选其他专题，或去「练习」巩固", fontSize = 12.sp, color = colors.textMuted)
                                Spacer(Modifier.height(4.dp))
                                OutlinedButton(onClick = onCloseCultureCategory) {
                                    Text("返回专题列表")
                                }
                            }
                        }
                    } else {
                        val card = state.cultureCards.getOrNull(state.cultureIndex)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(onClick = onCloseCultureCategory) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回专题")
                            }
                            Text(
                                text = "${CultureEngine.categoryLabel(state.activeCultureCategory)} · ${state.cultureIndex + 1} / ${state.cultureCards.size}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary
                            )
                            Spacer(Modifier.width(40.dp))
                        }
                        if (card != null) {
                            SmoothProgressBar(
                                targetProgress = ((state.cultureIndex + 1).toFloat() / state.cultureCards.size.coerceAtLeast(1)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .padding(bottom = 0.dp),
                                color = colors.secondary,
                                trackColor = colors.surfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            AnimatedContent(
                                targetState = Pair(state.cultureIndex, card),
                                contentKey = { (idx, _) -> idx },
                                modifier = Modifier.weight(1f),
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                    } else {
                                        (slideInHorizontally(tween(SinoDrillMotion.NORMAL_MS, easing = SinoDrillMotion.EasingStandard)) { it / 4 } +
                                            fadeIn(tween(SinoDrillMotion.FAST_MS))) togetherWith
                                            (slideOutHorizontally(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)) { -it / 4 } +
                                                fadeOut(tween(SinoDrillMotion.FAST_MS)))
                                    }
                                },
                                label = "learn_culture_card"
                            ) { (_, animCard) ->
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.lg),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(radii.xs),
                                                color = colors.secondaryContainer
                                            ) {
                                                Text(
                                                    text = CultureEngine.categoryLabel(animCard.category),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { onSpeak(animCard.contextSentence ?: animCard.term, animCard.ttsText, animCard.audioKey) }
                                            ) {
                                                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "朗读", tint = colors.primary)
                                            }
                                        }
                                        Text(
                                            text = animCard.term,
                                            fontFamily = readingFont,
                                            fontSize = 26.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = animCard.summary,
                                            fontSize = 15.sp,
                                            lineHeight = 23.sp,
                                            color = colors.textPrimary
                                        )
                                        if (!animCard.contextSentence.isNullOrBlank()) {
                                            HorizontalDivider(color = colors.divider)
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(
                                                    text = "出处例句 · ${UxParityHelpers.formatWorkTitle(animCard.source.work)}",
                                                    fontSize = 11.sp,
                                                    color = colors.textMuted
                                                )
                                                Text(
                                                    text = animCard.contextSentence,
                                                    fontFamily = readingFont,
                                                    fontSize = 16.sp,
                                                    lineHeight = 24.sp,
                                                    color = colors.textSecondary
                                                )
                                            }
                                        }
                                        if (animCard.mnemonicTip.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(radii.sm),
                                                color = colors.primaryContainer.copy(alpha = 0.55f)
                                            ) {
                                                Text(
                                                    text = "记忆提示：${animCard.mnemonicTip}",
                                                    fontSize = 13.sp,
                                                    color = colors.onPrimaryContainer,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                            LearnCardActionBar(
                                onLearnTomorrow = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onCultureLearnAction("learn_tomorrow")
                                },
                                onSkipFamiliar = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onCultureLearnAction("skip_familiar")
                                }
                            )
                        }
                    }
                }
            }
            else -> {
                // 文言字词 5-word card learning
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    when {
                        state.loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = colors.primary)
                            }
                        }
                        state.vocabGroupFinished -> {
                            GroupFinishedCard(
                                title = "本组字词已学完",
                                subtitle = "已为你安排在明天复习巩固",
                                warmupLabel = "趁热练 5 题",
                                nextLabel = "继续学下一组",
                                onWarmup = { onStartWarmup("context_choice", state.lastVocabGroupIds) },
                                onNext = onStartNextVocabGroup,
                                onBack = null
                            )
                        }
                        state.vocabCards.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(44.dp))
                                    Text("当前词书的字词已全部学完", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                    Text("去「练习」巩固或切换其他词书", fontSize = 12.sp, color = colors.textMuted)
                                }
                            }
                        }
                        else -> {
                            val card = state.vocabCards[state.vocabIndex]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = state.activeWordbookTitle.ifBlank { "当前词书" },
                                    fontSize = 12.sp,
                                    color = colors.textMuted
                                )
                                Text(
                                    text = "本组 ${state.vocabIndex + 1} / ${state.vocabCards.size}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primary
                                )
                            }
                            SmoothProgressBar(
                                targetProgress = ((state.vocabIndex + 1).toFloat() / state.vocabCards.size.coerceAtLeast(1)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.5.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = colors.secondary,
                                trackColor = colors.surfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            AnimatedContent(
                                targetState = Pair(state.vocabIndex, card),
                                contentKey = { (idx, _) -> idx },
                                modifier = Modifier.weight(1f),
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                    } else {
                                        (slideInHorizontally(tween(SinoDrillMotion.NORMAL_MS, easing = SinoDrillMotion.EasingStandard)) { it / 4 } +
                                            fadeIn(tween(SinoDrillMotion.FAST_MS))) togetherWith
                                            (slideOutHorizontally(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)) { -it / 4 } +
                                                fadeOut(tween(SinoDrillMotion.FAST_MS)))
                                    }
                                },
                                label = "learn_vocab_card"
                            ) { (_, animCard) ->
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.lg),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Text(
                                                    text = animCard.char,
                                                    fontFamily = readingFont,
                                                    fontSize = 42.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.textPrimary
                                                )
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(
                                                        text = "${animCard.sense.pinyin} · ${animCard.sense.pos}",
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colors.primary
                                                    )
                                                    val idsText = UnicodeSpan.formatIdsStructure(animCard.idsDecomposition)
                                                    Text(
                                                        text = listOfNotNull(
                                                            animCard.radical.takeIf { it.isNotBlank() }?.let { "部首：$it" },
                                                            idsText.takeIf { it.isNotBlank() }
                                                        ).joinToString(" · "),
                                                        fontSize = 11.sp,
                                                        color = colors.textMuted
                                                    )
                                                }
                                            }
                                            if (!animCard.sealPathD.isNullOrBlank()) {
                                                SealGlyphCanvas(
                                                    glyphKey = animCard.sealGlyphKey,
                                                    tradForm = animCard.sense.tradForm.ifBlank { animCard.char },
                                                    pathD = animCard.sealPathD,
                                                    size = 44.dp
                                                )
                                            }
                                        }

                                        HorizontalDivider(color = colors.divider)

                                        Text(
                                            text = animCard.sense.gloss,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textPrimary
                                        )

                                        if (animCard.sampleSentence != null) {
                                            val sent = animCard.sampleSentence
                                            val formattedTrans = UxParityHelpers.formatTranslationDisplay(sent.translation)
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(radii.md),
                                                color = colors.surfaceVariant.copy(alpha = 0.6f)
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
                                                        Text(
                                                            text = UxParityHelpers.formatWorkTitle(sent.source.work),
                                                            fontSize = 11.sp,
                                                            color = colors.textMuted
                                                        )
                                                        IconButton(
                                                            onClick = { onSpeak(sent.text, sent.ttsText, sent.audioKey) },
                                                            modifier = Modifier.size(44.dp)
                                                        ) {
                                                            Icon(
                                                                Icons.AutoMirrored.Outlined.VolumeUp,
                                                                contentDescription = "朗读例句",
                                                                tint = colors.primary,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                    RubySentence(
                                                        text = sent.text,
                                                        highlightSpan = sent.targetSpan,
                                                        contextPinyin = sent.contextPinyin,
                                                        showPinyin = true,
                                                        fontSize = 18.sp,
                                                        horizontalArrangement = Arrangement.Start
                                                    )
                                                    if (formattedTrans.displayText.isNotBlank()) {
                                                        Text(
                                                            text = "${formattedTrans.label}：${formattedTrans.displayText}",
                                                            fontSize = 12.sp,
                                                            lineHeight = 18.sp,
                                                            color = colors.textSecondary
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (animCard.sense.mnemonicTip.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(radii.sm),
                                                color = colors.primaryContainer.copy(alpha = 0.55f)
                                            ) {
                                                Text(
                                                    text = "记忆提示：${animCard.sense.mnemonicTip}",
                                                    fontSize = 13.sp,
                                                    color = colors.onPrimaryContainer,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                            LearnCardActionBar(
                                onLearnTomorrow = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onVocabLearnAction("learn_tomorrow")
                                },
                                onSkipFamiliar = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onVocabLearnAction("skip_familiar")
                                }
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun LearnCardActionBar(
    onLearnTomorrow: () -> Unit,
    onSkipFamiliar: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val primaryInteraction = remember { MutableInteractionSource() }
    val skipInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = onSkipFamiliar,
            interactionSource = skipInteraction,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 46.dp)
                .pressScale(skipInteraction, 0.965f),
            shape = RoundedCornerShape(radii.md)
        ) {
            Text("已熟悉，跳过", fontSize = 13.sp)
        }
        Button(
            onClick = onLearnTomorrow,
            interactionSource = primaryInteraction,
            modifier = Modifier
                .weight(1.4f)
                .heightIn(min = 46.dp)
                .pressScale(primaryInteraction, 0.965f),
            shape = RoundedCornerShape(radii.md),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary
            )
        ) {
            Text("学会了，明天复习", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun GroupFinishedCard(
    title: String,
    subtitle: String,
    warmupLabel: String,
    nextLabel: String,
    onWarmup: () -> Unit,
    onNext: () -> Unit,
    onBack: (() -> Unit)?
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.lg),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(48.dp))
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Text(subtitle, fontSize = 13.sp, color = colors.textSecondary)
                Button(
                    onClick = onWarmup,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Text(warmupLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onNext,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md)
                ) {
                    Text(nextLabel, fontSize = 13.sp)
                }
                if (onBack != null) {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md)
                    ) {
                        Text("返回专题目录", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
