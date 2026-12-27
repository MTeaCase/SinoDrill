package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.outlined.Lightbulb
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.ExamScopeFilter
import com.sinodrill.app.core.quiz.QuizEngine
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.ui.components.ExamScopeSheet
import com.sinodrill.app.ui.components.ExtraExamV2DownloadCard
import com.sinodrill.app.ui.components.GrammarTagLabels
import com.sinodrill.app.ui.components.RubySentence
import com.sinodrill.app.ui.components.SealGlyphCanvas
import com.sinodrill.app.ui.components.SmoothProgressBar
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.components.shakeOnError
import com.sinodrill.app.ui.viewmodel.StudyUiState
import com.sinodrill.app.ui.viewmodel.StudyViewModel

@Composable
fun StudyScreen(
    onBack: () -> Unit,
    onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit,
    viewModel: StudyViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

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
        val msg = state.ttsFallbackNotice
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissTtsNotice()
        }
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
        onSubmitChoice = viewModel::submitChoice,
        onQuickEasyAndAdvance = viewModel::quickEasyAndAdvance,
        onOverrideRating = viewModel::overrideRating,
        onCommitAndNext = viewModel::commitAndNext,
        onSwitchStudyCategory = viewModel::switchStudyCategory,
        onSelectPunctSubMode = viewModel::setPunctuationSubMode,
        onTogglePunctBreak = viewModel::togglePunctuationBreak,
        onSubmitPunctuation = viewModel::submitPunctuation,
        onSelectDictGenreFilter = viewModel::setDictationGenreFilter,
        onSelectDictSubMode = viewModel::setDictationSubMode,
        onSelectDictBlankIndex = viewModel::selectDictationBlankIndex,
        onPickDictBlankOption = viewModel::pickDictationBlankOption,
        onUpdateDictBlindInput = viewModel::updateDictationBlindInput,
        onSubmitDictation = viewModel::submitDictation,
        onSelectTransSubMode = viewModel::setTranslationSubMode,
        onSelectTransPointIndex = viewModel::selectTranslationPointIndex,
        onPickTransPointOption = viewModel::pickTranslationPointOption,
        onUpdateTransSelfEvalInput = viewModel::updateTranslationSelfEvalInput,
        onRevealTransSelfEval = viewModel::revealTranslationSelfEval,
        onToggleTransSelfEvalCheck = viewModel::toggleTranslationSelfEvalCheck,
        onSubmitTranslation = viewModel::submitTranslation,
        onSetExamScope = viewModel::setExamScopeForMode,
        onDownloadExtraExamV2 = viewModel::downloadExtraExamV2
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
    onCommitAndNext: () -> Unit,
    onSwitchStudyCategory: (String) -> Unit = {},
    onSelectPunctSubMode: (String) -> Unit = {},
    onTogglePunctBreak: (Int) -> Unit = {},
    onSubmitPunctuation: () -> Unit = {},
    onSelectDictGenreFilter: (String) -> Unit = {},
    onSelectDictSubMode: (String) -> Unit = {},
    onSelectDictBlankIndex: (Int) -> Unit = {},
    onPickDictBlankOption: (String) -> Unit = {},
    onUpdateDictBlindInput: (String) -> Unit = {},
    onSubmitDictation: () -> Unit = {},
    onSelectTransSubMode: (String) -> Unit = {},
    onSelectTransPointIndex: (Int) -> Unit = {},
    onPickTransPointOption: (Int, String) -> Unit = { _, _ -> },
    onUpdateTransSelfEvalInput: (String) -> Unit = {},
    onRevealTransSelfEval: () -> Unit = {},
    onToggleTransSelfEvalCheck: (Int) -> Unit = {},
    onSubmitTranslation: () -> Unit = {},
    onSetExamScope: (ExerciseMode, ExamScopePref) -> Unit = { _, _ -> },
    onDownloadExtraExamV2: () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = LocalSinoDrillReadingFont.current
    val haptics = LocalHapticFeedback.current
    var showScopeSheet by remember { mutableStateOf(false) }
    val isCompareMode = state.question is BuiltQuestion.SameCharCompare4Choice ||
        state.question is BuiltQuestion.SameCharCompareBinary
    val activeScopeMode = when (state.studyCategory) {
        "punctuation" -> ExerciseMode.PUNCTUATION_DRILL
        "dictation" -> ExerciseMode.DICTATION_DRILL
        "translation" -> ExerciseMode.TRANSLATION_DRILL
        "culture" -> ExerciseMode.CULTURE_DRILL
        else -> null
    }

    fun handleChoiceTap(choiceId: String, isCorrect: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onSubmitChoice(choiceId, isCorrect)
    }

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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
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

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val modeLabel = when (state.question) {
                                    is BuiltQuestion.SameCharCompare4Choice -> "同字辨析"
                                    is BuiltQuestion.SameCharCompareBinary -> "同字辨析"
                                    is BuiltQuestion.GrammarDrillQuestion -> "虚词与句式"
                                    is BuiltQuestion.PunctuationDrillQuestion -> "文言断句"
                                    is BuiltQuestion.DictationDrillQuestion -> "名句默写"
                                    is BuiltQuestion.TranslationDrillQuestion -> "句子翻译"
                                    is BuiltQuestion.CultureDrillQuestion -> "文化常识"
                                    else -> "语境选义"
                                }
                                Surface(
                                    shape = RoundedCornerShape(radii.xs),
                                    color = if (isCompareMode) colors.primaryContainer else colors.secondaryContainer
                                ) {
                                    Text(
                                        text = modeLabel,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isCompareMode) colors.onPrimaryContainer else colors.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                if (state.queueSource == "mistakes") {
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.errorBg
                                    ) {
                                        Text(
                                            text = "错题重练",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.error,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (state.queueSource == "bookmarks") {
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.primaryContainer
                                    ) {
                                        Text(
                                            text = "生词专练",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                AnimatedVisibility(
                                    visible = state.streakCount >= 2,
                                    enter = scaleIn(
                                        initialScale = 0.72f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    ) + fadeIn(tween(SinoDrillMotion.FAST_MS)),
                                    exit = scaleOut(tween(SinoDrillMotion.FAST_MS)) + fadeOut(tween(SinoDrillMotion.FAST_MS))
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(radii.pill),
                                        color = colors.successBg
                                    ) {
                                        Text(
                                            text = "连对 ${state.streakCount}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.success,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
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
                                if (state.queue.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(radii.pill),
                                        color = colors.surfaceVariant
                                    ) {
                                        Text(
                                            text = "$current/${state.queue.size}",
                                            style = TextStyle(
                                                fontSize = 11.sp,
                                                fontFeatureSettings = "tnum",
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = colors.textPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        SmoothProgressBar(
                            targetProgress = progress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = if (style == ThemeStyle.PAPER) colors.secondary else colors.primary,
                            trackColor = colors.surfaceVariant,
                            durationMs = SinoDrillMotion.NORMAL_MS
                        )
                    }

                    val reducedMotionTop = rememberReducedMotion()
                    val bookmarkScale by animateFloatAsState(
                        targetValue = if (state.bookmarked && !reducedMotionTop) 1.16f else 1f,
                        animationSpec = if (reducedMotionTop) {
                            tween(0)
                        } else {
                            spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        },
                        label = "study_bookmark_scale"
                    )
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleBookmark()
                    }) {
                        Icon(
                            imageVector = if (state.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = "收藏疑难",
                            tint = if (state.bookmarked) colors.accentSeal else colors.textSecondary,
                            modifier = Modifier.graphicsLayer {
                                scaleX = bookmarkScale
                                scaleY = bookmarkScale
                            }
                        )
                    }
                }

                // Horizontally scrollable single-row 5-mode strip + 1 compact scope pill
                if (state.queueSource == "daily") {
                    val cats = listOf(
                        "vocab" to "字词",
                        "punctuation" to "断句",
                        "dictation" to "默写",
                        "translation" to "翻译",
                        "culture" to "常识"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            cats.forEach { (key, label) ->
                                val selected = state.studyCategory == key
                                Surface(
                                    onClick = { onSwitchStudyCategory(key) },
                                    shape = RoundedCornerShape(radii.pill),
                                    color = if (selected) colors.primaryContainer else colors.surface,
                                    border = BorderStroke(1.dp, if (selected) colors.primary else colors.border)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) colors.onPrimaryContainer else colors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (activeScopeMode != null) {
                            val pref = state.examScopes[activeScopeMode.wireValue] ?: ExamScopePref()
                            val scopeLabel = ExamScopeFilter.formatScopePillLabel(pref, state.activeWordbookStage, activeScopeMode)
                            Surface(
                                onClick = { showScopeSheet = true },
                                shape = RoundedCornerShape(radii.pill),
                                color = colors.surfaceVariant,
                                border = BorderStroke(1.dp, colors.border)
                            ) {
                                Text(
                                    text = "$scopeLabel ▾",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                if (state.currentIsRetry) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 4.dp),
                        shape = RoundedCornerShape(radii.sm),
                        color = colors.warningBg
                    ) {
                        Text(
                            text = "本轮错题再练一次（不重复计入统计，也不改明日复习）",
                            fontSize = 11.sp,
                            color = colors.warning,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                if (state.grammarFallbackNotice != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 6.dp),
                        shape = RoundedCornerShape(radii.sm),
                        color = colors.infoBg
                    ) {
                        Text(
                            text = state.grammarFallbackNotice,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.info,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        },
        bottomBar = {
            val q = state.question
            val focusManager = LocalFocusManager.current
            if (q != null) {
                Surface(
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.divider),
                    modifier = Modifier
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    if (!state.hasSubmitted) {
                        when (q) {
                            is BuiltQuestion.PunctuationDrillQuestion -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Button(
                                        onClick = onSubmitPunctuation,
                                        enabled = state.punctSelectedBreaks.isNotEmpty(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp),
                                        shape = RoundedCornerShape(radii.md),
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                                    ) {
                                        Text("提交断句 (${state.punctSelectedBreaks.size} 处)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            is BuiltQuestion.DictationDrillQuestion -> {
                                val blanksCount = q.drill.errorProneBlanks.size
                                val canSubmit = if (state.dictSubMode == "tiles") {
                                    state.dictBlankAnswers.size >= blanksCount
                                } else {
                                    state.dictBlindInput.isNotBlank()
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            focusManager.clearFocus()
                                            onSubmitDictation()
                                        },
                                        enabled = canSubmit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp),
                                        shape = RoundedCornerShape(radii.md),
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                                    ) {
                                        val ctaLabel = when {
                                            state.dictSubMode != "tiles" -> "提交全句核对"
                                            canSubmit -> "提交默写判卷"
                                            else -> "请填满 $blanksCount 空 (${state.dictBlankAnswers.size}/$blanksCount)"
                                        }
                                        Text(ctaLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            is BuiltQuestion.TranslationDrillQuestion -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    if (state.transSubMode == "blanks") {
                                        val totalPts = q.drill.scoringPoints.size
                                        val ready = state.transPointAnswers.size >= totalPts
                                        Button(
                                            onClick = onSubmitTranslation,
                                            enabled = ready,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                            shape = RoundedCornerShape(radii.md),
                                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                                        ) {
                                            Text(
                                                text = if (ready) "提交翻译判卷" else "请完成 $totalPts 个采分点 (${state.transPointAnswers.size}/$totalPts)",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    } else if (!state.transSelfEvalRevealed) {
                                        Button(
                                            onClick = {
                                                focusManager.clearFocus()
                                                onRevealTransSelfEval()
                                            },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                            shape = RoundedCornerShape(radii.md),
                                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                                        ) {
                                            Text("核对采分点", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    } else {
                                        Button(
                                            onClick = onSubmitTranslation,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                            shape = RoundedCornerShape(radii.md),
                                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                                        ) {
                                            Text("提交自评结果", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                            is BuiltQuestion.CultureDrillQuestion -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "请点击上方选项作答",
                                        fontSize = 12.sp,
                                        color = colors.textMuted,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                            }
                            else -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val entryId = when (q) {
                                        is BuiltQuestion.ContextChoice -> q.entry.entryId
                                        is BuiltQuestion.SameCharCompare4Choice -> q.entry.entryId
                                        is BuiltQuestion.SameCharCompareBinary -> q.entry.entryId
                                        is BuiltQuestion.GrammarDrillQuestion -> q.drill.entryId
                                        else -> null
                                    }
                                    val senseId = when (q) {
                                        is BuiltQuestion.ContextChoice -> q.sense.senseId
                                        is BuiltQuestion.SameCharCompare4Choice -> q.targetSense.senseId
                                        is BuiltQuestion.SameCharCompareBinary -> q.targetSense.senseId
                                        else -> null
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
                                            .heightIn(min = 44.dp),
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
                                            text = if (entryId != null) "字源图谱" else "字源线索",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.textPrimary
                                        )
                                    }

                                    if (state.queueSource != "mistakes") {
                                        Surface(
                                            onClick = onQuickEasyAndAdvance,
                                            modifier = Modifier
                                                .weight(0.95f)
                                                .heightIn(min = 44.dp),
                                            shape = RoundedCornerShape(radii.md),
                                            color = colors.surfaceVariant,
                                            border = BorderStroke(1.dp, colors.accentSeal.copy(alpha = 0.45f))
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                                Text(
                                                    text = "太简单 · 斩",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.accentSeal
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (state.retryNotice != null) {
                                Text(
                                    text = state.retryNotice,
                                    fontSize = 11.sp,
                                    color = colors.warning,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (state.showFsrsRatingBar) {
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
                                                .heightIn(min = 36.dp),
                                            shape = RoundedCornerShape(radii.sm),
                                            color = if (selected) colors.primaryContainer else colors.surfaceVariant,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) colors.primary else colors.border
                                            )
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 3.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    text = preview?.label ?: rating.toString(),
                                                    fontSize = 11.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (selected) colors.onPrimaryContainer else colors.textPrimary
                                                )
                                                Text(
                                                    text = preview?.intervalLabel.orEmpty(),
                                                    fontSize = 10.sp,
                                                    color = if (selected) colors.onPrimaryContainer.copy(alpha = 0.85f) else colors.textMuted
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = onCommitAndNext,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp),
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
                .consumeWindowInsets(innerPadding)
        ) {
            when {
                state.loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.primary)
                    }
                }
                state.question == null && !state.extraExamV2Installed && (state.studyCategory == "translation" || state.studyCategory == "culture") -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ExtraExamV2DownloadCard(
                            pack = state.extraExamV2Pack,
                            downloadStatus = state.extraExamV2Status,
                            onDownload = onDownloadExtraExamV2
                        )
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
                                "本轮完成 ${state.sessionDoneCount} 题"
                            } else {
                                "当前范围暂无待复习或新学题"
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        if (state.sessionDoneCount > 0) {
                            val acc = ((state.correctCount * 100.0) / state.sessionDoneCount).toInt()
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "正确率 $acc% · 复习计划已同步更新",
                                fontSize = 13.sp,
                                color = colors.textSecondary
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onBack) {
                            Text("返回练习")
                        }
                    }
                }
                else -> {
                    val context = LocalContext.current
                    val reducedMotion = remember(context) { SinoDrillMotion.isReducedMotion(context) }
                    val q = state.question
                    val scrollState = rememberScrollState()
                    LaunchedEffect(state.cursor) {
                        scrollState.animateScrollTo(0)
                    }
                    LaunchedEffect(state.hasSubmitted, state.cursor) {
                        if (state.hasSubmitted && scrollState.maxValue > 0) {
                            kotlinx.coroutines.delay(180)
                            scrollState.animateScrollTo(scrollState.maxValue)
                        }
                    }

                    AnimatedContent(
                        targetState = Pair(state.cursor, q),
                        contentKey = { (cursor, itemQ) -> Pair(cursor, itemQ.javaClass.simpleName) },
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            } else {
                                fadeIn(
                                    tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)
                                ) togetherWith fadeOut(
                                    tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)
                                )
                            }
                        },
                        label = "study_question_transition"
                    ) { (_, q) ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp)
                            .shakeOnError(
                                trigger = state.hasSubmitted && !state.isCorrect,
                                key = state.cursor
                            )
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (q) {
                            is BuiltQuestion.ContextChoice -> {
                                // Hero Classical Sentence Card
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.lg),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border),
                                    shadowElevation = 1.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FlowRow(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(radii.xs),
                                                    color = colors.secondaryContainer
                                                ) {
                                                    Text(
                                                        text = state.wordbook?.title?.take(8) ?: "核心考纲",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.onSecondaryContainer,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                                q.sense.grammarTags.take(2).forEach { tag ->
                                                    Surface(
                                                        shape = RoundedCornerShape(radii.xs),
                                                        color = colors.grammarTagBg
                                                    ) {
                                                        Text(
                                                            text = GrammarTagLabels.labelFor(tag),
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = colors.grammarTagText,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (state.targetSealTradForm != null) {
                                                Surface(
                                                    onClick = { onOpenEntryDetail(q.entry.entryId, q.sense.senseId) },
                                                    shape = RoundedCornerShape(radii.sm),
                                                    color = colors.surfaceVariant
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        SealGlyphCanvas(
                                                            glyphKey = state.targetSealKey,
                                                            tradForm = state.targetSealTradForm,
                                                            pathD = state.targetSealPathD,
                                                            size = 24.dp
                                                        )
                                                        Text(
                                                            text = q.entry.char,
                                                            fontFamily = readingFont,
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = colors.textPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        RubySentence(
                                            text = q.sentence.text,
                                            highlightSpan = q.sentence.targetSpan,
                                            contextPinyin = q.sentence.contextPinyin,
                                            showPinyin = state.showPinyin,
                                            fontSize = 22.sp,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Text(
                                            text = UxParityHelpers.formatWorkTitle(q.sentence.source.work) +
                                                if (q.sentence.source.isTextbook) " · 统编教材" else " · 课外迁移",
                                            fontSize = 12.sp,
                                            color = colors.textMuted,
                                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                        )

                                        AnimatedVisibility(visible = state.hintVisible && !state.hasSubmitted) {
                                            val clue = QuizEngine.buildContextChoiceNonSpoilerHint(q)
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(radii.sm),
                                                color = colors.infoBg
                                            ) {
                                                Text(
                                                    text = "字源线索：$clue",
                                                    fontSize = 12.sp,
                                                    lineHeight = 18.sp,
                                                    color = colors.info,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                        }

                                        HorizontalDivider(color = colors.divider)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            PinyinToggleChip(
                                                hasPinyin = q.sentence.contextPinyin.isNotEmpty(),
                                                showPinyin = state.showPinyin,
                                                onToggle = onTogglePinyin
                                            )
                                            if (!state.hasSubmitted) {
                                                Surface(
                                                    onClick = onRequestHint,
                                                    shape = RoundedCornerShape(radii.sm),
                                                    color = if (state.hintVisible) colors.infoBg else colors.surfaceVariant
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Outlined.Lightbulb,
                                                            contentDescription = null,
                                                            tint = if (state.hintVisible) colors.info else colors.textSecondary,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Text(
                                                            text = if (state.hintVisible) "已看线索" else "字源线索",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = if (state.hintVisible) colors.info else colors.textSecondary
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.weight(1f))
                                            SpeakSentenceChip(
                                                onClick = {
                                                    onSpeakSentence(
                                                        q.sentence.text,
                                                        q.sentence.ttsText,
                                                        q.sentence.audioKey
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = "请选择加点字「${q.entry.char}」在句中的含义（${q.sense.pos}）",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary
                                )

                                // Retain unselected distractors at muted opacity for post-answer comparison
                                Column(verticalArrangement = Arrangement.spacedBy(if (state.hasSubmitted) 6.dp else 8.dp)) {
                                    q.choices.forEach { choice ->
                                        val isSelected = state.selectedChoiceId == choice.id
                                        ChoiceCardRow(
                                            badge = choice.id,
                                            text = choice.gloss,
                                            isSelected = isSelected,
                                            hasSubmitted = state.hasSubmitted,
                                            isCorrectOption = choice.isCorrect,
                                            onClick = { handleChoiceTap(choice.id, choice.isCorrect) }
                                        )
                                    }
                                }

                                AnimatedVisibility(
                                    visible = state.hasSubmitted,
                                    enter = fadeIn() + expandVertically()
                                ) {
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
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "下列各句中，加点词「${q.entry.char}」的意义和用法与例句相同的一项是",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "课内教材句 × 课外迁移句 对照辨析",
                                        fontSize = 11.sp,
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
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "例句 · ${UxParityHelpers.formatWorkTitle(q.stemSentence.source.work)}",
                                                fontSize = 12.sp,
                                                color = colors.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                PinyinToggleChip(
                                                    hasPinyin = q.stemSentence.contextPinyin.isNotEmpty() || q.choices.any { it.sentence.contextPinyin.isNotEmpty() },
                                                    showPinyin = state.showPinyin,
                                                    onToggle = onTogglePinyin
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

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    q.choices.forEach { choice ->
                                        val selected = state.selectedChoiceId == choice.id
                                        val keepFull = !state.hasSubmitted || choice.isCorrect || selected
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
                                        if (keepFull) {
                                            Surface(
                                                onClick = { handleChoiceTap(choice.id, choice.isCorrect) },
                                                enabled = !state.hasSubmitted,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(radii.md),
                                                color = bg,
                                                border = BorderStroke(1.2.dp, borderColor)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(12.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    CompareLetterBadge(choice.id, selected, state.hasSubmitted, choice.isCorrect)
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(5.dp)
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
                                                                text = UxParityHelpers.formatWorkTitle(choice.sentence.source.work),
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
                                        } else {
                                            // Ultra-compact single-line summary for collapsed non-selected distractors
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(radii.sm),
                                                color = colors.surfaceVariant.copy(alpha = 0.6f)
                                            ) {
                                                Text(
                                                    text = "${choice.id} · ${UxParityHelpers.formatWorkTitle(choice.sentence.source.work)} → ${choice.sense.gloss}",
                                                    fontSize = 11.sp,
                                                    color = colors.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = state.hasSubmitted) {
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
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "判断下列两句中加点词「${q.entry.char}」的意义和用法是否相同",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "课内教材句 × 课外迁移句 对照辨析",
                                        fontSize = 11.sp,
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
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        listOf(
                                            Triple("①", q.sentenceA, q.senseA),
                                            Triple("②", q.sentenceB, q.senseB)
                                        ).forEachIndexed { idx, (num, sent, sense) ->
                                            if (idx > 0) HorizontalDivider(color = colors.divider)
                                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                                                    Text(UxParityHelpers.formatWorkTitle(sent.source.work), fontSize = 11.sp, color = colors.textMuted)
                                                    Surface(
                                                        shape = RoundedCornerShape(radii.xs),
                                                        color = if (sent.source.isTextbook) colors.secondaryContainer else colors.surfaceVariant,
                                                        border = BorderStroke(0.5.dp, colors.border)
                                                    ) {
                                                        Text(
                                                            text = if (sent.source.isTextbook) "课内" else "课外/拓展",
                                                            fontSize = 10.sp,
                                                            color = if (sent.source.isTextbook) colors.onSecondaryContainer else colors.textSecondary,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                if (state.hasSubmitted) {
                                                    val formattedSentTrans = UxParityHelpers.formatTranslationDisplay(sent.translation)
                                                    Text(
                                                        text = "义项：${sense.gloss} · ${formattedSentTrans.label}：${formattedSentTrans.displayText}",
                                                        fontSize = 12.sp,
                                                        color = colors.textSecondary,
                                                        modifier = Modifier.padding(start = 24.dp)
                                                    )
                                                }
                                            }
                                        }
                                        HorizontalDivider(color = colors.divider)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.Start
                                        ) {
                                            PinyinToggleChip(
                                                hasPinyin = q.sentenceA.contextPinyin.isNotEmpty() || q.sentenceB.contextPinyin.isNotEmpty(),
                                                showPinyin = state.showPinyin,
                                                onToggle = onTogglePinyin
                                            )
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
                                            onClick = { handleChoiceTap(id, correct) },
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
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RubySentence(
                                            text = q.drill.promptSentence,
                                            highlightSpan = q.drill.highlightSpan,
                                            contextPinyin = q.drill.contextPinyin,
                                            showPinyin = state.showPinyin,
                                            fontSize = 20.sp,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        HorizontalDivider(color = colors.divider)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            PinyinToggleChip(
                                                hasPinyin = q.drill.contextPinyin.isNotEmpty(),
                                                showPinyin = state.showPinyin,
                                                onToggle = onTogglePinyin
                                            )
                                            SpeakSentenceChip(
                                                onClick = {
                                                    onSpeakSentence(
                                                        q.drill.promptSentence,
                                                        q.drill.ttsText,
                                                        q.drill.audioKey
                                                    )
                                                }
                                            )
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

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    q.choices.forEach { choice ->
                                        val isSelected = state.selectedChoiceId == choice.id
                                        ChoiceCardRow(
                                            badge = choice.id,
                                            text = choice.text,
                                            isSelected = isSelected,
                                            hasSubmitted = state.hasSubmitted,
                                            isCorrectOption = choice.isCorrect,
                                            onClick = { handleChoiceTap(choice.id, choice.isCorrect) }
                                        )
                                    }
                                }

                                AnimatedVisibility(
                                    visible = state.hasSubmitted,
                                    enter = fadeIn() + expandVertically()
                                ) {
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

                            is BuiltQuestion.PunctuationDrillQuestion -> {
                                PunctuationDrillContent(
                                    q = q,
                                    state = state,
                                    onSelectSubMode = onSelectPunctSubMode,
                                    onToggleBreak = onTogglePunctBreak,
                                    onSubmit = onSubmitPunctuation,
                                    onRequestHint = onRequestHint,
                                    onTogglePinyin = onTogglePinyin,
                                    onSpeakSentence = onSpeakSentence
                                )
                            }

                            is BuiltQuestion.DictationDrillQuestion -> {
                                DictationDrillContent(
                                    q = q,
                                    state = state,
                                    onSelectGenreFilter = onSelectDictGenreFilter,
                                    onSelectSubMode = onSelectDictSubMode,
                                    onSelectBlankIndex = onSelectDictBlankIndex,
                                    onPickBlankOption = onPickDictBlankOption,
                                    onUpdateBlindInput = onUpdateDictBlindInput,
                                    onSubmit = onSubmitDictation,
                                    onRequestHint = onRequestHint,
                                    onTogglePinyin = onTogglePinyin,
                                    onSpeakSentence = onSpeakSentence
                                )
                            }

                            is BuiltQuestion.TranslationDrillQuestion -> {
                                TranslationDrillContent(
                                    q = q,
                                    state = state,
                                    onSelectSubMode = onSelectTransSubMode,
                                    onSelectPointIndex = onSelectTransPointIndex,
                                    onPickPointOption = onPickTransPointOption,
                                    onUpdateSelfEvalInput = onUpdateTransSelfEvalInput,
                                    onRevealSelfEval = onRevealTransSelfEval,
                                    onToggleSelfEvalCheck = onToggleTransSelfEvalCheck,
                                    onRequestHint = onRequestHint,
                                    onTogglePinyin = onTogglePinyin,
                                    onSpeakSentence = onSpeakSentence
                                )
                            }

                            is BuiltQuestion.CultureDrillQuestion -> {
                                CultureDrillContent(
                                    q = q,
                                    state = state,
                                    onSubmitChoice = { id, correct -> handleChoiceTap(id, correct) },
                                    onRequestHint = onRequestHint,
                                    onTogglePinyin = onTogglePinyin,
                                    onSpeakSentence = onSpeakSentence
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    if (showScopeSheet && activeScopeMode != null) {
        ExamScopeSheet(
            mode = activeScopeMode,
            currentPref = state.examScopes[activeScopeMode.wireValue] ?: ExamScopePref(),
            activeWordbookStage = state.activeWordbookStage,
            onApply = { pref -> onSetExamScope(activeScopeMode, pref) },
            onDismiss = { showScopeSheet = false }
        )
    }
}

@Composable
internal fun PinyinToggleChip(
    hasPinyin: Boolean,
    showPinyin: Boolean,
    onToggle: () -> Unit
) {
    if (!hasPinyin) return
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(radii.sm),
        color = if (showPinyin) colors.secondaryContainer else colors.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                Icons.Outlined.Translate,
                contentDescription = null,
                tint = if (showPinyin) colors.onSecondaryContainer else colors.textSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (showPinyin) "隐藏注音" else "显示注音",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (showPinyin) colors.onSecondaryContainer else colors.textSecondary
            )
        }
    }
}

@Composable
internal fun SpeakSentenceChip(
    onClick: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(radii.sm),
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = "朗读",
                tint = colors.secondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "0.88x 朗读",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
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
        hasSubmitted && isCorrectOption -> colors.onSecondary
        hasSubmitted && isSelected && !isCorrectOption -> colors.onError
        isSelected -> colors.onPrimary
        else -> colors.textSecondary
    }
    val border = when {
        hasSubmitted && isCorrectOption -> colors.success
        hasSubmitted && isSelected && !isCorrectOption -> colors.error
        isSelected -> colors.primary
        else -> colors.border
    }
    Surface(
        modifier = Modifier.size(28.dp),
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
        hasSubmitted && isCorrectOption -> colors.onSecondary
        hasSubmitted && isSelected && !isCorrectOption -> colors.onError
        isSelected -> colors.onPrimary
        else -> colors.textSecondary
    }
    Surface(
        modifier = Modifier.size(26.dp),
        shape = RoundedCornerShape(radii.xs),
        color = bg
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(badge, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = fg)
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
    val reducedMotion = rememberReducedMotion()
    val colorSpec = tween<Color>(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)
    val bgTarget = when {
        hasSubmitted && isCorrectOption -> colors.successBg
        hasSubmitted && isSelected && !isCorrectOption -> colors.errorBg
        isSelected -> colors.primaryContainer.copy(alpha = 0.5f)
        else -> colors.surface
    }
    val borderTarget = when {
        hasSubmitted && isCorrectOption -> colors.success
        hasSubmitted && isSelected && !isCorrectOption -> colors.error
        isSelected -> colors.primary
        else -> colors.border
    }
    val bg by animateColorAsState(bgTarget, colorSpec, label = "choice_bg")
    val borderColor by animateColorAsState(borderTarget, colorSpec, label = "choice_border")
    val contentAlpha by animateFloatAsState(
        targetValue = if (hasSubmitted && !isCorrectOption && !isSelected) 0.55f else 1f,
        animationSpec = tween(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS),
        label = "choice_alpha"
    )
    val compactMuted = hasSubmitted && !isCorrectOption && !isSelected

    Surface(
        onClick = onClick,
        enabled = !hasSubmitted,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (compactMuted) 38.dp else 46.dp)
            .alpha(contentAlpha),
        shape = RoundedCornerShape(radii.md),
        color = bg,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = 13.dp,
                vertical = if (compactMuted) 6.dp else 8.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(19.dp))
            } else if (hasSubmitted && isSelected && !isCorrectOption) {
                Icon(Icons.Outlined.HighlightOff, contentDescription = null, tint = colors.error, modifier = Modifier.size(19.dp))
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
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isCorrect) "✓ 回答正确" else "✗ 再记一次",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isCorrect) colors.success else colors.error
                )
                if (onViewEtymology != null) {
                    Surface(
                        onClick = onViewEtymology,
                        shape = RoundedCornerShape(radii.sm),
                        color = colors.surface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
                            Text("字源详解", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                        }
                    }
                }
            }
            if (!translation.isNullOrBlank()) {
                val formatted = UxParityHelpers.formatTranslationDisplay(translation)
                Text(
                    text = "${formatted.label}：${formatted.displayText}",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = colors.textPrimary
                )
            }
            Text(
                text = explanation,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = colors.textSecondary
            )
        }
    }
}
