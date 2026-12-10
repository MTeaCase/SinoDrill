package com.sinodrill.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.core.theme.SinoDrillTheme
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.ui.navigation.SinoDrillAppRoot
import com.sinodrill.app.ui.viewmodel.MainViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    @Inject
    lateinit var ttsController: TtsController

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(ttsController)
        ttsController.warmUp()

        setContent {
            val settings by mainViewModel.settings.collectAsStateWithLifecycle()
            val bootstrapState by mainViewModel.bootstrapState.collectAsStateWithLifecycle()

            SinoDrillTheme(
                themeStyle = settings.themeStyle,
                colorMode = settings.colorMode
            ) {
                SinoDrillAppRoot(
                    bootstrapState = bootstrapState,
                    mainViewModel = mainViewModel
                )
            }
        }
    }
}
