package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.DictationDiffOp
import com.sinodrill.app.core.quiz.DictationEngine
import com.sinodrill.app.core.quiz.PunctuationEngine
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.ui.viewmodel.StudyUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PunctuationDrillContent(
    q: BuiltQuestion.PunctuationDrillQuestion,
    state: StudyUiState,
    onSelectSubMode: (String) -> Unit,
    onToggleBreak: (Int) -> Unit,
    onSubmit: () -> Unit,
    onRequestHint: () -> Unit,
    onTogglePinyin: () -> Unit,
    onSpeakSentence: (String, String, String) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val chars = PunctuationEngine.toCodePointStrings(q.drill.rawText)
    val hasCandidateSlots = q.drill.candidateSlots.isNotEmpty()
    val effectiveSubMode = if (state.punctSubMode == "slots" && hasCandidateSlots) "slots" else "free"
    val slotLetterMap = q.drill.candidateSlots.mapIndexed { idx, breakPos ->
        breakPos to ('A' + idx).toString()
    }.toMap()
    val pinyinByIndex = q.drill.contextPinyin.associateBy { it.index }
    val hasPinyin = q.drill.contextPinyin.isNotEmpty()
    val visibleClues = if (state.hasSubmitted) {
        q.drill.clueSpans
    } else {
        q.drill.clueSpans.take(state.punctRevealedClueCount)
    }

    fun inClueSpan(cpIdx: Int): Boolean {
        return visibleClues.any { cs ->
            val s = cs.span.getOrElse(0) { 0 }
            val e = cs.span.getOrElse(1) { s }
            cpIdx in s until e
        }
    }

    // Header + Sub-mode switcher (自由插 / vs 新高考 A–H 涂卡)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${UxParityHelpers.formatWorkTitle(q.drill.source.work)} · 难度 ${"★".repeat(q.drill.difficulty)}",
            fontSize = 12.sp,
            color = colors.textMuted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = effectiveSubMode == "free",
                onClick = { onSelectSubMode("free") },
                enabled = !state.hasSubmitted,
                label = { Text("自由插 /", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.primaryContainer,
                    selectedLabelColor = colors.onPrimaryContainer
                )
            )
            if (hasCandidateSlots) {
                FilterChip(
                    selected = effectiveSubMode == "slots",
                    onClick = { onSelectSubMode("slots") },
                    enabled = !state.hasSubmitted,
                    label = { Text("涂卡 A–${('A' + q.drill.candidateSlots.size - 1)}", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.primaryContainer,
                        selectedLabelColor = colors.onPrimaryContainer
                    )
                )
            }
        }
    }

    // Main Interactive Text Card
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
                text = if (effectiveSubMode == "slots") {
                    "新高考涂卡模式：请选出需要断开的 ${q.drill.breakIndices.size} 处（已选 ${state.punctSelectedBreaks.size} 处）"
                } else {
                    "点击字缝插入 / 完成断句（已断 ${state.punctSelectedBreaks.size} 处）"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.secondary
            )

            if (!state.hasSubmitted) {
                val punctHaptics = LocalHapticFeedback.current
                val punctReduced = com.sinodrill.app.ui.components.rememberReducedMotion()
                val punctSpec = tween<Color>(
                    if (punctReduced) 0 else com.sinodrill.app.core.theme.SinoDrillMotion.FAST_MS,
                    easing = com.sinodrill.app.core.theme.SinoDrillMotion.EasingStandard
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    chars.forEachIndexed { idx, ch ->
                        val isClue = inClueSpan(idx)
                        val py = if (state.showPinyin) pinyinByIndex[idx]?.pinyin else null
                        val breakPos = idx + 1

                        // Character cell: right-half tap in free mode toggles trailing slash (QUIZ_ENGINE_SPEC §7.4)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .align(Alignment.Bottom)
                                .then(
                                    if (effectiveSubMode == "free") {
                                        Modifier.pointerInput(idx, chars.size) {
                                            detectTapGestures { offset ->
                                                val toggleAfter = offset.x >= size.width * 0.45f || idx == 0
                                                val targetBreak = if (toggleAfter) breakPos else idx
                                                if (targetBreak in 1 until chars.size) {
                                                    onToggleBreak(targetBreak)
                                                }
                                            }
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .background(
                                    if (isClue) colors.infoBg else colors.surface,
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 3.dp, vertical = 2.dp)
                        ) {
                            if (py != null) {
                                Text(
                                    text = py,
                                    fontSize = 9.sp,
                                    color = colors.pinyinText,
                                    lineHeight = 11.sp
                                )
                            }
                            Text(
                                text = ch,
                                fontFamily = readingFont,
                                fontSize = 23.sp,
                                fontWeight = if (isClue) FontWeight.Bold else FontWeight.Medium,
                                color = if (isClue) colors.info else colors.textPrimary
                            )
                        }

                        // Inter-character break boundary k = idx + 1 (half-open prefix after chars[idx])
                        if (breakPos < chars.size) {
                            val selected = breakPos in state.punctSelectedBreaks
                            val slotLetter = slotLetterMap[breakPos]
                            if (effectiveSubMode == "free") {
                                val slotBg by animateColorAsState(
                                    if (selected) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.45f),
                                    punctSpec,
                                    label = "punct_slot_bg"
                                )
                                val slotFg by animateColorAsState(
                                    if (selected) colors.primary else colors.textMuted,
                                    punctSpec,
                                    label = "punct_slot_fg"
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.Bottom)
                                        .widthIn(min = 36.dp)
                                        .heightIn(min = 40.dp)
                                        .clickable {
                                            punctHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleBreak(breakPos)
                                        }
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = slotBg,
                                        border = if (selected) BorderStroke(1.2.dp, colors.primary) else null
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = if (selected) 8.dp else 5.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = if (selected) "/" else "·",
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = slotFg
                                            )
                                        }
                                    }
                                }
                            } else if (slotLetter != null) {
                                val omrBg by animateColorAsState(
                                    if (selected) colors.primary else colors.secondaryContainer,
                                    punctSpec,
                                    label = "punct_omr_bg"
                                )
                                val omrFg by animateColorAsState(
                                    if (selected) colors.onPrimary else colors.onSecondaryContainer,
                                    punctSpec,
                                    label = "punct_omr_fg"
                                )
                                Surface(
                                    onClick = {
                                        punctHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleBreak(breakPos)
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    color = omrBg,
                                    border = BorderStroke(1.dp, if (selected) colors.primary else colors.border),
                                    modifier = Modifier
                                        .align(Alignment.Bottom)
                                        .heightIn(min = 32.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 7.dp)
                                    ) {
                                        Text(
                                            text = slotLetter,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = omrFg
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (effectiveSubMode == "slots") {
                    HorizontalDivider(color = colors.divider)
                    Text("答题卡涂点（与句中字母联动）", fontSize = 11.sp, color = colors.textMuted)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        q.drill.candidateSlots.forEachIndexed { idx, breakPos ->
                            val letter = ('A' + idx).toString()
                            val selected = breakPos in state.punctSelectedBreaks
                            Surface(
                                onClick = { onToggleBreak(breakPos) },
                                shape = RoundedCornerShape(radii.sm),
                                color = if (selected) colors.primary else colors.surfaceVariant,
                                border = BorderStroke(1.dp, if (selected) colors.primary else colors.border),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = letter,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) colors.onPrimary else colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Graded Diff Display
                val grade = state.punctGrade
                val requiredSet = q.drill.breakIndices.toSet()
                val acceptedExtraSet = grade?.acceptedExtraBreaks?.toSet().orEmpty()
                val wrongSet = grade?.wrongBreaks?.toSet().orEmpty()
                val missedSet = grade?.missedBreaks?.toSet().orEmpty()

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    chars.forEachIndexed { idx, ch ->
                        Text(
                            text = ch,
                            fontFamily = readingFont,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary
                        )
                        val k = idx + 1
                        if (k < chars.size) {
                            when {
                                k in requiredSet && k !in missedSet -> GradeSlashBadge("/", colors.success, colors.successBg)
                                k in acceptedExtraSet -> GradeSlashBadge("可/", colors.warning, colors.warningBg)
                                k in missedSet -> GradeSlashBadge("漏/", colors.primary, colors.primaryContainer)
                                k in wrongSet -> GradeSlashBadge("误/", colors.error, colors.errorBg)
                            }
                        }
                    }
                }

                Text(
                    text = "标准标点：${q.drill.punctuatedText}",
                    fontFamily = readingFont,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = colors.secondary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            AnimatedVisibility(visible = state.hintVisible && !state.hasSubmitted && visibleClues.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.infoBg
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "断句线索（${visibleClues.size}/${q.drill.clueSpans.size}）",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.info
                            )
                            if (state.punctRevealedClueCount == 1 && q.drill.clueSpans.size >= 2) {
                                Text(
                                    text = "首次提示不扣分",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.success
                                )
                            }
                        }
                        visibleClues.forEach { cs ->
                            Text(
                                text = "• [${cs.label}] ${cs.explanation}",
                                fontSize = 12.sp,
                                color = colors.info
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.divider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PinyinToggleChip(
                        hasPinyin = hasPinyin,
                        showPinyin = state.showPinyin,
                        onToggle = onTogglePinyin
                    )
                    if (!state.hasSubmitted && q.drill.clueSpans.isNotEmpty()) {
                        val revealed = state.punctRevealedClueCount
                        val totalClues = q.drill.clueSpans.size
                        val hintLabel = when {
                            revealed <= 0 -> "思路提示"
                            revealed < totalClues -> "再看提示 ($revealed/$totalClues)"
                            else -> "已全部提示 ($revealed/$totalClues)"
                        }
                        Surface(
                            onClick = onRequestHint,
                            enabled = revealed < totalClues,
                            shape = RoundedCornerShape(radii.sm),
                            color = if (revealed > 0) colors.infoBg else colors.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Lightbulb,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (revealed > 0) colors.info else colors.textSecondary
                                )
                                Text(
                                    text = hintLabel,
                                    fontSize = 11.sp,
                                    color = if (revealed > 0) colors.info else colors.textSecondary
                                )
                            }
                        }
                    }
                }
                SpeakSentenceChip(
                    onClick = { onSpeakSentence(q.drill.punctuatedText, q.drill.ttsText, q.drill.audioKey) }
                )
            }
        }
    }

    if (state.hasSubmitted) {
        val grade = state.punctGrade
        val formattedTrans = UxParityHelpers.formatTranslationDisplay(q.drill.translation)
        val explanation = buildString {
            if (q.drill.clueSpans.isNotEmpty()) {
                append(q.drill.clueSpans.joinToString("\n") { "• [${it.label}] ${it.explanation}" })
            }
            if (grade != null && !grade.isCorrect) {
                if (isNotEmpty()) append("\n")
                append("错漏统计：漏断 ${grade.missedBreaks.size} 处 · 误断 ${grade.wrongBreaks.size} 处")
            }
        }.ifBlank { "断句依据语意停顿、对话标志与虚词结构。" }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.lg),
            color = if (state.isCorrect) colors.successBg.copy(alpha = 0.65f) else colors.errorBg.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, if (state.isCorrect) colors.success else colors.error)
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (state.isCorrect) "✓ 断句完全正确" else "✗ 需调整停顿位置",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.isCorrect) colors.success else colors.error
                )
                Text(
                    text = "${formattedTrans.label}：${formattedTrans.displayText}",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = colors.textPrimary
                )
                Text(text = explanation, fontSize = 12.sp, lineHeight = 18.sp, color = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun GradeSlashBadge(
    label: String,
    fg: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(1.dp, fg)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun DictationDrillContent(
    q: BuiltQuestion.DictationDrillQuestion,
    state: StudyUiState,
    onSelectGenreFilter: (String) -> Unit,
    onSelectSubMode: (String) -> Unit,
    onSelectBlankIndex: (Int) -> Unit,
    onPickBlankOption: (String) -> Unit,
    onUpdateBlindInput: (String) -> Unit,
    onSubmit: () -> Unit,
    onRequestHint: () -> Unit,
    onTogglePinyin: () -> Unit = {},
    onSpeakSentence: (String, String, String) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val blanks = q.drill.errorProneBlanks
    val hasPinyin = q.drill.contextPinyin.isNotEmpty()
    val pinyinByIndex = q.drill.contextPinyin.associateBy { it.index }

    // Genre Filter (only when not locked in special mistake queue) + SubMode Toggle
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.queueSource == "daily") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("all" to "全部体裁", "prose" to "必背古文", "poetry" to "必背诗词").forEach { (key, label) ->
                    FilterChip(
                        selected = state.dictGenreFilter == key,
                        onClick = { onSelectGenreFilter(key) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.secondaryContainer,
                            selectedLabelColor = colors.onSecondaryContainer
                        )
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = UxParityHelpers.formatWorkTitle(q.drill.source.work) + (q.drill.source.author?.let { " · $it" }.orEmpty()),
                fontSize = 12.sp,
                color = colors.textMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = state.dictSubMode == "tiles",
                    onClick = { onSelectSubMode("tiles") },
                    enabled = !state.hasSubmitted,
                    label = { Text("挖空点选", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.primaryContainer,
                        selectedLabelColor = colors.onPrimaryContainer
                    )
                )
                FilterChip(
                    selected = state.dictSubMode == "blind",
                    onClick = { onSelectSubMode("blind") },
                    enabled = !state.hasSubmitted,
                    label = { Text("全句默写", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.primaryContainer,
                        selectedLabelColor = colors.onPrimaryContainer
                    )
                )
            }
        }
    }

    // Contextual Exam Scenario Prompt Card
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
            Text(
                text = q.drill.scenarioPrompt,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )

            HorizontalDivider(color = colors.divider)

            if (state.dictSubMode == "tiles") {
                // Sub-mode 5A: Interactive Blank Slots inside quote_text
                val chars = PunctuationEngine.toCodePointStrings(q.drill.quoteText)
                val blankStarts = blanks.mapIndexed { idx, b -> b.span[0] to idx }.toMap()

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var cpIdx = 0
                    while (cpIdx < chars.size) {
                        val bIdx = blankStarts[cpIdx]
                        if (bIdx != null) {
                            val blank = blanks[bIdx]
                            val spanEnd = blank.span.getOrElse(1) { cpIdx + 1 }.coerceAtLeast(cpIdx + 1)
                            val chosen = state.dictBlankAnswers[bIdx]
                            val isActive = !state.hasSubmitted && state.dictActiveBlankIndex == bIdx
                            val isBlankRight = state.hasSubmitted && chosen == blank.char
                            val isBlankWrong = state.hasSubmitted && chosen != blank.char
                            val py = if (state.showPinyin) pinyinByIndex[cpIdx]?.pinyin else null

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.align(Alignment.Bottom)
                            ) {
                                if (py != null) {
                                    Text(text = py, fontSize = 9.sp, color = colors.pinyinText, lineHeight = 11.sp)
                                }
                                Surface(
                                    onClick = { if (!state.hasSubmitted) onSelectBlankIndex(bIdx) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = when {
                                        isBlankRight -> colors.successBg
                                        isBlankWrong -> colors.errorBg
                                        isActive -> colors.primaryContainer
                                        chosen != null -> colors.secondaryContainer
                                        else -> colors.surfaceVariant
                                    },
                                    border = BorderStroke(
                                        width = if (isActive) 2.dp else 1.dp,
                                        color = when {
                                            isBlankRight -> colors.success
                                            isBlankWrong -> colors.error
                                            isActive -> colors.primary
                                            else -> colors.border
                                        }
                                    )
                                ) {
                                    Text(
                                        text = if (state.hasSubmitted) {
                                            if (isBlankWrong) "${chosen ?: "□"}→${blank.char}" else blank.char
                                        } else {
                                            chosen ?: "(${bIdx + 1})"
                                        },
                                        fontFamily = readingFont,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isBlankRight -> colors.success
                                            isBlankWrong -> colors.error
                                            isActive -> colors.onPrimaryContainer
                                            else -> colors.textPrimary
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            cpIdx = spanEnd
                        } else {
                            val py = if (state.showPinyin) pinyinByIndex[cpIdx]?.pinyin else null
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.align(Alignment.Bottom)
                            ) {
                                if (py != null) {
                                    Text(text = py, fontSize = 9.sp, color = colors.pinyinText, lineHeight = 11.sp)
                                }
                                Text(
                                    text = chars[cpIdx],
                                    fontFamily = readingFont,
                                    fontSize = 21.sp,
                                    color = colors.textPrimary
                                )
                            }
                            cpIdx += 1
                        }
                    }
                }
            } else {
                // Sub-mode 5B: Full-Sentence Keyboard Blind Write
                if (!state.hasSubmitted) {
                    val bringIntoViewRequester = remember { BringIntoViewRequester() }
                    val scope = rememberCoroutineScope()
                    OutlinedTextField(
                        value = state.dictBlindInput,
                        onValueChange = onUpdateBlindInput,
                        label = { Text("输入完整默写名句（标点与空格可忽略）", fontSize = 12.sp) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(bringIntoViewRequester)
                            .imePadding()
                            .onFocusEvent { focusState ->
                                if (focusState.isFocused) {
                                    scope.launch { bringIntoViewRequester.bringIntoView() }
                                }
                            }
                    )
                } else {
                    val blindGrade = state.dictBlindGrade
                    if (blindGrade != null) {
                        val diffString = buildAnnotatedString {
                            for (op in blindGrade.diffOps) {
                                when (op) {
                                    is DictationDiffOp.Equal -> {
                                        pushStyle(SpanStyle(color = colors.success, fontWeight = FontWeight.Medium))
                                        append(op.char)
                                        pop()
                                    }
                                    is DictationDiffOp.Substitute -> {
                                        pushStyle(SpanStyle(color = colors.error, textDecoration = TextDecoration.LineThrough))
                                        append(op.actual)
                                        pop()
                                        pushStyle(SpanStyle(color = colors.primary, fontWeight = FontWeight.Bold))
                                        append("(${op.expected})")
                                        pop()
                                    }
                                    is DictationDiffOp.Delete -> {
                                        pushStyle(SpanStyle(color = colors.error, background = colors.errorBg, fontWeight = FontWeight.Bold))
                                        append("[漏:${op.expected}]")
                                        pop()
                                    }
                                    is DictationDiffOp.Insert -> {
                                        pushStyle(SpanStyle(color = colors.textMuted, textDecoration = TextDecoration.LineThrough))
                                        append("+${op.actual}")
                                        pop()
                                    }
                                }
                            }
                        }
                        Text(
                            text = diffString,
                            fontFamily = readingFont,
                            fontSize = 20.sp,
                            lineHeight = 30.sp
                        )
                    }
                    Text(
                        text = "原文：${q.drill.quoteText}",
                        fontFamily = readingFont,
                        fontSize = 15.sp,
                        color = colors.secondary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            AnimatedVisibility(visible = state.hintVisible && !state.hasSubmitted) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.infoBg
                ) {
                    val hintText = if (state.dictSubMode == "tiles") {
                        val b = blanks.getOrNull(state.dictActiveBlankIndex)
                        if (b != null) {
                            val maskedTip = if (b.char.isNotEmpty()) b.tip.replace(b.char, "□") else b.tip
                            "第 ${state.dictActiveBlankIndex + 1} 空辨析线索：$maskedTip"
                        } else ""
                    } else {
                        "句首结构提示：${DictationEngine.buildFirstCharClue(q.drill.quoteText)}"
                    }
                    Text(
                        text = hintText,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = colors.info,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PinyinToggleChip(
                        hasPinyin = hasPinyin,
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
                                Icon(Icons.Outlined.Lightbulb, contentDescription = null, modifier = Modifier.size(14.dp), tint = if (state.hintVisible) colors.info else colors.textSecondary)
                                Text(
                                    text = if (state.dictSubMode == "tiles") "易错提示" else "句首提示",
                                    fontSize = 11.sp,
                                    color = if (state.hintVisible) colors.info else colors.textSecondary
                                )
                            }
                        }
                    }
                }

                SpeakSentenceChip(
                    onClick = { onSpeakSentence(q.drill.quoteText, q.drill.ttsText, q.drill.audioKey) }
                )
            }
        }
    }

    if (!state.hasSubmitted) {
        if (state.dictSubMode == "tiles") {
            val activeIdx = state.dictActiveBlankIndex.coerceIn(0, (blanks.size - 1).coerceAtLeast(0))
            val options = state.dictBlankOptions.getOrNull(activeIdx).orEmpty()
            val selectedOpt = state.dictBlankAnswers[activeIdx]

            Text(
                text = "为第 ${activeIdx + 1} 空（共 ${blanks.size} 空）选字",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { ch ->
                    val chosen = ch == selectedOpt
                    Surface(
                        onClick = { onPickBlankOption(ch) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                        shape = RoundedCornerShape(radii.md),
                        color = if (chosen) colors.primaryContainer else colors.surface,
                        border = BorderStroke(1.2.dp, if (chosen) colors.primary else colors.border)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = ch,
                                fontFamily = readingFont,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (chosen) colors.onPrimaryContainer else colors.textPrimary
                            )
                        }
                    }
                }
            }
        }
    } else {
        // Post-Answer Card showing missed error-prone blank tips + translation
        val missedChars = state.dictBlindGrade?.missedErrorProneBlanks?.toSet().orEmpty()
        val formattedTrans = UxParityHelpers.formatTranslationDisplay(q.drill.translation)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.lg),
            color = if (state.isCorrect) colors.successBg.copy(alpha = 0.65f) else colors.errorBg.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, if (state.isCorrect) colors.success else colors.error)
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (state.isCorrect) "全部答对" else "易错字需巩固",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.isCorrect) colors.success else colors.error
                )
                Text(
                    text = "${formattedTrans.label}：${formattedTrans.displayText}",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = colors.textPrimary
                )
                blanks.forEach { blank ->
                    val isMissed = blank.char in missedChars
                    Text(
                        text = "${if (isMissed) "⚠ " else "• "}「${blank.char}」：${blank.tip}",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontWeight = if (isMissed) FontWeight.Bold else FontWeight.Normal,
                        color = if (isMissed) colors.error else colors.textSecondary
                    )
                }
            }
        }
    }
}
