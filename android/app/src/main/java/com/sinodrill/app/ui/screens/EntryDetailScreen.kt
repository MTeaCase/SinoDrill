package com.sinodrill.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.ui.components.GrammarTagLabels
import com.sinodrill.app.ui.components.RubySentence
import com.sinodrill.app.ui.components.SealGlyphCanvas
import com.sinodrill.app.ui.components.SenseGraphView
import com.sinodrill.app.ui.viewmodel.EntryDetailUiState
import com.sinodrill.app.ui.viewmodel.EntryDetailViewModel

@Composable
fun EntryDetailScreen(
    onBack: () -> Unit,
    viewModel: EntryDetailViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    EntryDetailScreenContent(
        state = state,
        onBack = onBack,
        onToggleBookmark = viewModel::toggleBookmark,
        onSelectBranch = viewModel::selectBranch,
        onSelectSense = viewModel::selectSense,
        onSpeak = viewModel::speak,
        onDismissTtsNotice = viewModel::dismissTtsNotice
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryDetailScreenContent(
    state: EntryDetailUiState,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSelectBranch: (String) -> Unit,
    onSelectSense: (String) -> Unit,
    onSpeak: (text: String, ttsText: String, audioKey: String) -> Unit,
    onDismissTtsNotice: () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.ttsNotice) {
        state.ttsNotice?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onDismissTtsNotice()
        }
    }

    val entry = state.entry
    val activeBranch = entry?.etymologyBranches?.firstOrNull { it.branchId == state.selectedBranchId }
        ?: entry?.etymologyBranches?.firstOrNull()
    val rawBranchSenses = entry?.senses?.filter { it.branchId == activeBranch?.branchId }.orEmpty()
    // Prioritize modern/textbook-aligned exam senses before Shuowen root sense
    val branchSenses = remember(rawBranchSenses) {
        val primary = rawBranchSenses.filter { it.textbookGlossAlign.isNotBlank() || it.pos != "字源" }
        val root = rawBranchSenses.filter { it.textbookGlossAlign.isBlank() && it.pos == "字源" }
        primary + root
    }
    val activeSense = branchSenses.firstOrNull { it.senseId == state.selectedSenseId }
        ?: branchSenses.firstOrNull()
    val senseSentences = remember(activeSense, state.sentences) {
        activeSense?.let { s -> state.sentences.filter { it.senseId == s.senseId } }.orEmpty()
    }
    var duanNotesExpanded by remember(activeBranch?.branchId) { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Surface(
                color = colors.background,
                modifier = Modifier.statusBarsPadding()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = colors.textPrimary)
                        }
                        Text(
                            text = if (entry != null) "字词释义 · ${entry.char}" else "字源词典",
                            fontFamily = readingFont,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.secondary
                        )
                        val haptics = LocalHapticFeedback.current
                        val reducedMotionBm = com.sinodrill.app.ui.components.rememberReducedMotion()
                        val bookmarkScale by animateFloatAsState(
                            targetValue = if (state.bookmarked && !reducedMotionBm) 1.16f else 1f,
                            animationSpec = if (reducedMotionBm) {
                                tween(0)
                            } else {
                                spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            },
                            label = "entry_bookmark_scale"
                        )
                        IconButton(onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleBookmark()
                        }) {
                            Icon(
                                imageVector = if (state.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "收藏词条",
                                tint = if (state.bookmarked) colors.accentSeal else colors.textSecondary,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = bookmarkScale
                                    scaleY = bookmarkScale
                                }
                            )
                        }
                    }
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
    ) { innerPadding ->
        if (state.loading || entry == null || activeBranch == null) {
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
                            Text("未找到该词条内容", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("该词条可能属于尚未下载的《说文》扩展词典分册。", fontSize = 12.sp, color = colors.textMuted)
                            Button(onClick = onBack, shape = RoundedCornerShape(radii.md)) {
                                Text("返回", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            return@Scaffold
        }

        val isCoreQuizEntry = entry.wordbookIds.isNotEmpty()
        val totalMastered = entry.senses.count { it.senseId in state.masteredSenseIds }
        val categoryLabel = when (entry.category) {
            "shici" -> "实词"
            "xuci" -> "虚词"
            else -> "复音词"
        }
        val pinyinsLabel = branchSenses.map { it.pinyin }.filter { it.isNotBlank() }.distinct().joinToString(" / ")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Header Card: Seal stamp + Character + Pinyin / Metadata / Mastery
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SealGlyphCanvas(
                        glyphKey = activeBranch.sealGlyphKey,
                        tradForm = activeBranch.tradForm,
                        pathD = activeBranch.sealGlyphKey?.let { state.sealPathsByKey[it] },
                        size = 64.dp
                    )
                    Text(
                        text = entry.char,
                        fontFamily = readingFont,
                        fontSize = if (entry.char.length > 1) 28.sp else 38.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        lineHeight = 42.sp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (pinyinsLabel.isNotBlank()) {
                                Text(
                                    text = "$pinyinsLabel · $categoryLabel",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(radii.pill),
                                color = if (isCoreQuizEntry) colors.secondary else colors.primaryContainer
                            ) {
                                Text(
                                    text = if (isCoreQuizEntry) {
                                        "已掌握 $totalMastered/${entry.senses.size} 义项"
                                    } else {
                                        "共 ${entry.senses.size} 个义项"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isCoreQuizEntry) colors.onSecondary else colors.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (activeBranch.tradForm != entry.char) {
                            Text(
                                text = "正体字形：${UnicodeSpan.normalizeDisplayCjk(activeBranch.tradForm)}",
                                fontFamily = readingFont,
                                fontSize = 12.sp,
                                color = colors.textSecondary
                            )
                        }
                        val cleanRadical = UnicodeSpan.normalizeDisplayCjk(entry.radical).ifBlank { "—" }
                        val cleanIds = UnicodeSpan.formatIdsStructure(entry.idsDecomposition).ifBlank { "—" }
                        Text(
                            text = "部首：$cleanRadical · 构形：$cleanIds",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                }
            }

            if (entry.etymologyBranches.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "简繁合并字 · 切换正体字源分支：",
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        entry.etymologyBranches.forEach { branch ->
                            val active = branch.branchId == activeBranch.branchId
                            Surface(
                                onClick = { onSelectBranch(branch.branchId) },
                                modifier = Modifier.heightIn(min = 42.dp),
                                shape = RoundedCornerShape(radii.md),
                                color = if (active) colors.primary else colors.surface,
                                border = BorderStroke(1.dp, if (active) colors.primary else colors.border)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "正体「${branch.tradForm}」",
                                        fontFamily = readingFont,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) colors.onPrimary else colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Tier 1: Senses Quick Overview & Selector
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "词性义项速览",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "点击切换例证与注解",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        branchSenses.forEachIndexed { idx, s ->
                            val active = s.senseId == activeSense?.senseId
                            val mastered = s.senseId in state.masteredSenseIds
                            Surface(
                                onClick = { onSelectSense(s.senseId) },
                                shape = RoundedCornerShape(radii.pill),
                                color = if (active) colors.primaryContainer else colors.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) colors.primary else colors.border
                                )
                            ) {
                                Text(
                                    text = "${idx + 1}. ${s.pos} · ${s.gloss}" + if (mastered) " ✓" else "",
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) colors.onPrimaryContainer else colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (activeSense != null) {
                        HorizontalDivider(color = colors.divider)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(radii.xs),
                                    color = colors.secondaryContainer
                                ) {
                                    Text(
                                        text = "${activeSense.pinyin} · ${activeSense.pos}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                activeSense.grammarTags.forEach { tag ->
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.grammarTagBg
                                    ) {
                                        Text(
                                            text = GrammarTagLabels.labelFor(tag),
                                            fontSize = 11.sp,
                                            color = colors.grammarTagText,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = activeSense.gloss,
                                fontFamily = readingFont,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            if (activeSense.textbookGlossAlign.isNotBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.sm),
                                    color = colors.infoBg
                                ) {
                                    Text(
                                        text = "教材原注：${activeSense.textbookGlossAlign}",
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        color = colors.info,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            if (activeSense.mnemonicTip.isNotBlank()) {
                                Text(
                                    text = "记忆与出处：${activeSense.mnemonicTip}",
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Tier 2: Example Sentences for Active Sense
            if (activeSense != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.lg),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "教材与课外例证",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "${senseSentences.size} 条例句",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                        if (senseSentences.isEmpty()) {
                            Text(
                                text = "该义项暂未收录独立例句，可参考上方词性释义或《说文》原注。",
                                fontSize = 12.sp,
                                color = colors.textMuted
                            )
                        } else {
                            senseSentences.take(6).forEachIndexed { idx, sent ->
                                if (idx > 0) HorizontalDivider(color = colors.divider)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RubySentence(
                                        text = sent.text,
                                        highlightSpan = sent.targetSpan,
                                        contextPinyin = sent.contextPinyin,
                                        showPinyin = true,
                                        fontSize = 19.sp,
                                        horizontalArrangement = Arrangement.Start
                                    )
                                    if (sent.translation.isNotBlank()) {
                                        val formattedTrans = UxParityHelpers.formatTranslationDisplay(sent.translation)
                                        Text(
                                            text = "${formattedTrans.label}：${formattedTrans.displayText}",
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp,
                                            color = colors.textSecondary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = UxParityHelpers.formatWorkTitle(sent.source.work) +
                                                if (sent.source.isTextbook) " · 统编教材" else " · 课外迁移",
                                            fontSize = 12.sp,
                                            color = colors.textMuted
                                        )
                                        Surface(
                                            onClick = { onSpeak(sent.text, sent.ttsText, sent.audioKey) },
                                            shape = RoundedCornerShape(radii.sm),
                                            color = colors.surfaceVariant,
                                            border = BorderStroke(1.dp, colors.border)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.AutoMirrored.Outlined.VolumeUp,
                                                    contentDescription = "朗读",
                                                    tint = colors.secondary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text("朗读", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Tier 3: 《说文解字》原注与段玉裁注（Collapsible Duan notes）
            val plainParsed = remember(activeBranch.shuowenPlain) {
                parseShuowenPlain(activeBranch.shuowenPlain)
            }
            if (activeBranch.shuowenRaw.isNotBlank() || activeBranch.shuowenPlain.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(),
                    shape = RoundedCornerShape(radii.lg),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(radii.lg))
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .fillMaxHeight()
                                .background(colors.accentSeal)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                    Icon(
                                        Icons.AutoMirrored.Outlined.MenuBook,
                                        contentDescription = null,
                                        tint = colors.accentSeal,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "《说文解字》溯源 · ${activeBranch.tradForm}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accentSeal
                                    )
                                }
                                if (plainParsed.fanqie != null) {
                                    Surface(shape = RoundedCornerShape(radii.xs), color = colors.surfaceVariant) {
                                        Text(
                                            text = "反切：${plainParsed.fanqie}",
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            if (activeBranch.shuowenRaw.isNotBlank()) {
                                val rawQuote = UnicodeSpan.normalizeDisplayCjk(activeBranch.shuowenRaw).trim()
                                Text(
                                    text = if (rawQuote.endsWith("”") || rawQuote.endsWith("」")) rawQuote else "“$rawQuote”",
                                    fontFamily = readingFont,
                                    fontSize = 16.sp,
                                    lineHeight = 23.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                            }
                            if (plainParsed.summaryText.isNotBlank()) {
                                Text(
                                    text = plainParsed.summaryText,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = colors.textSecondary
                                )
                            }
                            if (plainParsed.duanNote != null) {
                                Surface(
                                    onClick = { duanNotesExpanded = !duanNotesExpanded },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(radii.sm),
                                    color = colors.surfaceVariant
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
                                                text = "段玉裁《说文解字注》摘要",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.primary
                                            )
                                            Icon(
                                                imageVector = if (duanNotesExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                contentDescription = if (duanNotesExpanded) "收起" else "展开",
                                                tint = colors.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Text(
                                            text = UnicodeSpan.normalizeDisplayCjk(plainParsed.duanNote),
                                            fontSize = 12.sp,
                                            lineHeight = 18.sp,
                                            color = colors.textSecondary,
                                            maxLines = if (duanNotesExpanded) Int.MAX_VALUE else 2
                                        )
                                    }
                                }
                            }
                            if (activeBranch.extensionSummary.isNotBlank()) {
                                Text(
                                    text = activeBranch.extensionSummary,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = colors.textMuted,
                                    maxLines = if (duanNotesExpanded) Int.MAX_VALUE else 2
                                )
                            }
                        }
                    }
                }
            }

            // Tier 4: Interactive DAG Derivation Graph
            if (activeBranch.senseGraph.nodes.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.lg),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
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
                                text = "本义 → 引申义演进图谱",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text("点击节点联动上方义项", fontSize = 11.sp, color = colors.textMuted)
                        }
                        SenseGraphView(
                            nodes = activeBranch.senseGraph.nodes,
                            edges = activeBranch.senseGraph.edges,
                            activeSenseId = activeSense?.senseId,
                            masteredSenseIds = state.masteredSenseIds,
                            onSelectSense = onSelectSense,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

private data class ParsedShuowenPlain(
    val fanqie: String?,
    val summaryText: String,
    val duanNote: String?
)

private fun parseShuowenPlain(plain: String): ParsedShuowenPlain {
    val clean = plain.trim()
    if (clean.isEmpty()) return ParsedShuowenPlain(null, "", null)

    val duanMarker = "段注摘要："
    val duanIdx = clean.indexOf(duanMarker)
    val duanNote = if (duanIdx >= 0) {
        clean.substring(duanIdx + duanMarker.length).trim().takeIf { it.isNotBlank() }
    } else null

    val beforeDuan = if (duanIdx >= 0) clean.substring(0, duanIdx).trim().trimEnd('；') else clean
    val segments = beforeDuan.split("；").map { it.trim() }.filter { it.isNotBlank() }
    var fanqie: String? = null
    val remaining = ArrayList<String>()
    for (seg in segments) {
        if (seg.startsWith("反切：")) {
            fanqie = seg.removePrefix("反切：").trim().takeIf { it.isNotBlank() }
        } else {
            remaining.add(seg)
        }
    }
    return ParsedShuowenPlain(
        fanqie = fanqie,
        summaryText = remaining.joinToString(" · "),
        duanNote = duanNote
    )
}
