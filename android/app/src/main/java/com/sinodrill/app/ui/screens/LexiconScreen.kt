package com.sinodrill.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillStyle
import com.sinodrill.app.ui.components.SealGlyphCanvas
import com.sinodrill.app.ui.viewmodel.LexiconItemSummary
import com.sinodrill.app.ui.viewmodel.LexiconViewModel

@Composable
fun LexiconScreen(
    onOpenEntry: (entryId: String) -> Unit,
    viewModel: LexiconViewModel = hiltViewModel()
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val category by viewModel.category.collectAsStateWithLifecycle()

    LexiconScreenContent(
        items = items,
        query = query,
        category = category,
        onQueryChange = viewModel::setQuery,
        onSelectCategory = viewModel::setCategory,
        onOpenEntry = onOpenEntry
    )
}

@Composable
fun LexiconScreenContent(
    items: List<LexiconItemSummary>,
    query: String,
    category: String,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onOpenEntry: (entryId: String) -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val style = LocalSinoDrillStyle.current
    val readingFont = if (style == ThemeStyle.PAPER) FontFamily.Serif else FontFamily.SansSerif

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = colors.accentSeal, modifier = Modifier.size(20.dp))
                    Text(
                        text = "说文小篆 · 字源词典",
                        fontFamily = readingFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }
                Surface(shape = RoundedCornerShape(radii.pill), color = colors.surfaceVariant) {
                    Text(
                        text = "共 ${items.size} 词条",
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        "搜索字词、拼音或释义（如：兵、yuè）",
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = colors.textMuted
                    )
                },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.textMuted)
                },
                singleLine = true,
                shape = RoundedCornerShape(radii.md),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface,
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.border,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "all" to "全部",
                    "shici" to "实词",
                    "xuci" to "虚词",
                    "compound" to "复音词"
                ).forEach { (key, label) ->
                    val active = category == key
                    Surface(
                        onClick = { onSelectCategory(key) },
                        modifier = Modifier.heightIn(min = 36.dp),
                        shape = RoundedCornerShape(radii.pill),
                        color = if (active) colors.primaryContainer else colors.surface,
                        border = BorderStroke(
                            1.dp,
                            if (active) colors.primary.copy(alpha = 0.5f) else colors.border
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) colors.onPrimaryContainer else colors.textSecondary
                            )
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.entry.entryId }) { item ->
                Surface(
                    onClick = { onOpenEntry(item.entry.entryId) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(radii.md),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SealGlyphCanvas(
                            glyphKey = item.primarySealKey,
                            tradForm = item.primaryTradForm,
                            pathD = item.primarySealPathD,
                            size = 48.dp
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = item.entry.char,
                                    fontFamily = readingFont,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                if (item.entry.etymologyBranches.size > 1) {
                                    Surface(
                                        shape = RoundedCornerShape(radii.xs),
                                        color = colors.grammarTagBg
                                    ) {
                                        Text(
                                            text = "繁：" + item.entry.etymologyBranches.joinToString("/") { it.tradForm },
                                            fontSize = 11.sp,
                                            color = colors.grammarTagText,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = item.pinyins.joinToString(" · "),
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = item.previewGlosses.joinToString("；"),
                                fontSize = 12.sp,
                                color = colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(radii.pill),
                                color = colors.secondaryContainer
                            ) {
                                Text(
                                    text = "${item.masteredSenses}/${item.totalSenses}",
                                    style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold),
                                    color = colors.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted)
                        }
                    }
                }
            }
        }
    }
}
