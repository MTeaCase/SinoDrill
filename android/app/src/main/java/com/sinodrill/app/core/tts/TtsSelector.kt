package com.sinodrill.app.core.tts

sealed interface TtsSelectionResult {
    val mode: String

    data class LocalAudio(
        val audioKey: String,
        val rate: Float
    ) : TtsSelectionResult {
        override val mode: String = "local_audio"
    }

    data class SystemTts(
        val spokenText: String,
        val rate: Float
    ) : TtsSelectionResult {
        override val mode: String = "system_tts"
    }

    data object VisualPinyinFallback : TtsSelectionResult {
        override val mode: String = "visual_pinyin_fallback"
    }
}

object TtsSelector {
    const val DEFAULT_TTS_RATE = 0.88f

    fun selectStrategy(
        text: String,
        ttsText: String,
        audioKey: String,
        hasLocalAudioPack: Boolean,
        hasSystemZhVoice: Boolean,
        rate: Float = DEFAULT_TTS_RATE
    ): TtsSelectionResult {
        val clampedRate = rate.coerceIn(0.5f, 1.5f)
        if (hasLocalAudioPack) {
            return TtsSelectionResult.LocalAudio(audioKey = audioKey, rate = clampedRate)
        }
        if (hasSystemZhVoice) {
            val spoken = ttsText.ifBlank { text }
            return TtsSelectionResult.SystemTts(spokenText = spoken, rate = clampedRate)
        }
        return TtsSelectionResult.VisualPinyinFallback
    }
}
