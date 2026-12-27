package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.PassageAnnotation
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.ui.components.GrammarTagLabels
import com.sinodrill.app.ui.components.TextbookLabels
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.viewmodel.PassageReaderUiState
import com.sinodrill.app.ui.viewmodel.PassageReaderViewModel
import java.text.NumberFormat
import java.util.Locale

@Composable
fun PassageReaderScreen(
    onBack: () -> Unit,
    onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit,
    viewModel: PassageReaderViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    PassageReaderScreenContent(
        state = state,
        onBack = onBack,
        onToggleTranslations = viewModel::toggleTranslations,
        onSetReaderMode = viewModel::setReaderMode,
        onAdjustFontSize = viewModel::adjustFontSize,
        onToggleBookmark = viewModel::toggleBookmark,
        onSelectAnnotation = { ann -> viewModel.selectAnnotation(ann, null) },
        onSelectAnnotationWithKey = viewModel::selectAnnotation,
        onLookupChar = viewModel::lookupCharacter,
        onDismissLookup = viewModel::dismissLookupSheet,
        onToggleAnnotationBookmark = viewModel::toggleAnnotationBookmark,
        onToggleLookupEntryBookmark = viewModel::toggleLookupEntryBookmark,
        onSpeakParagraph = { text, tts, key -> viewModel.speakParagraph(text, tts, key, null) },
        onSpeakParagraphIndexed = viewModel::speakParagraph,
        onToggleReadAll = viewModel::toggleReadAll,
        onDismissTtsNotice = viewModel::dismissTtsNotice,
        onOpenEntryDetail = onOpenEntryDetail
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PassageReaderScreenContent(
    state: PassageReaderUiState,
    onBack: () -> Unit,
    onToggleTranslations: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSelectAnnotation: (PassageAnnotation?) -> Unit,
    onSpeakParagraph: (text: String, ttsText: String?, audioKey: String?) -> Unit,
    onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit,
    onSetReaderMode: (String) -> Unit = { mode ->
        val wantTrans = mode == "parallel"
        if (wantTrans != state.showTranslations) onToggleTranslations()
    },
    onAdjustFontSize: (Int) -> Unit = {},
    onSelectAnnotationWithKey: (PassageAnnotation, String) -> Unit = { ann, _ -> onSelectAnnotation(ann) },
    onLookupChar: (String) -> Unit = {},
    onDismissLookup: () -> Unit = { onSelectAnnotation(null) },
    onToggleAnnotationBookmark: () -> Unit = {},
    onToggleLookupEntryBookmark: (String) -> Unit = {},
    onSpeakParagraphIndexed: (text: String, ttsText: String?, audioKey: String?, paraIndex: Int?) -> Unit = { t, tts, k, _ ->
        onSpeakParagraph(t, tts, k)
    },
    onToggleReadAll: () -> Unit = {},
    onDismissTtsNotice: () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val segColorSpec = tween<Color>(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)
    val passage = state.passage
    val snackbarHostState = remember { SnackbarHostState() }
    var showFontBar by remember { mutableStateOf(false) }
    var backgroundExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(state.ttsNotice) {
        state.ttsNotice?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onDismissTtsNotice()
        }
    }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Surface(color = colors.background, modifier = Modifier.statusBarsPadding()) {
                Column(modifier = Modifier.animateContentSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = colors.textPrimary)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = passage?.title ?: "课文精读",
                                fontFamily = readingFont,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (passage != null) {
                                Text(
                                    text = "${passage.dynasty} · ${passage.author} · ${TextbookLabels.shortLabel(passage.textbookVolume)}",
                                    fontSize = 11.sp,
                                    color = colors.textMuted
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { showFontBar = !showFontBar }) {
                                Icon(
                                    imageVector = Icons.Outlined.FormatSize,
                                    contentDescription = "调节字号",
                                    tint = if (showFontBar) colors.primary else colors.textSecondary
                                )
                            }
                            IconButton(onClick = onToggleReadAll) {
                                Icon(
                                    imageVector = if (state.isReadingAll) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = if (state.isReadingAll) "停止连读" else "全文连读",
                                    tint = if (state.isReadingAll) colors.accentSeal else colors.textSecondary
                                )
                            }
                            IconButton(onClick = onToggleBookmark) {
                                Icon(
                                    imageVector = if (state.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = "收藏课文",
                                    tint = if (state.bookmarked) colors.accentSeal else colors.textSecondary
                                )
                            }
                        }
                    }

                    // Three Reading Modes Bar (纯文精读 / 逐段对译 / 挖空自测)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(radii.md))
                            .background(colors.surfaceVariant)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        listOf(
                            "plain" to "纯文精读",
                            "parallel" to "逐段对译",
                            "cloze" to "挖空自测"
                        ).forEach { (modeKey, label) ->
                            val active = state.readerMode == modeKey
                            val pillBg by animateColorAsState(if (active) colors.surfaceElevated else colors.surfaceVariant, segColorSpec, label = "reader_mode_bg")
                            val pillFg by animateColorAsState(if (active) colors.primary else colors.textSecondary, segColorSpec, label = "reader_mode_fg")
                            Surface(
                                onClick = {
                                    if (!active) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSetReaderMode(modeKey)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 32.dp),
                                shape = RoundedCornerShape(radii.sm),
                                color = pillBg,
                                border = if (active) BorderStroke(1.dp, colors.border) else null,
                                shadowElevation = if (active) 1.dp else 0.dp
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = pillFg
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = showFontBar) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("正文字号：${state.fontSizeSp}sp", fontSize = 12.sp, color = colors.textSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    onClick = { onAdjustFontSize(-2) },
                                    shape = RoundedCornerShape(radii.sm),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Text("A-", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                                }
                                Surface(
                                    onClick = { onAdjustFontSize(2) },
                                    shape = RoundedCornerShape(radii.sm),
                                    color = colors.surface,
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Text("A+", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
    ) { innerPadding ->
        if (state.loading || passage == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (state.loading) {
                    CircularProgressIndicator(color = colors.primary)
                } else {
                    Surface(
                        shape = RoundedCornerShape(radii.lg),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("未找到该课文内容", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("请先在「课文」或「词书」页面安装对应的统编版教材分册。", fontSize = 12.sp, color = colors.textMuted)
                            Button(onClick = onBack, shape = RoundedCornerShape(radii.md)) {
                                Text("返回课文列表", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!passage.backgroundNote.isNullOrBlank()) {
                Surface(
                    onClick = { backgroundExpanded = !backgroundExpanded },
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surfaceVariant.copy(alpha = 0.65f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val chevronAngle by animateFloatAsState(
                                targetValue = if (backgroundExpanded) 180f else 0f,
                                animationSpec = tween(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard),
                                label = "bg_chevron_rot"
                            )
                            Text("题解与写作背景", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer { rotationZ = chevronAngle }
                            )
                        }
                        Text(
                            text = passage.backgroundNote,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            color = colors.textSecondary,
                            maxLines = if (backgroundExpanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = when (state.readerMode) {
                    "cloze" -> "自测模式：点高亮挖空词核对注释，点任意汉字查全库词典"
                    else -> "轻触任意正文汉字查全库词典，点下划线词看教材原注"
                },
                fontSize = 11.sp,
                color = colors.textMuted
            )

            val isClozeMode = state.readerMode == "cloze"
            val textSize = state.fontSizeSp.sp
            val lineHeightSp = (state.fontSizeSp * 1.85f).sp

            passage.paragraphs.forEachIndexed { listIdx, para ->
                val segments = remember(para.paraIndex, para.text, para.annotations) {
                    UnicodeSpan.segmentParagraphAnnotations(para.paraIndex, para.text, para.annotations)
                }
                val isParaSpeaking = state.activeSpeakingParaIndex == para.paraIndex

                if (listIdx > 0) {
                    HorizontalDivider(color = colors.divider.copy(alpha = 0.6f))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isParaSpeaking) {
                                Modifier
                                    .clip(RoundedCornerShape(radii.md))
                                    .background(colors.primaryContainer.copy(alpha = 0.2f))
                                    .padding(10.dp)
                            } else {
                                Modifier.padding(vertical = 2.dp)
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "〔第 ${para.paraIndex + 1} 段〕",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isParaSpeaking) colors.primary else colors.textMuted
                        )
                        Surface(
                            onClick = {
                                onSpeakParagraphIndexed(
                                    para.text,
                                    para.ttsText,
                                    para.audioKey ?: "${passage.passageId}_p${para.paraIndex}",
                                    para.paraIndex
                                )
                            },
                            shape = RoundedCornerShape(radii.pill),
                            color = if (isParaSpeaking) colors.primary else colors.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = "朗读本段",
                                    tint = if (isParaSpeaking) colors.onPrimary else colors.textSecondary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (isParaSpeaking) "朗读中" else "本段",
                                    fontSize = 11.sp,
                                    color = if (isParaSpeaking) colors.onPrimary else colors.textSecondary
                                )
                            }
                        }
                    }

                    val annotatedText = buildAnnotatedString {
                        for (seg in segments) {
                            val ann = seg.annotation
                            if (ann == null) {
                                // Make EVERY CJK character directly tappable for instant 10k dictionary lookup
                                var utf16 = 0
                                while (utf16 < seg.text.length) {
                                    val cp = seg.text.codePointAt(utf16)
                                    val count = Character.charCount(cp)
                                    val ch = seg.text.substring(utf16, utf16 + count)
                                    if (Character.isIdeographic(cp)) {
                                        val isLookedUp = state.lookupSheet?.annotation == null &&
                                            state.lookupSheet?.title == ch
                                        pushLink(
                                            LinkAnnotation.Clickable(
                                                tag = "${seg.key}_c$utf16",
                                                linkInteractionListener = { onLookupChar(ch) }
                                            )
                                        )
                                        if (isLookedUp) {
                                            pushStyle(
                                                SpanStyle(
                                                    color = colors.highlightTarget,
                                                    background = colors.highlightTargetBg,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            )
                                            append(ch)
                                            pop()
                                        } else {
                                            append(ch)
                                        }
                                        pop()
                                    } else {
                                        append(ch)
                                    }
                                    utf16 += count
                                }
                            } else {
                                val isSelected = state.selectedAnnotation == ann
                                val isRevealedCloze = seg.key in state.revealedClozeKeys
                                pushLink(
                                    LinkAnnotation.Clickable(
                                        tag = seg.key,
                                        linkInteractionListener = { onSelectAnnotationWithKey(ann, seg.key) }
                                    )
                                )
                                val spanStyle = if (isClozeMode && !isRevealedCloze) {
                                    SpanStyle(
                                        color = colors.primary,
                                        textDecoration = TextDecoration.Underline,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    SpanStyle(
                                        color = if (isSelected) colors.highlightTarget else colors.primary,
                                        background = if (isSelected) colors.highlightTargetBg else Color.Unspecified,
                                        textDecoration = TextDecoration.Underline,
                                        fontWeight = if (isSelected || isRevealedCloze) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                                pushStyle(spanStyle)
                                if (isClozeMode && !isRevealedCloze) {
                                    val blankCount = seg.text.codePointCount(0, seg.text.length).coerceIn(1, 4)
                                    append("＿".repeat(blankCount))
                                } else {
                                    append(seg.text)
                                }
                                pop()
                                pop()
                            }
                        }
                    }

                    Text(
                        text = annotatedText,
                        fontFamily = readingFont,
                        fontSize = textSize,
                        lineHeight = lineHeightSp,
                        letterSpacing = 0.03.em,
                        color = colors.textPrimary
                    )

                    if (state.showTranslations) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.5.dp)
                                    .fillMaxHeight()
                                    .background(colors.secondary.copy(alpha = 0.45f))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = para.translation,
                                fontSize = (state.fontSizeSp - 4).coerceAtLeast(13).sp,
                                lineHeight = ((state.fontSizeSp - 4).coerceAtLeast(13) * 1.55f).sp,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    // Unified Instant Dictionary & Textbook Annotation BottomSheet
    val sheet = state.lookupSheet ?: state.selectedAnnotation?.let { ann ->
        com.sinodrill.app.ui.viewmodel.ReaderLookupSheetState(title = ann.surface, annotation = ann)
    }
    if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = onDismissLookup,
            containerColor = colors.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val ann = sheet.annotation
                if (ann != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = ann.surface,
                                fontFamily = readingFont,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.highlightTarget
                            )
                            if (!ann.pinyin.isNullOrBlank()) {
                                Text(
                                    text = "[${ann.pinyin}]",
                                    fontSize = 14.sp,
                                    color = colors.pinyinText,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                            Surface(shape = RoundedCornerShape(radii.xs), color = colors.secondaryContainer) {
                                Text(
                                    text = "教材课下注释",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                            ann.grammarTags.forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(radii.xs),
                                    color = colors.grammarTagBg
                                ) {
                                    Text(
                                        text = GrammarTagLabels.labelFor(tag),
                                        fontSize = 11.sp,
                                        color = colors.grammarTagText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        if (!ann.senseId.isNullOrBlank() || !ann.entryId.isNullOrBlank() || sheet.dictEntries.isNotEmpty()) {
                            Surface(
                                onClick = onToggleAnnotationBookmark,
                                shape = RoundedCornerShape(radii.pill),
                                color = if (sheet.annotationBookmarked) colors.primaryContainer else colors.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (sheet.annotationBookmarked) colors.primary else colors.border
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (sheet.annotationBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                        contentDescription = "收藏生词",
                                        tint = if (sheet.annotationBookmarked) colors.accentSeal else colors.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (sheet.annotationBookmarked) "已收生词" else "收藏生词",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (sheet.annotationBookmarked) colors.onPrimaryContainer else colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = ann.gloss,
                        fontSize = 16.sp,
                        lineHeight = 23.sp,
                        color = colors.textPrimary
                    )
                } else {
                    Text(
                        text = "全库秒查 · 「${sheet.title}」",
                        fontFamily = readingFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary
                    )
                }

                if (sheet.loadingDict) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.primary)
                        Text("正在检索内置词典与《说文解字》…", fontSize = 12.sp, color = colors.textMuted)
                    }
                } else if (sheet.dictEntries.isNotEmpty()) {
                    HorizontalDivider(color = colors.divider)
                    sheet.dictEntries.forEach { (entry, _) ->
                        val branch = entry.etymologyBranches.firstOrNull()
                        val isBm = entry.entryId in sheet.bookmarkedEntryIds
                        val cleanSenses = entry.senses
                            .sortedBy { if (it.textbookGlossAlign.isNotBlank() || it.pos != "字源") 0 else 1 }
                            .take(4)

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(radii.md),
                            color = colors.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                        Text(
                                            text = entry.char,
                                            fontFamily = readingFont,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textPrimary
                                        )
                                        if (branch != null && branch.tradForm != entry.char) {
                                            Text("正体 ${branch.tradForm}", fontSize = 12.sp, color = colors.textSecondary)
                                        }
                                        val py = cleanSenses.map { it.pinyin }.filter { it.isNotBlank() }.distinct().joinToString("/")
                                        if (py.isNotBlank()) {
                                            Text(py, fontSize = 12.sp, color = colors.pinyinText, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    IconButton(
                                        onClick = { onToggleLookupEntryBookmark(entry.entryId) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isBm) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                            contentDescription = "收藏",
                                            tint = if (isBm) colors.accentSeal else colors.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                cleanSenses.forEachIndexed { idx, s ->
                                    Text(
                                        text = "${idx + 1}. [${s.pos}] ${s.gloss}",
                                        fontSize = 13.sp,
                                        color = colors.textPrimary
                                    )
                                }
                                if (branch != null && branch.shuowenRaw.isNotBlank()) {
                                    Text(
                                        text = "《说文》：${UnicodeSpan.normalizeDisplayCjk(branch.shuowenRaw)}",
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = {
                                        val senseId = ann?.senseId ?: cleanSenses.firstOrNull()?.senseId
                                        onDismissLookup()
                                        onOpenEntryDetail(entry.entryId, senseId)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.sm)
                                ) {
                                    Icon(Icons.Outlined.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("查看「${entry.char}」完整词典释义与字源", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                } else if (ann == null) {
                    val countDesc = sheet.extraDictEntriesCount?.takeIf { it > 0 }?.let {
                        "${NumberFormat.getIntegerInstance(Locale.US).format(it)} 词"
                    } ?: "万余词条"
                    Text(
                        text = if (sheet.extraDictInstalled) {
                            "当前词典索引暂未收录「${sheet.title}」。"
                        } else {
                            "核心考纲词库暂未收录「${sheet.title}」。前往「词典」标签页下载《说文》全库扩展词典（$countDesc），即可点击正文任意汉字秒查！"
                        },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = colors.textSecondary
                    )
                } else if (!ann.entryId.isNullOrBlank()) {
                    Button(
                        onClick = {
                            val eid = ann.entryId
                            val sid = ann.senseId
                            onDismissLookup()
                            onOpenEntryDetail(eid, sid)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md)
                    ) {
                        Icon(Icons.Outlined.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("跳转到「${ann.surface}」说文字源图谱", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
