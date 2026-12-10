package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.PassageAnnotation
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.core.unicode.UnicodeSpan
import com.sinodrill.app.ui.components.GrammarTagLabels
import com.sinodrill.app.ui.components.TextbookLabels
import com.sinodrill.app.ui.viewmodel.PassageReaderUiState
import com.sinodrill.app.ui.viewmodel.PassageReaderViewModel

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
        onToggleBookmark = viewModel::toggleBookmark,
        onSelectAnnotation = viewModel::selectAnnotation,
        onSpeakParagraph = viewModel::speakParagraph,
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
    onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif
    val passage = state.passage

    Scaffold(
        containerColor = colors.background,
        topBar = {
            Surface(color = colors.background, modifier = Modifier.statusBarsPadding()) {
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
                                    text = "${passage.dynasty} · ${passage.author} · ${TextbookLabels.fullLabel(passage.textbookVolume)}",
                                    fontSize = 11.sp,
                                    color = colors.textMuted
                                )
                            }
                        }
                        Row {
                            IconButton(onClick = onToggleTranslations) {
                                Icon(
                                    imageVector = if (state.showTranslations) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = "切换逐段译文",
                                    tint = colors.textSecondary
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
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
    ) { innerPadding ->
        if (state.loading || passage == null) {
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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!passage.backgroundNote.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Text(
                        text = passage.backgroundNote,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (state.ttsNotice != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.sm),
                    color = colors.infoBg
                ) {
                    Text(
                        text = state.ttsNotice!!,
                        fontSize = 12.sp,
                        color = colors.info,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Text(
                text = "点击文中带下划线的字词即可查看课下注释与字源。",
                fontSize = 12.sp,
                color = colors.textMuted
            )

            passage.paragraphs.forEach { para ->
                val segments = remember(para.paraIndex, para.text, para.annotations) {
                    UnicodeSpan.segmentParagraphAnnotations(para.paraIndex, para.text, para.annotations)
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(radii.pill),
                                color = colors.surfaceVariant
                            ) {
                                Text(
                                    text = "第 ${para.paraIndex + 1} 段",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                onClick = {
                                    onSpeakParagraph(
                                        para.text,
                                        para.ttsText,
                                        para.audioKey ?: "${passage.passageId}_p${para.paraIndex}"
                                    )
                                },
                                shape = RoundedCornerShape(radii.pill),
                                color = colors.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.VolumeUp,
                                        contentDescription = "朗读本段",
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text("朗读本段", fontSize = 11.sp, color = colors.onPrimaryContainer)
                                }
                            }
                        }

                        val annotatedText = buildAnnotatedString {
                            for (seg in segments) {
                                val ann = seg.annotation
                                if (ann == null) {
                                    append(seg.text)
                                } else {
                                    val isSelected = state.selectedAnnotation == ann
                                    pushLink(
                                        LinkAnnotation.Clickable(
                                            tag = seg.key,
                                            linkInteractionListener = { onSelectAnnotation(ann) }
                                        )
                                    )
                                    pushStyle(
                                        SpanStyle(
                                            color = if (isSelected) colors.highlightTarget else colors.primary,
                                            background = if (isSelected) colors.highlightTargetBg else colors.primary.copy(alpha = 0.06f),
                                            textDecoration = TextDecoration.Underline,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    )
                                    append(seg.text)
                                    pop()
                                    pop()
                                }
                            }
                        }

                        Text(
                            text = annotatedText,
                            fontFamily = readingFont,
                            fontSize = 18.sp,
                            lineHeight = 34.sp,
                            color = colors.textPrimary
                        )

                        if (state.showTranslations) {
                            HorizontalDivider(color = colors.divider)
                            Text(
                                text = para.translation,
                                fontSize = 14.sp,
                                lineHeight = 22.sp,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    val selectedAnn = state.selectedAnnotation
    if (selectedAnn != null) {
        ModalBottomSheet(
            onDismissRequest = { onSelectAnnotation(null) },
            containerColor = colors.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedAnn.surface,
                        fontFamily = readingFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.highlightTarget
                    )
                    if (!selectedAnn.pinyin.isNullOrBlank()) {
                        Text(
                            text = "[${selectedAnn.pinyin}]",
                            fontSize = 13.sp,
                            color = colors.pinyinText,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                    selectedAnn.grammarTags.forEach { tag ->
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
                Text(
                    text = selectedAnn.gloss,
                    fontSize = 15.sp,
                    color = colors.textPrimary
                )
                if (!selectedAnn.entryId.isNullOrBlank()) {
                    Button(
                        onClick = {
                            val eid = selectedAnn.entryId
                            val sid = selectedAnn.senseId
                            onSelectAnnotation(null)
                            onOpenEntryDetail(eid, sid)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(radii.md)
                    ) {
                        Icon(Icons.Outlined.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("跳转到「${selectedAnn.surface}」说文字源图谱", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
