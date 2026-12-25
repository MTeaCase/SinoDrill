package com.sinodrill.app.core.tts

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class TtsFallbackEvent(val message: String)

/**
 * Lifecycle-aware 3-tier TTS engine:
 * 1) Local downloaded audio pack (`filesDir/audio/<audioKey>.opus`) via [MediaPlayer]
 * 2) Android [TextToSpeech] with multi-locale Chinese voice detection + engine fallback,
 *    speaking `tts_text` at 0.88x rate
 * 3) Silent degradation emitting [TtsFallbackEvent] so UI expands `context_pinyin` ruby annotations
 */
@Singleton
class TtsController @Inject constructor(
    @ApplicationContext private val context: Context
) : DefaultLifecycleObserver, TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null
    private var ttsInitialized = false
    private var ttsInitializing = false
    private var zhVoiceAvailable = false
    @Volatile
    private var isDestroyed = false
    private var pendingSpeak: Triple<String, Float, String>? = null
    private val triedEngines = mutableSetOf<String>()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _fallbackEvents = MutableSharedFlow<TtsFallbackEvent>(extraBufferCapacity = 4)
    val fallbackEvents: SharedFlow<TtsFallbackEvent> = _fallbackEvents.asSharedFlow()

    fun warmUp() {
        runCatching { ensureInitialized() }
    }

    private fun ensureInitialized(explicitEngine: String? = null) {
        if (tts != null || ttsInitializing) return
        ttsInitializing = true
        ttsInitialized = false
        tts = if (explicitEngine.isNullOrBlank()) {
            TextToSpeech(context, this)
        } else {
            TextToSpeech(context, this, explicitEngine)
        }
    }

    override fun onInit(status: Int) {
        ttsInitializing = false
        val engine = tts
        if (isDestroyed) {
            runCatching { engine?.shutdown() }
            tts = null
            ttsInitialized = false
            pendingSpeak = null
            return
        }
        if (status == TextToSpeech.SUCCESS && engine != null) {
            runCatching {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }

            zhVoiceAvailable = configureChineseVoice(engine)
            if (!zhVoiceAvailable) {
                val fallbackPkg = findNextAvailableEngine(engine.defaultEngine)
                if (fallbackPkg != null) {
                    triedEngines.add(fallbackPkg)
                    runCatching { engine.shutdown() }
                    tts = null
                    ensureInitialized(fallbackPkg)
                    return
                }
            }

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    _isSpeaking.value = false
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    _fallbackEvents.tryEmit(
                        TtsFallbackEvent("当前设备中文语音朗读失败，已展开重点注音")
                    )
                }
            })
            ttsInitialized = true

            val pending = pendingSpeak
            pendingSpeak = null
            if (pending != null) {
                if (zhVoiceAvailable) {
                    speakNow(engine, pending.first, pending.second, pending.third)
                } else {
                    emitFallback()
                }
            }
        } else {
            val fallbackPkg = findNextAvailableEngine(engine?.defaultEngine)
            runCatching { engine?.shutdown() }
            tts = null
            ttsInitialized = false
            zhVoiceAvailable = false

            if (fallbackPkg != null) {
                triedEngines.add(fallbackPkg)
                ensureInitialized(fallbackPkg)
                return
            }

            if (pendingSpeak != null) {
                pendingSpeak = null
                emitFallback()
            }
        }
    }

    private fun configureChineseVoice(engine: TextToSpeech): Boolean {
        val candidateLocales = listOf(
            Locale.SIMPLIFIED_CHINESE,
            Locale.CHINESE,
            Locale.forLanguageTag("zh-Hans-CN"),
            Locale.forLanguageTag("cmn-Hans-CN"),
            Locale.forLanguageTag("zh-Hans"),
            Locale.TRADITIONAL_CHINESE
        )
        for (locale in candidateLocales) {
            val res = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                return true
            }
        }

        // Fallback: inspect installed voices directly (covers OEM ROMs where isLanguageAvailable/setLanguage is picky)
        val zhVoice = runCatching {
            engine.voices?.firstOrNull { v ->
                !v.isNetworkConnectionRequired &&
                    v.locale != null &&
                    v.locale.language.equals("zh", ignoreCase = true)
            } ?: engine.voices?.firstOrNull { v ->
                v.locale != null && v.locale.language.equals("zh", ignoreCase = true)
            }
        }.getOrNull()

        if (zhVoice != null) {
            runCatching {
                engine.voice = zhVoice
                engine.language = zhVoice.locale
            }
            return true
        }

        val defaultLocale = runCatching { engine.defaultVoice?.locale }.getOrNull()
        return defaultLocale?.language?.equals("zh", ignoreCase = true) == true
    }

    private fun findNextAvailableEngine(currentEngine: String?): String? {
        if (!currentEngine.isNullOrBlank()) triedEngines.add(currentEngine)
        val pm = context.packageManager
        val resolved = runCatching {
            pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                .mapNotNull { it.serviceInfo?.packageName }
        }.getOrDefault(emptyList())
        return resolved.firstOrNull { it !in triedEngines }
    }

    fun speak(
        text: String,
        ttsText: String,
        audioKey: String,
        rate: Float = TtsSelector.DEFAULT_TTS_RATE
    ): TtsSelectionResult {
        stop()
        ensureInitialized()

        val localAudioFile = resolveLocalAudioFile(audioKey)
        val hasLocal = localAudioFile != null
        val canUseSystemTts = !ttsInitialized || zhVoiceAvailable

        val selection = TtsSelector.selectStrategy(
            text = text,
            ttsText = ttsText,
            audioKey = audioKey,
            hasLocalAudioPack = hasLocal,
            hasSystemZhVoice = canUseSystemTts,
            rate = rate
        )

        return when (selection) {
            is TtsSelectionResult.LocalAudio -> {
                playLocalFile(localAudioFile!!, selection.rate)
                selection
            }
            is TtsSelectionResult.SystemTts -> {
                val engine = tts
                if (!ttsInitialized) {
                    pendingSpeak = Triple(selection.spokenText, selection.rate, audioKey)
                    selection
                } else if (engine != null && zhVoiceAvailable) {
                    speakNow(engine, selection.spokenText, selection.rate, audioKey)
                    selection
                } else {
                    emitFallback()
                    TtsSelectionResult.VisualPinyinFallback
                }
            }
            is TtsSelectionResult.VisualPinyinFallback -> {
                emitFallback()
                selection
            }
        }
    }

    private fun speakNow(engine: TextToSpeech, spokenText: String, rate: Float, utteranceId: String) {
        val code = runCatching {
            engine.setSpeechRate(rate)
            engine.setPitch(1.0f)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            engine.speak(spokenText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (code == TextToSpeech.ERROR) {
            emitFallback()
        }
    }

    private fun resolveLocalAudioFile(audioKey: String): File? {
        val audioDir = File(context.filesDir, "audio")
        if (!audioDir.exists()) return null
        val opus = File(audioDir, "$audioKey.opus")
        if (opus.isFile) return opus
        val mp3 = File(audioDir, "$audioKey.mp3")
        return if (mp3.isFile) mp3 else null
    }

    private fun playLocalFile(file: File, rate: Float) {
        runCatching {
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                playbackParams = playbackParams.setSpeed(rate)
                setOnCompletionListener {
                    _isSpeaking.value = false
                    it.release()
                    if (mediaPlayer === it) mediaPlayer = null
                }
                setOnErrorListener { mp, _, _ ->
                    _isSpeaking.value = false
                    mp.release()
                    if (mediaPlayer === mp) mediaPlayer = null
                    emitFallback()
                    true
                }
                _isSpeaking.value = true
                start()
            }
            mediaPlayer = player
        }.onFailure {
            _isSpeaking.value = false
            emitFallback()
        }
    }

    private fun emitFallback() {
        _isSpeaking.value = false
        _fallbackEvents.tryEmit(
            TtsFallbackEvent("当前设备暂未检测到可用中文语音引擎，已展开重点注音")
        )
    }

    fun stop() {
        pendingSpeak = null
        runCatching { tts?.stop() }
        runCatching {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        mediaPlayer = null
        _isSpeaking.value = false
    }

    override fun onCreate(owner: LifecycleOwner) {
        isDestroyed = false
    }

    override fun onStop(owner: LifecycleOwner) {
        stop()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        isDestroyed = true
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ttsInitialized = false
        ttsInitializing = false
        triedEngines.clear()
    }
}
