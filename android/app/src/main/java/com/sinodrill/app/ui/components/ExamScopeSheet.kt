package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.ExamScopePref
import com.sinodrill.app.core.model.ExerciseMode
import com.sinodrill.app.core.quiz.CultureEngine
import com.sinodrill.app.core.quiz.ExamScopeFilter
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExamScopeSheet(
    mode: ExerciseMode,
    currentPref: ExamScopePref,
    activeWordbookStage: String,
    onApply: (ExamScopePref) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var stage by remember(currentPref) { mutableStateOf(currentPref.stage) }
    var scope by remember(currentPref) { mutableStateOf(currentPref.scope) }
    var genre by remember(currentPref) { mutableStateOf(currentPref.genre ?: "all") }

    val effectiveStage = ExamScopeFilter.resolveEffectiveStage(ExamScopePref(stage, scope), activeWordbookStage)
    val modeTitle = when (mode) {
        ExerciseMode.PUNCTUATION_DRILL -> "文言断句"
        ExerciseMode.DICTATION_DRILL -> "名句默写"
        ExerciseMode.TRANSLATION_DRILL -> "句子翻译"
        ExerciseMode.CULTURE_DRILL -> "文化常识"
        else -> "专项筛选"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "$modeTitle · 筛选范围",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("学段", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val stages = listOf(
                        "auto" to "跟随词书(${ExamScopeFilter.formatStageLabel(activeWordbookStage)})",
                        "junior" to "初中",
                        "senior" to "高中",
                        "all" to "全部学段"
                    )
                    stages.forEach { (key, label) ->
                        val selected = stage == key
                        FilterChip(
                            selected = selected,
                            onClick = {
                                stage = key
                                if (scope !in listOf("all", "textbook_all", "extracurricular") && !scope.startsWith("cat:")) {
                                    scope = "all"
                                }
                            },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.primaryContainer,
                                selectedLabelColor = colors.onPrimaryContainer
                            )
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (mode == ExerciseMode.CULTURE_DRILL) "专题 / 来源" else "分册 / 来源",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val baseScopes = listOf(
                        "all" to "全部",
                        "textbook_all" to "课内教材",
                        "extracurricular" to "课外迁移"
                    )
                    val extraScopes = when {
                        mode == ExerciseMode.CULTURE_DRILL ->
                            CultureEngine.CATEGORIES.map { (k, v) -> "cat:$k" to v }
                        effectiveStage == "junior" -> ExamScopeFilter.JUNIOR_VOLUMES
                        effectiveStage == "senior" -> ExamScopeFilter.SENIOR_VOLUMES
                        else -> ExamScopeFilter.JUNIOR_VOLUMES + ExamScopeFilter.SENIOR_VOLUMES
                    }
                    (baseScopes + extraScopes).forEach { (key, label) ->
                        val selected = scope == key
                        FilterChip(
                            selected = selected,
                            onClick = { scope = key },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.secondaryContainer,
                                selectedLabelColor = colors.onSecondaryContainer
                            )
                        )
                    }
                }
            }

            if (mode == ExerciseMode.DICTATION_DRILL) {
                HorizontalDivider(color = colors.divider)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("体裁", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("all" to "全部", "prose" to "文言文", "poetry" to "古诗词").forEach { (key, label) ->
                            FilterChip(
                                selected = genre == key,
                                onClick = { genre = key },
                                label = { Text(label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.primaryContainer,
                                    selectedLabelColor = colors.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(radii.sm),
                color = colors.surfaceVariant
            ) {
                Text(
                    text = "当前生效：${ExamScopeFilter.formatScopePillLabel(ExamScopePref(stage, scope, genre), activeWordbookStage, mode)}",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            Button(
                onClick = {
                    onApply(
                        ExamScopePref(
                            stage = stage,
                            scope = scope,
                            genre = if (mode == ExerciseMode.DICTATION_DRILL) genre else null
                        )
                    )
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.md),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                Text("应用筛选", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
