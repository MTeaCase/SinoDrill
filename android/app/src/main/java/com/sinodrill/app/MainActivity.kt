package com.sinodrill.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.theme.SinoDrillTheme
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.ui.navigation.PendingWidgetNav
import com.sinodrill.app.ui.navigation.SinoDrillAppRoot
import com.sinodrill.app.ui.viewmodel.MainViewModel
import com.sinodrill.app.widget.SinoDrillDailyWidget
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    @Inject
    lateinit var ttsController: TtsController

    private var pendingWidgetNav by mutableStateOf<PendingWidgetNav?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ttsController)
        ttsController.warmUp()
        pendingWidgetNav = extractWidgetNav(intent)

        setContent {
            val settings by mainViewModel.settings.collectAsStateWithLifecycle()
            val bootstrapState by mainViewModel.bootstrapState.collectAsStateWithLifecycle()

            SinoDrillTheme(
                themeStyle = settings?.themeStyle ?: ThemeStyle.PAPER,
                colorMode = settings?.colorMode ?: ColorMode.SYSTEM
            ) {
                SinoDrillAppRoot(
                    bootstrapState = bootstrapState,
                    mainViewModel = mainViewModel,
                    pendingWidgetNav = pendingWidgetNav,
                    onConsumeWidgetNav = { pendingWidgetNav = null },
                    onDeclinePrivacyAndExit = { finishAffinity() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractWidgetNav(intent)?.let { pendingWidgetNav = it }
    }

    private fun extractWidgetNav(intent: Intent?): PendingWidgetNav? {
        if (intent == null) return null
        val dest = intent.getStringExtra(SinoDrillDailyWidget.EXTRA_DEEP_LINK_DEST)
        if (dest == SinoDrillDailyWidget.DEST_ENTRY) {
            val entryId = intent.getStringExtra(SinoDrillDailyWidget.EXTRA_ENTRY_ID)
            if (!entryId.isNullOrBlank()) return PendingWidgetNav.Entry(entryId)
        } else if (dest == SinoDrillDailyWidget.DEST_STUDY) {
            return PendingWidgetNav.Study()
        }

        val data = intent.data
        if (data?.scheme == "sinodrill") {
            when (data.host) {
                "study" -> return PendingWidgetNav.Study()
                "lexicon" -> {
                    val eid = data.pathSegments.firstOrNull()
                    if (!eid.isNullOrBlank()) return PendingWidgetNav.Entry(eid)
                }
            }
        }
        return null
    }
}
