package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.ui.components.GrammarTagLabels
import com.sinodrill.app.ui.components.RubySentence
import com.sinodrill.app.ui.viewmodel.StudyUiState
import com.sinodrill.app.ui.viewmodel.StudyViewModel

@Composable
fun StudyScreen(
    onBack: () -> Unit,
    onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit,
    viewModel: StudyViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onLifecycleVisibilityChanged(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.onLifecycleVisibilityChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.ttsFallbackNotice) {
        val msg = state.ttsFallbackNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissTtsNotice()
    }

    StudyScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onOpenEntryDetail = onOpenEntryDetail,
        onToggleBookmark = viewModel::toggleBookmark,
        onTogglePinyin = viewModel::togglePinyin,
        onRequestHint = viewModel::requestHint,
        onSpeakSentence = viewModel::speakSentence,
        onSubmitChoice = { id, correct -> viewModel.submitChoice(id, correct) },
        onQuickEasyAndAdvance = viewModel::quickEasyAndAdvance,
        onOverrideRating = viewModel::overrideRating,
        onCommitAndNext = viewModel::commitAndNext
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyScreenContent(
    state: StudyUiState,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onBack: () -> Unit,
    onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit,
    onToggleBookmark: () -> Unit,
    onTogglePinyin: () -> Unit,
    onRequestHint: () -> Unit,
    onSpeakSentence: (text: String, ttsText: String, audioKey: String) -> Unit,
    onSubmitChoice: (choiceId: String, isCorrect: Boolean) -> Unit,
    onQuickEasyAndAdvance: () -> Unit,
    onOverrideRating: (Int) -> Unit,
    onCommitAndNext: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif
    val isCompareMode = state.question is BuiltQuestion.SameCharCompare4Choice ||
        state.question is BuiltQuestion.SameCharCompareBinary

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.background)
                    .statusBarsPadding()
            ) {
                val total = state.queue.size.coerceAtLeast(1)
                val current = (state.cursor + 1).coerceAtMost(total)
                val progress = if (state.queue.isNotEmpty()) {
                    ((state.cursor + if (state.hasSubmitted) 1 else 0).toFloat() / state.queue.size).coerceIn(0f, 1f)
                } else 0f

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.textPrimary
                        )
                    }

                    if (isCompareMode) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "同字异句辨析 · 高考王牌题",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "%02d:%02d".format(state.elapsedSeconds / 60, state.elapsedSeconds % 60),
                                    style = TextStyle(
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = colors.textMuted
                                )
                                Surface(
                                    shape = RoundedCornerShape(radii.pill),
                                    color = colors.surfaceVariant,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Text(
                                        text = "$current / ${state.queue.size}",
                                        style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium),
                                        color = colors.textPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val titleLine = if (state.queue.isNotEmpty()) {
                                "第 $current / ${state.queue.size} 题 · 用时 %02d:%02d".format(
                                    state.elapsedSeconds / 60,
                                    state.elapsedSeconds % 60
                                )
                            } else {
                                "语境辨义 · 精准刷题"
                            }
                            Text(
                                text = titleLine,
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                                color = colors.textSecondary
                            )
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = if (style == ThemeStyle.PAPER) colors.secondary else colors.primary,
                                trackColor = colors.surfaceVariant,
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp,
                                drawStopIndicator = {}
                            )
                        }
                    }

                    IconButton(onClick = onToggleBookmark) {
                        Icon(
                            imageVector = if (state.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = "收藏疑难",
                            tint = if (state.bookmarked) colors.accentSeal else colors.textSecondary
                        )
                    }
                }

                if (isCompareMode) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = colors.primary,
                        trackColor = colors.divider,
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                }
            }
        },
        bottomBar = {
            val q = state.question
            if (q != null) {
                Surface(
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.divider),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    if (!state.hasSubmitted) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val entryId = when (q) {
                                is BuiltQuestion.ContextChoice -> q.entry.entryId
                                is BuiltQuestion.SameCharCompare4Choice -> q.entry.entryId
                                is BuiltQuestion.SameCharCompareBinary -> q.entry.entryId
                                is BuiltQuestion.GrammarDrillQuestion -> q.drill.entryId
                            }
                            val senseId = when (q) {
                                is BuiltQuestion.ContextChoice -> q.sense.senseId
                                is BuiltQuestion.SameCharCompare4Choice -> q.targetSense.senseId
                                is BuiltQuestion.SameCharCompareBinary -> q.targetSense.senseId
                                is BuiltQuestion.GrammarDrillQuestion -> null
                            }
                            OutlinedButton(
                                onClick = {
                                    if (entryId != null) {
                                        onOpenEntryDetail(entryId, senseId)
                                    } else {
                                        onRequestHint()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(radii.md),
                                border = BorderStroke(1.dp, colors.border)
                            ) {
                                Icon(
                                    if (entryId != null) Icons.Outlined.AccountTree else Icons.AutoMirrored.Outlined.HelpOutline,
                                    contentDescription = null,
                                    tint = colors.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (entryId != null) "查看字源图谱" else "提示一下",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                            }

                            Surface(
                                onClick = onQuickEasyAndAdvance,
                                modifier = Modifier
                                    .weight(0.9f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(radii.md),
                                color = colors.highlightTargetBg,
                                border = BorderStroke(1.dp, colors.highlightTarget.copy(alpha = 0.35f))
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text(
                                        text = "太简单 · 斩",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.highlightTarget
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                (1..4).forEach { rating ->
                                    val preview = state.ratingPreviews[rating]
                                    val selected = state.chosenRating == rating
                                    Surface(
                                        onClick = { onOverrideRating(rating) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 46.dp),
                                        shape = RoundedCornerShape(radii.sm),
                                        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) colors.primary else colors.border
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(vertical = 6.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = preview?.label ?: rating.toString(),
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) colors.onPrimaryContainer else colors.textPrimary
                                            )
                                            Text(
                                                text = preview?.intervalLabel.orEmpty(),
                                                fontSize = 10.sp,
                                                color = colors.textMuted
                                            )
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = onCommitAndNext,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(radii.md),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.primary,
                                    contentColor = colors.onPrimary
                                )
                            ) {
                                Text("下一题", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                state.loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.primary)
                    }
                }
                state.question == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (state.sessionDoneCount > 0) {
                                "本轮完成 ${state.sessionDoneCount} 题！"
                            } else {
                                "当前词书暂无待复习或新学题"
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onBack) {
                            Text("返回首页")
                        }
                    }
                }
                else -> {
                    val q = state.question
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (q) {
                            is BuiltQuestion.ContextChoice -> {
                                // Metadata Pill Row matching 01_quiz_paper_light.png
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.secondaryContainer
                                    ) {
                                        Text(
                                            text = "${state.wordbook?.title?.take(8) ?: "核心考纲"} · 语境辨义",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                    q.sense.grammarTags.take(2).forEach { tag ->
                                        Surface(
                                            shape = RoundedCornerShape(radii.xs),
                                            color = colors.grammarTagBg
                                        ) {
                                            Text(
                                                text = GrammarTagLabels.labelFor(tag),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.grammarTagText,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                // Hero Classical Sentence Card
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.lg),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border),
                                    shadowElevation = 1.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 22.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        RubySentence(
                                            text = q.sentence.text,
                                            highlightSpan = q.sentence.targetSpan,
                                            contextPinyin = q.sentence.contextPinyin,
                                            showPinyin = state.showPinyin,
                                            fontSize = 23.sp,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text(
                                            text = "《${q.sentence.source.work}》" +
                                                if (q.sentence.source.isTextbook) " · 统编教材" else " · 课外迁移",
                                            fontSize = 12.sp,
                                            color = colors.textMuted
                                        )
                                        HorizontalDivider(color = colors.divider)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                onClick = onTogglePinyin,
                                                shape = RoundedCornerShape(radii.sm),
                                                color = if (state.showPinyin) colors.secondaryContainer else colors.surfaceVariant
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.Translate,
                                                        contentDescription = null,
                                                        tint = if (state.showPinyin) colors.onSecondaryContainer else colors.textSecondary,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Text(
                                                        text = if (state.showPinyin) "拼音注音" else "显示注音",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = if (state.showPinyin) colors.onSecondaryContainer else colors.textSecondary
                                                    )
                                                }
                                            }
                                            Surface(
                                                onClick = {
                                                    onSpeakSentence(
                                                        q.sentence.text,
                                                        q.sentence.ttsText,
                                                        q.sentence.audioKey
                                                    )
                                                },
                                                shape = RoundedCornerShape(radii.sm),
                                                color = colors.surfaceVariant,
                                                border = BorderStroke(1.dp, colors.border)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Outlined.VolumeUp,
                                                        contentDescription = "朗读",
                                                        tint = colors.secondary,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Text(
                                                        text = "0.88x 朗读",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.textPrimary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = "请选择加点字「${q.entry.char}」在句中的含义（${q.sense.pos}）",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    q.choices.forEach { choice ->
                                        ChoiceCardRow(
                                            badge = choice.id,
                                            text = choice.gloss,
                                            isSelected = state.selectedChoiceId == choice.id,
                                            hasSubmitted = state.hasSubmitted,
                                            isCorrectOption = choice.isCorrect,
                                            onClick = { onSubmitChoice(choice.id, choice.isCorrect) }
                                        )
                                    }
                                }

                                if (state.hasSubmitted) {
                                    PostAnswerFeedbackCard(
                                        isCorrect = state.isCorrect,
                                        translation = q.sentence.translation,
                                        explanation = buildString {
                                            append("${q.entry.char}（${q.sense.pinyin} · ${q.sense.pos}）：${q.sense.gloss}")
                                            if (q.sense.mnemonicTip.isNotBlank()) {
                                                append("\n记忆线索：${q.sense.mnemonicTip}")
                                            }
                                        },
                                        onViewEtymology = {
                                            onOpenEntryDetail(q.entry.entryId, q.sense.senseId)
                                        }
                                    )
                                }
                            }

                            is BuiltQuestion.SameCharCompare4Choice -> {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "下列各句中，加点词「${q.entry.char}」的意义和用法与例句相同的一项是",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "课内教材句 × 课外迁移句 对照辨析",
                                        fontSize = 12.sp,
                                        color = colors.textMuted
                                    )
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.lg),
                                    color = colors.surface,
                                    border = BorderStroke(1.2.dp, colors.primary.copy(alpha = 0.55f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "例句 · 《${q.stemSentence.source.work}》",
                                                fontSize = 12.sp,
                                                color = colors.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Surface(
                                                onClick = {
                                                    onSpeakSentence(
                                                        q.stemSentence.text,
                                                        q.stemSentence.ttsText,
                                                        q.stemSentence.audioKey
                                                    )
                                                },
                                                shape = RoundedCornerShape(radii.pill),
                                                color = colors.surfaceVariant
                                            ) {
                                                Icon(
                                                    Icons.AutoMirrored.Outlined.VolumeUp,
                                                    contentDescription = "朗读例句",
                                                    tint = colors.primary,
                                                    modifier = Modifier
                                                        .padding(6.dp)
                                                        .size(16.dp)
                                                )
                                            }
                                        }
                                        RubySentence(
                                            text = q.stemSentence.text,
                                            highlightSpan = q.stemSentence.targetSpan,
                                            contextPinyin = q.stemSentence.contextPinyin,
                                            showPinyin = state.showPinyin,
                                            fontSize = 19.sp,
                                            horizontalArrangement = Arrangement.Start
                                        )
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    q.choices.forEach { choice ->
                                        val selected = state.selectedChoiceId == choice.id
                                        val borderColor = when {
                                            state.hasSubmitted && choice.isCorrect -> colors.success
                                            state.hasSubmitted && selected && !choice.isCorrect -> colors.error
                                            selected -> colors.primary
                                            else -> colors.border
                                        }
                                        val bg = when {
                                            state.hasSubmitted && choice.isCorrect -> colors.successBg
                                            state.hasSubmitted && selected && !choice.isCorrect -> colors.errorBg
                                            selected -> colors.primaryContainer.copy(alpha = 0.25f)
                                            else -> colors.surface
                                        }
                                        Surface(
                                            onClick = { onSubmitChoice(choice.id, choice.isCorrect) },
                                            enabled = !state.hasSubmitted,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(radii.md),
                                            color = bg,
                                            border = BorderStroke(1.2.dp, borderColor)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(14.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                CompareLetterBadge(choice.id, selected, state.hasSubmitted, choice.isCorrect)
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    RubySentence(
                                                        text = choice.sentence.text,
                                                        highlightSpan = choice.sentence.targetSpan,
                                                        contextPinyin = choice.sentence.contextPinyin,
                                                        showPinyin = state.showPinyin,
                                                        fontSize = 16.sp,
                                                        horizontalArrangement = Arrangement.Start
                                                    )
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = "《${choice.sentence.source.work}》",
                                                            fontSize = 11.sp,
                                                            color = colors.textMuted
                                                        )
                                                        Surface(
                                                            shape = RoundedCornerShape(radii.xs),
                                                            color = if (choice.sentence.source.isTextbook) colors.secondaryContainer else colors.surfaceVariant,
                                                            border = BorderStroke(0.5.dp, colors.border)
                                                        ) {
                                                            Text(
                                                                text = if (choice.sentence.source.isTextbook) "课内" else "课外",
                                                                fontSize = 10.sp,
                                                                color = if (choice.sentence.source.isTextbook) colors.onSecondaryContainer else colors.textSecondary,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                        if (state.hasSubmitted) {
                                                            Text(
                                                                text = "→ ${choice.sense.gloss}",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                color = colors.primary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (state.hasSubmitted) {
                                    PostAnswerFeedbackCard(
                                        isCorrect = state.isCorrect,
                                        translation = q.stemSentence.translation,
                                        explanation = "例句义项：${q.targetSense.gloss}（${q.targetSense.pos}）",
                                        onViewEtymology = {
                                            onOpenEntryDetail(q.entry.entryId, q.targetSense.senseId)
                                        }
                                    )
                                }
                            }

                            is BuiltQuestion.SameCharCompareBinary -> {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "判断下列两句中加点词「${q.entry.char}」的意义和用法是否相同",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "课内教材句 × 课外迁移句 对照辨析",
                                        fontSize = 12.sp,
                                        color = colors.textMuted
                                    )
                                }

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
                                        listOf(
                                            Triple("①", q.sentenceA, q.senseA),
                                            Triple("②", q.sentenceB, q.senseB)
                                        ).forEachIndexed { idx, (num, sent, sense) ->
                                            if (idx > 0) HorizontalDivider(color = colors.divider)
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(num, fontWeight = FontWeight.Bold, color = colors.primary)
                                                    RubySentence(
                                                        text = sent.text,
                                                        highlightSpan = sent.targetSpan,
                                                        contextPinyin = sent.contextPinyin,
                                                        showPinyin = state.showPinyin,
                                                        fontSize = 18.sp,
                                                        horizontalArrangement = Arrangement.Start,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(start = 24.dp)
                                                ) {
                                                    Text("《${sent.source.work}》", fontSize = 12.sp, color = colors.textMuted)
                                                    Surface(
                                                        shape = RoundedCornerShape(radii.xs),
                                                        color = if (sent.source.isTextbook) colors.secondaryContainer else colors.surfaceVariant,
                                                        border = BorderStroke(0.5.dp, colors.border)
                                                    ) {
                                                        Text(
                                                            text = if (sent.source.isTextbook) "课内" else "课外/拓展",
                                                            fontSize = 10.sp,
                                                            color = if (sent.source.isTextbook) colors.onSecondaryContainer else colors.textSecondary,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                if (state.hasSubmitted) {
                                                    Text(
                                                        text = "义项：${sense.gloss} · 译文：${sent.translation}",
                                                        fontSize = 12.sp,
                                                        color = colors.textSecondary,
                                                        modifier = Modifier.padding(start = 24.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    listOf(
                                        Triple("SAME", "意义和用法相同", q.expectSame),
                                        Triple("DIFF", "意义和用法不同", !q.expectSame)
                                    ).forEach { (id, label, correct) ->
                                        ChoiceCardRow(
                                            badge = if (id == "SAME") "同" else "异",
                                            text = label,
                                            isSelected = state.selectedChoiceId == id,
                                            hasSubmitted = state.hasSubmitted,
                                            isCorrectOption = correct,
                                            onClick = { onSubmitChoice(id, correct) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            is BuiltQuestion.GrammarDrillQuestion -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.grammarTagBg
                                    ) {
                                        Text(
                                            text = GrammarTagLabels.labelFor(q.drill.drillType),
                                            fontSize = 11.sp,
                                            color = colors.grammarTagText,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.surfaceVariant
                                    ) {
                                        Text(
                                            text = "《${q.drill.sourceWork}》",
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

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
                                        RubySentence(
                                            text = q.drill.promptSentence,
                                            highlightSpan = q.drill.highlightSpan,
                                            contextPinyin = q.drill.contextPinyin,
                                            showPinyin = state.showPinyin,
                                            fontSize = 21.sp,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        HorizontalDivider(color = colors.divider)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            Surface(
                                                onClick = {
                                                    onSpeakSentence(
                                                        q.drill.promptSentence,
                                                        q.drill.ttsText,
                                                        q.drill.audioKey
                                                    )
                                                },
                                                shape = RoundedCornerShape(radii.sm),
                                                color = colors.surfaceVariant,
                                                border = BorderStroke(1.dp, colors.border)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Outlined.VolumeUp,
                                                        contentDescription = "朗读",
                                                        tint = colors.secondary,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Text("0.88x 朗读", fontSize = 12.sp, color = colors.textPrimary)
                                                }
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = q.drill.question,
                                    fontFamily = readingFont,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    q.choices.forEach { choice ->
                                        ChoiceCardRow(
                                            badge = choice.id,
                                            text = choice.text,
                                            isSelected = state.selectedChoiceId == choice.id,
                                            hasSubmitted = state.hasSubmitted,
                                            isCorrectOption = choice.isCorrect,
                                            onClick = { onSubmitChoice(choice.id, choice.isCorrect) }
                                        )
                                    }
                                }

                                if (state.hasSubmitted) {
                                    PostAnswerFeedbackCard(
                                        isCorrect = state.isCorrect,
                                        translation = null,
                                        explanation = q.drill.explanation,
                                        onViewEtymology = q.drill.entryId?.let { eid ->
                                            { onOpenEntryDetail(eid, null) }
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
}

@Composable
private fun ChoiceBadge(
    badge: String,
    isSelected: Boolean,
    hasSubmitted: Boolean,
    isCorrectOption: Boolean
) {
    val colors = LocalSinoDrillColors.current
    val bg = when {
        hasSubmitted && isCorrectOption -> colors.success
        hasSubmitted && isSelected && !isCorrectOption -> colors.error
        isSelected -> colors.primary
        else -> colors.surface
    }
    val fg = when {
        (hasSubmitted && (isCorrectOption || isSelected)) || isSelected -> colors.onPrimary
        else -> colors.textSecondary
    }
    val border = when {
        hasSubmitted && isCorrectOption -> colors.success
        hasSubmitted && isSelected && !isCorrectOption -> colors.error
        isSelected -> colors.primary
        else -> colors.border
    }
    Surface(
        modifier = Modifier.size(30.dp),
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.dp, border)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(badge, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = fg)
        }
    }
}

@Composable
private fun CompareLetterBadge(
    badge: String,
    isSelected: Boolean,
    hasSubmitted: Boolean,
    isCorrectOption: Boolean
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val bg = when {
        hasSubmitted && isCorrectOption -> colors.success
        hasSubmitted && isSelected && !isCorrectOption -> colors.error
        isSelected -> colors.primary
        else -> colors.surfaceVariant
    }
    val fg = when {
        (hasSubmitted && (isCorrectOption || isSelected)) || isSelected -> colors.onPrimary
        else -> colors.textSecondary
    }
    Surface(
        modifier = Modifier.size(28.dp),
        shape = RoundedCornerShape(radii.xs),
        color = bg
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(badge, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = fg)
        }
    }
}

@Composable
private fun ChoiceCardRow(
    badge: String,
    text: String,
    isSelected: Boolean,
    hasSubmitted: Boolean,
    isCorrectOption: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val bg = when {
        hasSubmitted && isCorrectOption -> colors.successBg
        hasSubmitted && isSelected && !isCorrectOption -> colors.errorBg
        isSelected -> colors.primaryContainer.copy(alpha = 0.5f)
        else -> colors.surface
    }
    val borderColor = when {
        hasSubmitted && isCorrectOption -> colors.success
        hasSubmitted && isSelected && !isCorrectOption -> colors.error
        isSelected -> colors.primary
        else -> colors.border
    }

    Surface(
        onClick = onClick,
        enabled = !hasSubmitted,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        shape = RoundedCornerShape(radii.md),
        color = bg,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ChoiceBadge(badge, isSelected, hasSubmitted, isCorrectOption)
            Text(
                text = text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            if (hasSubmitted && isCorrectOption) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(20.dp))
            } else if (hasSubmitted && isSelected && !isCorrectOption) {
                Icon(Icons.Outlined.HighlightOff, contentDescription = null, tint = colors.error, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun PostAnswerFeedbackCard(
    isCorrect: Boolean,
    translation: String?,
    explanation: String,
    onViewEtymology: (() -> Unit)?
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(radii.lg),
        color = if (isCorrect) colors.successBg.copy(alpha = 0.65f) else colors.errorBg.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, if (isCorrect) colors.success else colors.error)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isCorrect) "✓ 回答正确" else "✗ 再记一次",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (isCorrect) colors.success else colors.error
            )
            if (!translation.isNullOrBlank()) {
                Text(
                    text = "译文：$translation",
                    fontSize = 13.sp,
                    color = colors.textPrimary
                )
            }
            Text(
                text = explanation,
                fontSize = 13.sp,
                color = colors.textSecondary
            )
            if (onViewEtymology != null) {
                Surface(
                    onClick = onViewEtymology,
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.surface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                        Text("跳转《说文》字源图谱", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                    }
                }
            }
        }
    }
}
