export interface TtsSelectionInput {
  text: string;
  tts_text: string;
  audio_key: string;
  hasLocalAudioPack: boolean;
  hasSystemZhVoice: boolean;
  rate?: number;
}

export type TtsSelectionResult =
  | {
      mode: 'local_audio';
      audioKey: string;
      rate: number;
    }
  | {
      mode: 'system_tts';
      spokenText: string;
      rate: number;
    }
  | {
      mode: 'visual_pinyin_fallback';
    };

export const DEFAULT_TTS_RATE = 0.88;

/**
 * Deterministic 3-tier TTS/Audio playback selector matching parity_test_vectors.json:
 * 1) Local audio pack -> 2) System zh-CN TTS using `tts_text` at 0.88x -> 3) Visual pinyin fallback.
 */
export function selectTtsStrategy(input: TtsSelectionInput): TtsSelectionResult {
  const rate = input.rate ?? DEFAULT_TTS_RATE;
  if (input.hasLocalAudioPack) {
    return {
      mode: 'local_audio',
      audioKey: input.audio_key,
      rate,
    };
  }
  if (input.hasSystemZhVoice) {
    return {
      mode: 'system_tts',
      spokenText: input.tts_text || input.text,
      rate,
    };
  }
  return {
    mode: 'visual_pinyin_fallback',
  };
}

export function findPreferredZhVoice(voices: SpeechSynthesisVoice[]): SpeechSynthesisVoice | null {
  if (!voices.length) return null;
  const exactLocal = voices.find(
    (v) => v.lang.toLowerCase() === 'zh-cn' && v.localService
  );
  if (exactLocal) return exactLocal;

  const exactAny = voices.find((v) => v.lang.toLowerCase() === 'zh-cn');
  if (exactAny) return exactAny;

  const zhPrefix = voices.find((v) => v.lang.toLowerCase().startsWith('zh'));
  return zhPrefix ?? null;
}

export interface SpeakResult {
  mode: 'system_tts' | 'visual_pinyin_fallback';
  voiceName?: string;
}

export function stopSpeaking(): void {
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      // ignore speechSynthesis cleanup errors
    }
  }
}

export function speakClassicalText(params: {
  text: string;
  tts_text: string;
  audio_key: string;
  rate?: number;
  onStart?: () => void;
  onEnd?: () => void;
  onFallback?: () => void;
}): SpeakResult {
  const rate = Math.max(0.5, Math.min(1.5, params.rate ?? DEFAULT_TTS_RATE));

  if (typeof window === 'undefined' || !('speechSynthesis' in window) || typeof SpeechSynthesisUtterance === 'undefined') {
    params.onFallback?.();
    params.onEnd?.();
    return { mode: 'visual_pinyin_fallback' };
  }

  const synth = window.speechSynthesis;
  const voices = synth.getVoices ? synth.getVoices() : [];
  const zhVoice = findPreferredZhVoice(voices);

  // If voices list is populated and contains zero Chinese voices, silently degrade to visual pinyin.
  // Note: some browsers populate getVoices() lazily on first utterance; if voices is empty, still check lang support safely.
  if (voices.length > 0 && !zhVoice) {
    params.onFallback?.();
    params.onEnd?.();
    return { mode: 'visual_pinyin_fallback' };
  }

  const selection = selectTtsStrategy({
    text: params.text,
    tts_text: params.tts_text,
    audio_key: params.audio_key,
    hasLocalAudioPack: false,
    hasSystemZhVoice: true,
    rate,
  });

  if (selection.mode !== 'system_tts') {
    params.onFallback?.();
    params.onEnd?.();
    return { mode: 'visual_pinyin_fallback' };
  }

  try {
    synth.cancel();
    const utterance = new SpeechSynthesisUtterance(selection.spokenText);
    utterance.lang = 'zh-CN';
    utterance.rate = selection.rate;
    utterance.pitch = 1.0;
    if (zhVoice) {
      utterance.voice = zhVoice;
    }
    utterance.onstart = () => params.onStart?.();
    utterance.onend = () => params.onEnd?.();
    utterance.onerror = () => {
      params.onFallback?.();
      params.onEnd?.();
    };
    synth.speak(utterance);
    return { mode: 'system_tts', voiceName: zhVoice?.name };
  } catch {
    params.onFallback?.();
    params.onEnd?.();
    return { mode: 'visual_pinyin_fallback' };
  }
}
