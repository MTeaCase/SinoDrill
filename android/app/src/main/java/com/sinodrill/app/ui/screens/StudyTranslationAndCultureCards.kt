package com.sinodrill.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Checkbox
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
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.BuiltQuestion
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.TranslationEngine
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.ui.components.RubySentence
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.viewmodel.StudyUiState

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun TranslationDrillContent(
    q: BuiltQuestion.TranslationDrillQuestion,
    state: StudyUiState,
    onSelectSubMode: (String) -> Unit,
    onSelectPointIndex: (Int) -> Unit,
    onPickPointOption: (Int, String) -> Unit,
    onUpdateSelfEvalInput: (String) -> Unit,
    onRevealSelfEval: () -> Unit,
    onToggleSelfEvalCheck: (Int) -> Unit,
    onRequestHint: () -> Unit,
    onTogglePinyin: () -> Unit,
    onSpeakSentence: (String, String, String) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val points = q.drill.scoringPoints
    val activeIdx = state.transActivePointIndex.coerceIn(0, (points.size - 1).coerceAtLeast(0))

    // Header + Sub-mode toggle (6A 采分点选译 / 6B 整句自译核对)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "句子翻译 · ${UxParityHelpers.formatWorkTitle(q.drill.source.work)}",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("blanks" to "采分点选译", "self_eval" to "整句自译").forEach { (key, label) ->
                FilterChip(
                    selected = state.transSubMode == key,
                    enabled = !state.hasSubmitted,
                    onClick = { onSelectSubMode(key) },
                    label = { Text(label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.primaryContainer,
                        selectedLabelColor = colors.onPrimaryContainer
                    )
                )
            }
        }
    }

    // Source sentence card
    val (pointFgColors, pointBgColors) = remember(
        q.drill.sourceText,
        points,
        activeIdx,
        state.transSubMode,
        state.hasSubmitted,
        state.transPointAnswers,
        colors
    ) {
        val fgMap = mutableMapOf<Int, androidx.compose.ui.graphics.Color>()
        val bgMap = mutableMapOf<Int, androidx.compose.ui.graphics.Color>()
        val sourceText = q.drill.sourceText
        var searchFromUtf16 = 0
        points.forEachIndexed { idx, sp ->
            val term = sp.term
            if (term.isNotBlank()) {
                val matchUtf16 = sourceText.indexOf(term, startIndex = searchFromUtf16)
                    .takeIf { it >= 0 }
                    ?: sourceText.indexOf(term)
                if (matchUtf16 >= 0) {
                    val startCp = sourceText.codePointCount(0, matchUtf16)
                    val termCpCount = term.codePointCount(0, term.length)
                    val selected = state.transSubMode == "blanks" && idx == activeIdx && !state.hasSubmitted
                    val picked = state.transPointAnswers[idx]
                    val isRight = state.hasSubmitted && picked == sp.correctTranslation
                    val isWrong = state.hasSubmitted && picked != null && picked != sp.correctTranslation
                    val fg = when {
                        isRight -> colors.success
                        isWrong -> colors.error
                        selected -> colors.highlightTarget
                        else -> colors.secondary
                    }
                    val bg = when {
                        isRight -> colors.successBg
                        isWrong -> colors.errorBg
                        selected -> colors.highlightTargetBg.copy(alpha = 0.55f)
                        else -> colors.secondaryContainer.copy(alpha = 0.35f)
                    }
                    for (offset in 0 until termCpCount) {
                        fgMap[startCp + offset] = fg
                        bgMap[startCp + offset] = bg
                    }
                    if (matchUtf16 >= searchFromUtf16) {
                        searchFromUtf16 = matchUtf16 + term.length
                    }
                }
            }
        }
        fgMap to bgMap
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
                text = q.drill.sourceText,
                contextPinyin = q.drill.contextPinyin,
                showPinyin = state.showPinyin,
                fontSize = 18.sp,
                horizontalArrangement = Arrangement.Start,
                perCharHighlightColors = pointFgColors,
                perCharHighlightBackgrounds = pointBgColors,
                modifier = Modifier.fillMaxWidth()
            )
            // Numbered scoring-point badges (never leak translation before submission!)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                points.forEachIndexed { idx, sp ->
                    val selected = state.transSubMode == "blanks" && idx == activeIdx && !state.hasSubmitted
                    val picked = state.transPointAnswers[idx]
                    val isRight = state.hasSubmitted && picked == sp.correctTranslation
                    val isWrong = state.hasSubmitted && picked != null && picked != sp.correctTranslation
                    val bg = when {
                        isRight -> colors.successBg
                        isWrong -> colors.errorBg
                        selected -> colors.primaryContainer
                        else -> colors.surfaceVariant
                    }
                    val fg = when {
                        isRight -> colors.success
                        isWrong -> colors.error
                        selected -> colors.onPrimaryContainer
                        else -> colors.textSecondary
                    }
                    Surface(
                        onClick = { if (state.transSubMode == "blanks" && !state.hasSubmitted) onSelectPointIndex(idx) },
                        shape = RoundedCornerShape(radii.xs),
                        color = bg,
                        border = if (selected) BorderStroke(1.dp, colors.primary) else null
                    ) {
                        val showTypeHint = state.hintVisible && idx == state.transHintPointIndex && !state.hasSubmitted
                        val typeSuffix = if (showTypeHint) " · ${TranslationEngine.pointTypeLabel(sp.pointType)}" else ""
                        Text(
                            text = "${idx + 1}. ${sp.term}$typeSuffix",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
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
                        hasPinyin = q.drill.contextPinyin.isNotEmpty(),
                        showPinyin = state.showPinyin,
                        onToggle = onTogglePinyin
                    )
                    SpeakSentenceChip {
                        onSpeakSentence(q.drill.sourceText, q.drill.ttsText, q.drill.audioKey)
                    }
                }
                if (!state.hasSubmitted) {
                    Surface(
                        onClick = onRequestHint,
                        shape = RoundedCornerShape(radii.sm),
                        color = colors.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Lightbulb, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("提示考点", fontSize = 11.sp, color = colors.textSecondary)
                        }
                    }
                }
            }
        }
    }

    if (state.transSubMode == "blanks") {
        val activePoint = points.getOrNull(activeIdx)
        val options = state.transPointOptions.getOrNull(activeIdx).orEmpty()
        if (activePoint != null && !state.hasSubmitted) {
            Text(
                text = "请选择第 ${activeIdx + 1} 处「${activePoint.term}」的准确译文",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { optIdx, text ->
                    val chosen = state.transPointAnswers[activeIdx] == text
                    val badge = ('A' + optIdx).toString()
                    Surface(
                        onClick = { onPickPointOption(activeIdx, text) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md),
                        color = if (chosen) colors.primaryContainer else colors.surface,
                        border = BorderStroke(if (chosen) 1.5.dp else 1.dp, if (chosen) colors.primary else colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(badge, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (chosen) colors.primary else colors.textMuted)
                            Text(text, fontSize = 14.sp, color = if (chosen) colors.onPrimaryContainer else colors.textPrimary)
                        }
                    }
                }
            }
        }
    } else {
        // Sub-Mode 6B: Full-Sentence Self-Evaluation
        if (!state.transSelfEvalRevealed && !state.hasSubmitted) {
            val bringIntoViewRequester = remember { BringIntoViewRequester() }
            val scope = rememberCoroutineScope()
            OutlinedTextField(
                value = state.transSelfEvalInput,
                onValueChange = onUpdateSelfEvalInput,
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(bringIntoViewRequester)
                    .imePadding()
                    .onFocusEvent { focusState ->
                        if (focusState.isFocused) {
                            scope.launch { bringIntoViewRequester.bringIntoView() }
                        }
                    },
                minLines = 3,
                placeholder = { Text("先在心里或输入框译出整句，再点击下方「核对采分点」", fontSize = 13.sp) }
            )
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                color = colors.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("参考译文", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
                    Text(q.drill.referenceTranslation, fontSize = 14.sp, lineHeight = 22.sp, color = colors.textPrimary)
                    HorizontalDivider(color = colors.divider)
                    Text("自评勾选（${state.transSelfEvalChecked.size} / ${points.size + 1}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
                    points.forEachIndexed { idx, sp ->
                        val checked = idx in state.transSelfEvalChecked
                        Surface(
                            onClick = { if (!state.hasSubmitted) onToggleSelfEvalCheck(idx) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(radii.sm),
                            color = if (checked) colors.successBg.copy(alpha = 0.6f) else colors.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (checked) colors.success else colors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "${sp.term}（${TranslationEngine.pointTypeLabel(sp.pointType)}）→ ${sp.correctTranslation}",
                                    fontSize = 12.sp,
                                    color = colors.textPrimary
                                )
                            }
                        }
                    }
                    val fluencyIdx = points.size
                    val fluencyChecked = fluencyIdx in state.transSelfEvalChecked
                    Surface(
                        onClick = { if (!state.hasSubmitted) onToggleSelfEvalCheck(fluencyIdx) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.sm),
                        color = if (fluencyChecked) colors.successBg.copy(alpha = 0.6f) else colors.surface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (fluencyChecked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                contentDescription = null,
                                tint = if (fluencyChecked) colors.success else colors.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("句意通顺完整", fontSize = 12.sp, color = colors.textPrimary)
                        }
                    }
                }
            }
        }
    }

    AnimatedVisibility(visible = state.hasSubmitted, enter = fadeIn() + expandVertically()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.md),
            color = if (state.isCorrect) colors.successBg else colors.errorBg,
            border = BorderStroke(1.dp, if (state.isCorrect) colors.success.copy(alpha = 0.5f) else colors.error.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (state.isCorrect) "回答正确" else "采分点有遗漏",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.isCorrect) colors.success else colors.error
                )
                Text(
                    text = "参考译文：${q.drill.referenceTranslation}",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = colors.textPrimary
                )
                HorizontalDivider(color = colors.divider)
                points.forEachIndexed { idx, sp ->
                    Text(
                        text = "${idx + 1}. ${sp.term}（${TranslationEngine.pointTypeLabel(sp.pointType)}）→ ${sp.correctTranslation}：${sp.note}",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun CultureDrillContent(
    q: BuiltQuestion.CultureDrillQuestion,
    state: StudyUiState,
    onSubmitChoice: (String, Boolean) -> Unit,
    onRequestHint: () -> Unit,
    onTogglePinyin: () -> Unit,
    onSpeakSentence: (String, String, String) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val catLabel = CultureEngine.categoryLabel(q.drill.category)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = RoundedCornerShape(radii.xs), color = colors.secondaryContainer) {
                Text(
                    text = catLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Surface(shape = RoundedCornerShape(radii.xs), color = colors.surfaceVariant) {
                Text(
                    text = if (q.drill.subtype == "error_spot") "选出不正确项" else "选出正确解说",
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        if (!state.hasSubmitted) {
            Surface(
                onClick = onRequestHint,
                shape = RoundedCornerShape(radii.sm),
                color = colors.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Lightbulb, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("线索", fontSize = 11.sp, color = colors.textSecondary)
                }
            }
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
            Text(
                text = q.drill.prompt,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 22.sp,
                color = colors.textPrimary
            )
            if (!q.drill.contextSentence.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    RubySentence(
                        text = q.drill.contextSentence,
                        contextPinyin = q.drill.contextPinyin,
                        showPinyin = state.showPinyin,
                        fontSize = 16.sp,
                        horizontalArrangement = Arrangement.Start,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
            if (state.hintVisible && !state.hasSubmitted) {
                // Anti-spoiler: only reveal category + source work (NEVER mnemonic_tip or explanation!)
                Text(
                    text = "线索：属于「$catLabel」专题，相关出处${UxParityHelpers.formatWorkTitle(q.drill.source.work)}",
                    fontSize = 12.sp,
                    color = colors.info
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PinyinToggleChip(
                    hasPinyin = q.drill.contextPinyin.isNotEmpty(),
                    showPinyin = state.showPinyin,
                    onToggle = onTogglePinyin
                )
                SpeakSentenceChip {
                    onSpeakSentence(q.drill.contextSentence ?: q.drill.term, q.drill.ttsText, q.drill.audioKey)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val reducedMotion = rememberReducedMotion()
        val colorSpec = tween<Color>(if (reducedMotion) 0 else SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)
        q.options.forEach { opt ->
            val selected = state.selectedChoiceId == opt.key
            val borderTarget = when {
                state.hasSubmitted && opt.isCorrect -> colors.success
                state.hasSubmitted && selected && !opt.isCorrect -> colors.error
                selected -> colors.primary
                else -> colors.border
            }
            val bgTarget = when {
                state.hasSubmitted && opt.isCorrect -> colors.successBg
                state.hasSubmitted && selected && !opt.isCorrect -> colors.errorBg
                selected -> colors.primaryContainer
                else -> colors.surface
            }
            val borderColor by animateColorAsState(borderTarget, colorSpec, label = "culture_opt_border")
            val bgColor by animateColorAsState(bgTarget, colorSpec, label = "culture_opt_bg")
            Surface(
                onClick = { if (!state.hasSubmitted) onSubmitChoice(opt.key, opt.isCorrect) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                color = bgColor,
                border = BorderStroke(if (state.hasSubmitted && (opt.isCorrect || selected)) 1.5.dp else 1.dp, borderColor)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        val badgeBg = when {
                            state.hasSubmitted && opt.isCorrect -> colors.success
                            state.hasSubmitted && selected && !opt.isCorrect -> colors.error
                            selected -> colors.primary
                            else -> colors.surfaceVariant
                        }
                        val badgeFg = when {
                            state.hasSubmitted && opt.isCorrect -> colors.onSecondary
                            state.hasSubmitted && selected && !opt.isCorrect -> colors.onError
                            selected -> colors.onPrimary
                            else -> colors.textSecondary
                        }
                        val badgeBorder = when {
                            state.hasSubmitted && opt.isCorrect -> colors.success
                            state.hasSubmitted && selected && !opt.isCorrect -> colors.error
                            selected -> colors.primary
                            else -> colors.border
                        }
                        Surface(
                            modifier = Modifier.size(26.dp),
                            shape = CircleShape,
                            color = badgeBg,
                            border = BorderStroke(1.dp, badgeBorder)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(opt.key, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = badgeFg)
                            }
                        }
                        Text(opt.text, fontSize = 13.sp, lineHeight = 19.sp, color = colors.textPrimary)
                    }
                    if (state.hasSubmitted && opt.itemNote.isNotBlank()) {
                        Text(
                            text = opt.itemNote,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(start = 18.dp)
                        )
                    }
                }
            }
        }
    }

    AnimatedVisibility(visible = state.hasSubmitted, enter = fadeIn() + expandVertically()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.md),
            color = if (state.isCorrect) colors.successBg else colors.errorBg,
            border = BorderStroke(1.dp, if (state.isCorrect) colors.success.copy(alpha = 0.5f) else colors.error.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (state.isCorrect) "回答正确" else "再记一下「${q.drill.term}」",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.isCorrect) colors.success else colors.error
                )
                Text(q.drill.explanation, fontSize = 13.sp, lineHeight = 20.sp, color = colors.textPrimary)
                if (q.drill.mnemonicTip.isNotBlank()) {
                    Text("记忆提示：${q.drill.mnemonicTip}", fontSize = 12.sp, color = colors.textSecondary)
                }
            }
        }
    }
}
