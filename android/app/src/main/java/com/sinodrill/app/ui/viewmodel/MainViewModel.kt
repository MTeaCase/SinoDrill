package com.sinodrill.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sinodrill.app.core.legal.PrivacyPolicyLoader
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.PrivacyPolicy
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.data.pack.PackInstallProgress
import com.sinodrill.app.data.pack.PackRepository
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.data.update.InAppUpdateSession
import com.sinodrill.app.data.update.UpdateCheckResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

sealed interface BootstrapState {
    data class Loading(val progress: PackInstallProgress? = null) : BootstrapState
    data object Ready : BootstrapState
    data class Error(val message: String) : BootstrapState
}

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val packRepository: PackRepository,
    private val preferences: UserPreferencesRepository,
    val appUpdateChecker: AppUpdateChecker,
    val ttsController: TtsController
) : ViewModel() {

    val privacyPolicy: PrivacyPolicy = PrivacyPolicyLoader.loadFromAssets(context)

    val settings: StateFlow<UserSettingsState?> = preferences.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    private val _bootstrapState = MutableStateFlow<BootstrapState>(BootstrapState.Loading())
    val bootstrapState: StateFlow<BootstrapState> = _bootstrapState.asStateFlow()

    val updateSession = InAppUpdateSession(appUpdateChecker, viewModelScope)

    private val startupUpdateTriggered = AtomicBoolean(false)

    init {
        retrySeed()
        // Privacy compliance: strictly defer all network update checks until consent is persisted.
        viewModelScope.launch {
            preferences.settingsFlow.first {
                it.privacyAcceptedVersion >= privacyPolicy.policyVersion
            }
            if (startupUpdateTriggered.compareAndSet(false, true)) {
                silentCheckStartupUpdate()
            }
        }
    }

    fun retrySeed() {
        viewModelScope.launch {
            _bootstrapState.value = BootstrapState.Loading()
            runCatching {
                packRepository.ensureCorePackSeeded { progress ->
                    _bootstrapState.value = BootstrapState.Loading(progress)
                }
            }.onSuccess {
                _bootstrapState.value = BootstrapState.Ready
            }.onFailure { err ->
                _bootstrapState.value = BootstrapState.Error(
                    err.message ?: "核心离线词库初始化失败"
                )
            }
        }
    }

    private fun silentCheckStartupUpdate() {
        viewModelScope.launch {
            runCatching {
                appUpdateChecker.checkStartupIfDue()
            }.onSuccess { res ->
                if (res is UpdateCheckResult.UpdateAvailable) {
                    updateSession.show(res)
                }
            }
        }
    }

    fun setThemeStyle(style: ThemeStyle) {
        viewModelScope.launch { preferences.setThemeStyle(style) }
    }

    fun setColorMode(mode: ColorMode) {
        viewModelScope.launch { preferences.setColorMode(mode) }
    }

    fun acceptPrivacyPolicy(version: Int = privacyPolicy.policyVersion) {
        viewModelScope.launch { preferences.setPrivacyAcceptedVersion(version) }
    }
}
