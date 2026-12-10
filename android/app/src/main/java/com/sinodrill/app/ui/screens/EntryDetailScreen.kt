package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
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
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.core.unicode.UnicodeSpan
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
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif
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
    val branchSenses = entry?.senses?.filter { it.branchId == activeBranch?.branchId }.orEmpty()
    val activeSense = branchSenses.firstOrNull { it.senseId == state.selectedSenseId }
        ?: branchSenses.firstOrNull()
    val senseSentences = activeSense?.let { s ->
        state.sentences.filter { it.senseId == s.senseId }
    }.orEmpty()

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
                            text = "字源图谱",
                            fontFamily = readingFont,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.secondary
                        )
                        IconButton(onClick = onToggleBookmark) {
                            Icon(
                                imageVector = if (state.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "收藏词条",
                                tint = if (state.bookmarked) colors.accentSeal else colors.textSecondary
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
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.primary)
            }
            return@Scaffold
        }

        val totalMastered = entry.senses.count { it.senseId in state.masteredSenseIds }
        val categoryLabel = when (entry.category) {
            "shici" -> "实词"
            "xuci" -> "虚词"
            else -> "复音词"
        }
        val pinyinsLabel = branchSenses.map { it.pinyin }.distinct().joinToString(" / ")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Character Hero Header Card matching 02_etymology_paper_light.png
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
                        fontSize = 38.sp,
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
                            Text(
                                text = "$pinyinsLabel · $categoryLabel",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            Surface(
                                shape = RoundedCornerShape(radii.pill),
                                color = colors.secondary
                            ) {
                                Text(
                                    text = "已掌握 $totalMastered/${entry.senses.size} 义项",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (activeBranch.tradForm != entry.char) {
                            Text(
                                text = "正体字形：${activeBranch.tradForm}",
                                fontFamily = readingFont,
                                fontSize = 12.sp,
                                color = colors.textSecondary
                            )
                        }
                        val cleanRadical = UnicodeSpan.normalizeDisplayCjk(entry.radical).ifBlank { "—" }
                        val cleanIds = UnicodeSpan.normalizeDisplayCjk(entry.idsDecomposition).ifBlank { "—" }
                        Text(
                            text = "部首：$cleanRadical · 部件：$cleanIds",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                }
            }

            if (entry.etymologyBranches.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "简繁合并字 · 请选择正体字源分支：",
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        entry.etymologyBranches.forEach { branch ->
                            val active = branch.branchId == activeBranch.branchId
                            Surface(
                                onClick = { onSelectBranch(branch.branchId) },
                                modifier = Modifier.heightIn(min = 44.dp),
                                shape = RoundedCornerShape(radii.md),
                                color = if (active) colors.primary else colors.surface,
                                border = BorderStroke(1.dp, if (active) colors.primary else colors.border)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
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

            // 《说文解字》溯源 Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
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
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        if (activeBranch.shuowenRaw.isNotBlank()) {
                            Text(
                                text = "“${UnicodeSpan.normalizeDisplayCjk(activeBranch.shuowenRaw).trim()}”",
                                fontFamily = readingFont,
                                fontSize = 16.sp,
                                lineHeight = 23.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                        }
                        Text(
                            text = activeBranch.shuowenPlain,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = colors.textSecondary
                        )
                        if (activeBranch.extensionSummary.isNotBlank()) {
                            Text(
                                text = activeBranch.extensionSummary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                }
            }

            // Interactive DAG Derivation Graph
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
                            text = "义项引申关系图",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text("点击节点查看例句", fontSize = 11.sp, color = colors.textMuted)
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

            // Sense selector chips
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
                        color = if (active) colors.primaryContainer else colors.surface,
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Anchored Example Sentences for active sense
            if (activeSense != null) {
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
                        Surface(
                            shape = RoundedCornerShape(radii.xs),
                            color = colors.surfaceVariant
                        ) {
                            Text(
                                text = "统编版例句 · 选中义项：${activeSense.gloss}（${activeSense.pinyin} · ${activeSense.pos}）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        if (activeSense.mnemonicTip.isNotBlank()) {
                            Text(
                                text = "记忆线索：${activeSense.mnemonicTip}",
                                fontSize = 12.sp,
                                color = colors.textMuted
                            )
                        }
                        if (senseSentences.isEmpty()) {
                            Text("该义项暂无例句", fontSize = 12.sp, color = colors.textMuted)
                        } else {
                            senseSentences.take(4).forEachIndexed { idx, sent ->
                                if (idx > 0) HorizontalDivider(color = colors.divider)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RubySentence(
                                        text = sent.text,
                                        highlightSpan = sent.targetSpan,
                                        contextPinyin = sent.contextPinyin,
                                        showPinyin = true,
                                        fontSize = 20.sp,
                                        horizontalArrangement = Arrangement.Start
                                    )
                                    Text(
                                        text = sent.translation,
                                        fontSize = 13.sp,
                                        color = colors.textSecondary
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "《${sent.source.work}》" +
                                                if (sent.source.isTextbook) " · 统编教材" else " · 课外迁移",
                                            fontSize = 12.sp,
                                            color = colors.textMuted
                                        )
                                        Surface(
                                            onClick = { onSpeak(sent.text, sent.ttsText, sent.audioKey) },
                                            shape = RoundedCornerShape(radii.sm),
                                            color = colors.secondary
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.AutoMirrored.Outlined.VolumeUp,
                                                    contentDescription = "朗读",
                                                    tint = colors.onSecondary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text("朗读", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSecondary)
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
    }
}
