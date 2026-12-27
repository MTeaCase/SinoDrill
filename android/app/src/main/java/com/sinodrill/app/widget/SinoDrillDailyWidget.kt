package com.sinodrill.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sinodrill.app.MainActivity
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.SinoDrillColors
import com.sinodrill.app.core.theme.TokensLoader
import com.sinodrill.app.data.study.DailyWidgetSnapshot
import com.sinodrill.app.data.study.StudyRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun studyRepository(): StudyRepository
}

object WidgetRefreshHelper {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshAsync(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        scope.launch {
            runCatching {
                SinoDrillDailyWidget().updateAll(appCtx)
            }
        }
    }
}

class SinoDrillDailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SinoDrillDailyWidget()
}

class SinoDrillDailyWidget : GlanceAppWidget() {

    companion object {
        const val EXTRA_DEEP_LINK_DEST = "sinodrill_deep_link_dest"
        const val EXTRA_ENTRY_ID = "sinodrill_entry_id"
        const val DEST_ENTRY = "entry"
        const val DEST_STUDY = "study"

        fun createEntryIntent(context: Context, entryId: String): Intent {
            return Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("sinodrill://lexicon/$entryId")
                putExtra(EXTRA_DEEP_LINK_DEST, DEST_ENTRY)
                putExtra(EXTRA_ENTRY_ID, entryId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        }

        fun createStudyIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("sinodrill://study")
                putExtra(EXTRA_DEEP_LINK_DEST, DEST_STUDY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = runCatching {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext,
                WidgetEntryPoint::class.java
            )
            entryPoint.studyRepository().getDailyWidgetSnapshot()
        }.getOrNull()

        provideContent {
            DailyWidgetContent(context = context, snapshot = snapshot)
        }
    }
}

private data class GlancePalette(
    val surface: ColorProvider,
    val surfaceVariant: ColorProvider,
    val textPrimary: ColorProvider,
    val textSecondary: ColorProvider,
    val textMuted: ColorProvider,
    val primary: ColorProvider,
    val onPrimary: ColorProvider,
    val primaryContainer: ColorProvider,
    val onPrimaryContainer: ColorProvider,
    val accentSeal: ColorProvider
)

private fun resolveGlancePalette(
    style: ThemeStyle,
    colorMode: ColorMode
): GlancePalette {
    val prefix = if (style == ThemeStyle.MINIMAL) "minimal" else "paper"
    val light = TokensLoader.defaultPalette("$prefix-light")
    val dark = TokensLoader.defaultPalette("$prefix-dark")

    fun pair(pick: (SinoDrillColors) -> Color): ColorProvider = when (colorMode) {
        ColorMode.LIGHT -> ColorProvider(pick(light))
        ColorMode.DARK -> ColorProvider(pick(dark))
        ColorMode.SYSTEM -> ColorProvider(day = pick(light), night = pick(dark))
    }

    return GlancePalette(
        surface = pair { it.surface },
        surfaceVariant = pair { it.surfaceVariant },
        textPrimary = pair { it.textPrimary },
        textSecondary = pair { it.textSecondary },
        textMuted = pair { it.textMuted },
        primary = pair { it.primary },
        onPrimary = pair { it.onPrimary },
        primaryContainer = pair { it.primaryContainer },
        onPrimaryContainer = pair { it.onPrimaryContainer },
        accentSeal = pair { it.accentSeal }
    )
}

@Composable
private fun DailyWidgetContent(
    context: Context,
    snapshot: DailyWidgetSnapshot?
) {
    val palette = resolveGlancePalette(
        style = snapshot?.themeStyle ?: ThemeStyle.PAPER,
        colorMode = snapshot?.colorMode ?: ColorMode.SYSTEM
    )

    val widgetRadius = if (snapshot?.themeStyle == ThemeStyle.MINIMAL) 20.dp else 14.dp
    if (snapshot == null) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(palette.surface)
                .cornerRadius(widgetRadius)
                .clickable(actionStartActivity(SinoDrillDailyWidget.createStudyIntent(context)))
                .padding(14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Column {
                Text(
                    text = "SinoDrill 文言精练",
                    style = TextStyle(
                        color = palette.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    text = "轻点打开应用初始化离线核心词库",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                )
            }
        }
        return
    }

    val openEntryAction = actionStartActivity(
        SinoDrillDailyWidget.createEntryIntent(context, snapshot.entryId)
    )
    val openStudyAction = actionStartActivity(
        SinoDrillDailyWidget.createStudyIntent(context)
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.surface)
            .cornerRadius(widgetRadius)
            .clickable(openEntryAction)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // Header: 每日一字 + Optional Exam Countdown + Live Due Badge
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .background(palette.primaryContainer)
                    .cornerRadius(8.dp)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "每日一字",
                    style = TextStyle(
                        color = palette.onPrimaryContainer,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            if (snapshot.examLabel != null && snapshot.examDaysRemaining != null) {
                Spacer(GlanceModifier.width(4.dp))
                Box(
                    modifier = GlanceModifier
                        .background(palette.surfaceVariant)
                        .cornerRadius(8.dp)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    val badgeText = if (snapshot.examDaysRemaining == 0 && snapshot.examStatusLabel == "已开考/已结束") {
                        "${snapshot.examLabel} 结束"
                    } else if (snapshot.examDaysRemaining == 0) {
                        "${snapshot.examLabel} 今日"
                    } else {
                        "${snapshot.examLabel} ${snapshot.examDaysRemaining}天"
                    }
                    Text(
                        text = badgeText,
                        style = TextStyle(
                            color = palette.accentSeal,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(GlanceModifier.defaultWeight())

            Box(
                modifier = GlanceModifier
                    .background(if (snapshot.dueCount > 0) palette.primary else palette.surfaceVariant)
                    .cornerRadius(999.dp)
                    .clickable(openStudyAction)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (snapshot.dueCount > 0) "待复习 ${snapshot.dueCount}" else "去练习",
                    style = TextStyle(
                        color = if (snapshot.dueCount > 0) palette.onPrimary else palette.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }

        Spacer(GlanceModifier.height(10.dp))

        // Daily Headword + Reading + Gloss + Textbook Quote
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .background(palette.surfaceVariant)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = snapshot.char,
                    style = TextStyle(
                        color = palette.accentSeal,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Serif
                    )
                )
            }

            Spacer(GlanceModifier.width(12.dp))

            Column(modifier = GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (snapshot.pinyin.isNotBlank()) {
                        Text(
                            text = snapshot.pinyin,
                            style = TextStyle(
                                color = palette.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Spacer(GlanceModifier.width(6.dp))
                    }
                    Text(
                        text = snapshot.gloss,
                        style = TextStyle(
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
                val quote = snapshot.quoteText
                if (!quote.isNullOrBlank()) {
                    Spacer(GlanceModifier.height(4.dp))
                    val workPrefix = snapshot.quoteWork?.let { com.sinodrill.app.core.quiz.UxParityHelpers.formatWorkTitle(it) }.orEmpty()
                    Text(
                        text = "$workPrefix $quote".trim(),
                        style = TextStyle(
                            color = palette.textMuted,
                            fontSize = 11.sp
                        ),
                        maxLines = 2
                    )
                }
            }
        }
    }
}
