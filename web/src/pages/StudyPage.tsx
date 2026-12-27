import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowLeft,
  Bookmark,
  CheckCircle2,
  GitFork,
  HelpCircle,
  RefreshCw,
  Volume2,
  XCircle,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { CultureDrillCard } from '@/components/CultureDrillCard';
import {
  DictationDrillCard,
  type DictationSubMode,
} from '@/components/DictationDrillCard';
import { ExamScopePopover } from '@/components/ExamScopePopover';
import {
  PunctuationDrillCard,
  type ExternalDrillSubmitMeta,
  type PunctuationSubMode,
} from '@/components/PunctuationDrillCard';
import { RubySentence } from '@/components/RubySentence';
import {
  TranslationDrillCard,
  type TranslationSubMode,
} from '@/components/TranslationDrillCard';
import {
  evaluateSessionRetryDecision,
  formatExamScopeLabel,
} from '@/core/examScope';
import {
  mapResponseToRating,
  previewAllRatings,
  type NumericRating,
} from '@/core/fsrs';
import { formatTranslationDisplay, getGrammarTagLabel } from '@/core/labels';
import { speakClassicalText, stopSpeaking } from '@/core/tts';
import {
  buildContextChoiceNonSpoilerHint,
  type BuiltQuestion,
  type QueuedStudyItem,
} from '@/core/quizEngine';
import {
  buildQuestionForQueuedItem,
  commitReview,
  loadBookmarkReviewQueue,
  loadComprehensiveSessionQueue,
  loadExamDrillQueue,
  loadMistakeRetestQueue,
  loadSessionQueue,
  toggleBookmark,
  type MistakeFilterCategory,
} from '@/db/queries';
import { db, ensureDefaultSettings, updateUserSettings } from '@/db/schema';
import { EXTRA_EXAM_PACK_ID, EXTRA_EXAM_V2_PACK_ID } from '@/packs/packManager';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import type { ExamScopePref, ExerciseMode, Wordbook } from '@/types/contracts';

type StudyRouteMode = 'mixed' | 'comprehensive' | ExerciseMode | 'mistakes' | 'bookmarks';
type ExamScopedMode = 'punctuation_drill' | 'dictation_drill' | 'translation_drill' | 'culture_drill';

const VALID_STUDY_MODES = new Set<StudyRouteMode>([
  'mixed',
  'comprehensive',
  'context_choice',
  'same_char_compare',
  'grammar_drill',
  'punctuation_drill',
  'dictation_drill',
  'translation_drill',
  'culture_drill',
  'mistakes',
  'bookmarks',
]);

const STUDY_SESSION_STORAGE_KEY = 'sinodrill-study-session-v1';
const STUDY_SESSION_TTL_MS = 4 * 60 * 60 * 1000;

interface PersistedStudySession {
  scopeKey: string;
  wordbook: Wordbook | null;
  queue: QueuedStudyItem[];
  cursor: number;
  sessionDoneCount: number;
  streakCount: number;
  autoSwitchedToGrammar: boolean;
  examTotalAvailable: number | null;
  savedAt: number;
}

function readPersistedStudySession(scopeKey: string): PersistedStudySession | null {
  try {
    const raw = window.sessionStorage.getItem(STUDY_SESSION_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as PersistedStudySession;
    if (
      !parsed ||
      parsed.scopeKey !== scopeKey ||
      !Array.isArray(parsed.queue) ||
      parsed.queue.length === 0 ||
      parsed.cursor < 0 ||
      parsed.cursor >= parsed.queue.length ||
      Date.now() - parsed.savedAt > STUDY_SESSION_TTL_MS
    ) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

function writePersistedStudySession(session: PersistedStudySession | null): void {
  try {
    if (!session) {
      window.sessionStorage.removeItem(STUDY_SESSION_STORAGE_KEY);
      return;
    }
    window.sessionStorage.setItem(STUDY_SESSION_STORAGE_KEY, JSON.stringify(session));
  } catch {
    // ignore storage errors
  }
}

function questionHasPinyinData(question: BuiltQuestion | null): boolean {
  if (!question) return false;
  switch (question.mode) {
    case 'context_choice':
      return question.sentence.context_pinyin.length > 0;
    case 'same_char_compare':
      if (question.variant === 'exam_4choice') {
        return (
          question.stemSentence.context_pinyin.length > 0 ||
          question.choices.some((c) => c.sentence.context_pinyin.length > 0)
        );
      }
      return (
        question.sentenceA.context_pinyin.length > 0 ||
        question.sentenceB.context_pinyin.length > 0
      );
    case 'grammar_drill':
      return (question.drill.context_pinyin?.length ?? 0) > 0;
    case 'punctuation_drill':
    case 'dictation_drill':
    case 'translation_drill':
    case 'culture_drill':
      return (question.drill.context_pinyin?.length ?? 0) > 0;
  }
}

export function StudyPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const rawModeParam = searchParams.get('mode');
  const isUnknownMode =
    rawModeParam !== null &&
    rawModeParam !== '' &&
    !VALID_STUDY_MODES.has(rawModeParam as StudyRouteMode);
  const modeParam: StudyRouteMode =
    !rawModeParam || isUnknownMode ? 'mixed' : (rawModeParam as StudyRouteMode);
  const mistakeFilter =
    (searchParams.get('filter') as MistakeFilterCategory | null) ?? 'all';
  const wbParam = searchParams.get('wordbook') ?? undefined;

  const { registry, installPack, refreshRegistry } = usePackBootstrap();
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const settingsReady = settings !== undefined;

  const [wordbook, setWordbook] = useState<Wordbook | null>(null);
  const [queue, setQueue] = useState<QueuedStudyItem[]>([]);
  const [cursor, setCursor] = useState(0);
  const [question, setQuestion] = useState<BuiltQuestion | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadedScopeKey, setLoadedScopeKey] = useState<string | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [buildQuestionError, setBuildQuestionError] = useState<string | null>(null);
  const [sessionDoneCount, setSessionDoneCount] = useState(0);
  const [autoSwitchedToGrammar, setAutoSwitchedToGrammar] = useState(false);

  // v1.2 / v1.3 sub-mode, scope & genre preferences
  const [punctSubMode, setPunctSubMode] = useState<PunctuationSubMode>('free');
  const [dictationSubMode, setDictationSubMode] = useState<DictationSubMode>('blank_tiles');
  const [transSubMode, setTransSubMode] = useState<TranslationSubMode>('blanks');
  const dictationGenre: 'all' | 'prose' | 'poetry' =
    settings?.examScopes?.dictation_drill?.genre ?? 'all';
  const [scopePopoverOpen, setScopePopoverOpen] = useState(false);
  const [examTotalAvailable, setExamTotalAvailable] = useState<number | null>(null);
  const [examPackInstalled, setExamPackInstalled] = useState<boolean>(true);
  const [reloadingExamPack, setReloadingExamPack] = useState(false);
  const [examInstallError, setExamInstallError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);
  const [retryToast, setRetryToast] = useState(false);
  const sessionGenRef = useRef(0);
  const retryToastTimerRef = useRef<number | null>(null);

  const activeWordbookStage = useLiveQuery(async () => {
    if (!settings?.activeWordbookId) return 'senior' as const;
    const wb = await db.wordbooks.get(settings.activeWordbookId);
    return wb?.stage ?? ('senior' as const);
  }, [settings?.activeWordbookId]);

  // Unified drill footer & shortcut refs
  const drillSubmitRef = useRef<(() => void) | null>(null);
  const drillHintRef = useRef<(() => void) | null>(null);
  const drillCultureChooseRef = useRef<((key: 'A' | 'B' | 'C' | 'D') => void) | null>(null);
  const [drillSubmitMeta, setDrillSubmitMeta] = useState<ExternalDrillSubmitMeta>({
    canSubmit: false,
    label: '提交核对',
  });
  const handleDrillSubmitMetaChange = useCallback((meta: ExternalDrillSubmitMeta) => {
    setDrillSubmitMeta((prev) =>
      prev.canSubmit === meta.canSubmit && prev.label === meta.label ? prev : meta
    );
  }, []);
  const handleTranslationSubmitMetaChange = useCallback(
    (meta: { label: string; disabled: boolean }) => {
      const nextCanSubmit = !meta.disabled;
      setDrillSubmitMeta((prev) =>
        prev.canSubmit === nextCanSubmit && prev.label === meta.label
          ? prev
          : { canSubmit: nextCanSubmit, label: meta.label }
      );
    },
    []
  );
  const advanceLockRef = useRef(false);
  const hasAutoCommittedRef = useRef(false);
  const showFsrsRatingBar = settings?.showFsrsRatingBar ?? false;

  // Per-question state
  const [showPinyin, setShowPinyin] = useState(true);
  const [usedHint, setUsedHint] = useState(false);
  const [selectedChoice, setSelectedChoice] = useState<string | null>(null);
  const [hasSubmitted, setHasSubmitted] = useState(false);
  const [isCorrect, setIsCorrect] = useState(false);
  const [hesitatedOrChanged, setHesitatedOrChanged] = useState(false);
  const [recommendedRating, setRecommendedRating] = useState<NumericRating>(3);
  const [chosenRating, setChosenRating] = useState<NumericRating>(3);
  const [ttsFallbackNotice, setTtsFallbackNotice] = useState(false);
  const [isSpeaking, setIsSpeaking] = useState(false);
  const [bookmarked, setBookmarked] = useState(false);
  const [streakCount, setStreakCount] = useState(0);

  // Elapsed timer paused when document hidden
  const activeElapsedMsRef = useRef(0);
  const lastVisibleStartRef = useRef<number | null>(null);
  const [elapsedSecondsDisplay, setElapsedSecondsDisplay] = useState(0);

  const currentModeScopeStr = useMemo(() => {
    if (
      modeParam === 'punctuation_drill' ||
      modeParam === 'dictation_drill' ||
      modeParam === 'translation_drill' ||
      modeParam === 'culture_drill'
    ) {
      return JSON.stringify(settings?.examScopes?.[modeParam] ?? { stage: 'auto', scope: 'all' });
    }
    if (modeParam === 'comprehensive') {
      return JSON.stringify({
        mods: settings?.mixedSessionModules ?? ['vocab_core'],
        per: settings?.dailyMixedExamPerMode ?? 3,
        scopes: settings?.examScopes ?? {},
      });
    }
    return '';
  }, [
    modeParam,
    settings?.examScopes,
    settings?.mixedSessionModules,
    settings?.dailyMixedExamPerMode,
  ]);

  const scopeKey = useMemo(
    () =>
      `${modeParam}|${wbParam ?? '_active'}|${mistakeFilter}|${currentModeScopeStr}`,
    [modeParam, wbParam, mistakeFilter, currentModeScopeStr]
  );

  const isTransitioning =
    !isUnknownMode && (!settingsReady || loading || loadedScopeKey !== scopeKey);
  const currentItem = loadedScopeKey === scopeKey ? queue[cursor] ?? null : null;

  useEffect(() => {
    return () => {
      if (retryToastTimerRef.current !== null) {
        window.clearTimeout(retryToastTimerRef.current);
        retryToastTimerRef.current = null;
      }
      stopSpeaking();
    };
  }, []);

  useEffect(() => {
    if (!settingsReady || isUnknownMode) return;
    let cancelled = false;
    const gen = ++sessionGenRef.current;

    // Reset all per-session / per-question state and refs cleanly on mode/scope switch
    setLoading(true);
    setLoadedScopeKey(null);
    setLoadError(null);
    setBuildQuestionError(null);
    setQueue([]);
    setCursor(0);
    setQuestion(null);
    setExamTotalAvailable(null);
    setExamPackInstalled(true);
    setExamInstallError(null);
    setAutoSwitchedToGrammar(false);
    setSelectedChoice(null);
    setHasSubmitted(false);
    hasAutoCommittedRef.current = false;
    setIsCorrect(false);
    setUsedHint(false);
    setHesitatedOrChanged(false);
    setBookmarked(false);
    setTtsFallbackNotice(false);
    setIsSpeaking(false);
    setScopePopoverOpen(false);
    setRetryToast(false);
    if (retryToastTimerRef.current !== null) {
      window.clearTimeout(retryToastTimerRef.current);
      retryToastTimerRef.current = null;
    }
    drillSubmitRef.current = null;
    drillHintRef.current = null;
    drillCultureChooseRef.current = null;
    setDrillSubmitMeta({ canSubmit: false, label: '提交核对' });
    advanceLockRef.current = false;

    if (reloadNonce === 0) {
      const saved = readPersistedStudySession(scopeKey);
      if (saved) {
        setWordbook(saved.wordbook);
        setQueue(saved.queue);
        setCursor(saved.cursor);
        setSessionDoneCount(saved.sessionDoneCount);
        setStreakCount(saved.streakCount);
        setAutoSwitchedToGrammar(saved.autoSwitchedToGrammar);
        setExamTotalAvailable(saved.examTotalAvailable);
        setExamPackInstalled(true);
        setLoadedScopeKey(scopeKey);
        setLoading(false);
        return () => {
          cancelled = true;
          stopSpeaking();
          setIsSpeaking(false);
        };
      }
    }

    const load = async () => {
      if (
        modeParam === 'punctuation_drill' ||
        modeParam === 'dictation_drill' ||
        modeParam === 'translation_drill' ||
        modeParam === 'culture_drill'
      ) {
        const res = await loadExamDrillQueue({
          mode: modeParam,
          genre: modeParam === 'dictation_drill' ? dictationGenre : undefined,
        });
        if (cancelled || sessionGenRef.current !== gen) return;
        setWordbook(null);
        setExamPackInstalled(res.packInstalled);
        setExamTotalAvailable(res.totalAvailable);
        setQueue(res.stats.queue);
        setCursor(0);
        setSessionDoneCount(0);
        setLoadedScopeKey(scopeKey);
        setLoading(false);
        return;
      }

      if (modeParam === 'comprehensive') {
        const comp = await loadComprehensiveSessionQueue({ wordbookId: wbParam });
        if (cancelled || sessionGenRef.current !== gen) return;
        setWordbook(comp.wordbook);
        setQueue(comp.stats.queue);
        setCursor(0);
        setSessionDoneCount(0);
        setLoadedScopeKey(scopeKey);
        setLoading(false);
        return;
      }

      if (modeParam === 'mistakes') {
        const mistakeQ = await loadMistakeRetestQueue({ filter: mistakeFilter });
        const fallbackWb = await db.wordbooks.orderBy('order').first();
        if (cancelled || sessionGenRef.current !== gen) return;
        setWordbook(fallbackWb ?? null);
        setQueue(mistakeQ);
        setCursor(0);
        setSessionDoneCount(0);
        setLoadedScopeKey(scopeKey);
        setLoading(false);
        return;
      }

      if (modeParam === 'bookmarks') {
        const bmQ = await loadBookmarkReviewQueue();
        const fallbackWb = await db.wordbooks.orderBy('order').first();
        if (cancelled || sessionGenRef.current !== gen) return;
        setWordbook(fallbackWb ?? null);
        setQueue(bmQ);
        setCursor(0);
        setSessionDoneCount(0);
        setLoadedScopeKey(scopeKey);
        setLoading(false);
        return;
      }

      const {
        wordbook: wb,
        stats,
        autoSwitchedToGrammarWordbook,
      } = await loadSessionQueue({
        wordbookId: wbParam,
        modeFilter: modeParam,
      });
      if (cancelled || sessionGenRef.current !== gen) return;
      setWordbook(wb);
      setAutoSwitchedToGrammar(autoSwitchedToGrammarWordbook);
      setQueue(stats.queue);
      setCursor(0);
      setSessionDoneCount(0);
      setLoadedScopeKey(scopeKey);
      setLoading(false);
    };

    load().catch((err) => {
      if (!cancelled && sessionGenRef.current === gen) {
        setLoadError(err instanceof Error ? err.message : '加载练习队列失败，请重试');
        setQueue([]);
        setCursor(0);
        setLoadedScopeKey(scopeKey);
        setLoading(false);
      }
    });
    return () => {
      cancelled = true;
      stopSpeaking();
      setIsSpeaking(false);
    };
  }, [settingsReady, isUnknownMode, scopeKey, modeParam, mistakeFilter, wbParam, dictationGenre, reloadNonce]);

  // Persist active session progress across /lexicon/:entryId roundtrips
  useEffect(() => {
    if (!settingsReady || isUnknownMode || loading || loadedScopeKey !== scopeKey) return;
    if (queue.length > 0 && cursor < queue.length) {
      writePersistedStudySession({
        scopeKey,
        wordbook,
        queue,
        cursor,
        sessionDoneCount,
        streakCount,
        autoSwitchedToGrammar,
        examTotalAvailable,
        savedAt: Date.now(),
      });
    } else if (queue.length > 0 && cursor >= queue.length) {
      writePersistedStudySession(null);
    }
  }, [
    settingsReady,
    isUnknownMode,
    loading,
    loadedScopeKey,
    scopeKey,
    wordbook,
    queue,
    cursor,
    sessionDoneCount,
    streakCount,
    autoSwitchedToGrammar,
    examTotalAvailable,
  ]);

  useEffect(() => {
    if (!currentItem) {
      setQuestion(null);
      setBuildQuestionError(null);
      return;
    }
    let cancelled = false;
    const gen = sessionGenRef.current;
    setSelectedChoice(null);
    setHasSubmitted(false);
    hasAutoCommittedRef.current = false;
    setIsCorrect(false);
    setUsedHint(false);
    setHesitatedOrChanged(false);
    setTtsFallbackNotice(false);
    setIsSpeaking(false);
    setBuildQuestionError(null);
    drillSubmitRef.current = null;
    drillHintRef.current = null;
    drillCultureChooseRef.current = null;
    activeElapsedMsRef.current = 0;
    lastVisibleStartRef.current = document.visibilityState === 'visible' ? Date.now() : null;
    setElapsedSecondsDisplay(0);

    buildQuestionForQueuedItem(currentItem, wordbook)
      .then(async (q) => {
        if (cancelled || sessionGenRef.current !== gen) return;
        setQuestion(q);
        if (q) {
          const bmTarget =
            q.mode === 'grammar_drill' ||
            q.mode === 'punctuation_drill' ||
            q.mode === 'dictation_drill' ||
            q.mode === 'translation_drill' ||
            q.mode === 'culture_drill'
              ? (['drill', q.drill.drill_id] as const)
              : (['entry', q.entry.entry_id] as const);
          const existingBm = await db.bookmarks.get([bmTarget[0], bmTarget[1]]);
          if (!cancelled && sessionGenRef.current === gen) {
            setBookmarked(Boolean(existingBm));
          }
        }
      })
      .catch((err) => {
        if (!cancelled && sessionGenRef.current === gen) {
          setQuestion(null);
          setBuildQuestionError(err instanceof Error ? err.message : '题目加载失败，请重试');
        }
      });

    return () => {
      cancelled = true;
      stopSpeaking();
      setIsSpeaking(false);
    };
  }, [currentItem, wordbook]);

  // Visibility-aware timer
  useEffect(() => {
    if (hasSubmitted || !question) return;

    const onVisChange = () => {
      if (document.visibilityState === 'hidden') {
        if (lastVisibleStartRef.current !== null) {
          activeElapsedMsRef.current += Date.now() - lastVisibleStartRef.current;
          lastVisibleStartRef.current = null;
        }
      } else {
        lastVisibleStartRef.current = Date.now();
      }
    };

    document.addEventListener('visibilitychange', onVisChange);
    const timer = window.setInterval(() => {
      const running =
        lastVisibleStartRef.current !== null ? Date.now() - lastVisibleStartRef.current : 0;
      const total = Math.min(60000, activeElapsedMsRef.current + running);
      setElapsedSecondsDisplay(Math.floor(total / 1000));
    }, 500);

    return () => {
      document.removeEventListener('visibilitychange', onVisChange);
      window.clearInterval(timer);
    };
  }, [hasSubmitted, question]);

  const currentStoredState = useLiveQuery(async () => {
    if (!currentItem) return undefined;
    if (currentItem.targetType === 'sense') {
      return db.sense_states.get(currentItem.targetId);
    }
    return db.drill_states.get(currentItem.targetId);
  }, [currentItem?.targetId, currentItem?.targetType]);

  const ratingPreviews = useMemo(() => {
    return previewAllRatings(currentStoredState, new Date(), settings?.enableFuzz ?? false);
  }, [currentStoredState, settings?.enableFuzz, hasSubmitted]);

  const getElapsedMs = () => {
    const running =
      lastVisibleStartRef.current !== null ? Date.now() - lastVisibleStartRef.current : 0;
    return Math.min(60000, activeElapsedMsRef.current + running);
  };

  const handlePlayTts = useCallback(
    (text: string, ttsText: string, audioKey: string) => {
      const res = speakClassicalText({
        text,
        tts_text: ttsText,
        audio_key: audioKey,
        rate: settings?.ttsRate ?? 0.88,
        onStart: () => setIsSpeaking(true),
        onEnd: () => setIsSpeaking(false),
        onFallback: () => {
          setShowPinyin(true);
          setTtsFallbackNotice(true);
        },
      });
      if (res.mode === 'visual_pinyin_fallback') {
        setShowPinyin(true);
        setTtsFallbackNotice(true);
      }
    },
    [settings?.ttsRate]
  );

  const triggerAutoCommit = useCallback(
    (
      rating: NumericRating,
      correct: boolean,
      usedHintFlag: boolean,
      elapsedMs: number
    ) => {
      if (showFsrsRatingBar || hasAutoCommittedRef.current || !currentItem || !question) {
        return;
      }
      const retryDecision = evaluateSessionRetryDecision(rating, Boolean(currentItem.isRetry));
      hasAutoCommittedRef.current = true;
      if (!retryDecision.shouldWriteReviewLog) {
        return;
      }
      const sentenceId =
        question.mode === 'context_choice'
          ? question.sentence.sentence_id
          : question.mode === 'same_char_compare'
            ? question.variant === 'exam_4choice'
              ? question.stemSentence.sentence_id
              : question.sentenceA.sentence_id
            : null;
      void commitReview({
        targetType: currentItem.targetType,
        targetId: currentItem.targetId,
        exerciseMode: currentItem.mode,
        sentenceId,
        rating,
        responseMs: elapsedMs,
        usedHint: usedHintFlag,
        isCorrect: correct,
        enableFuzz: settings?.enableFuzz ?? false,
        previewCard: ratingPreviews[rating].card,
      });
    },
    [showFsrsRatingBar, currentItem, question, settings?.enableFuzz, ratingPreviews]
  );

  const finalizeSelection = useCallback(
    (choiceId: string, correct: boolean, markedEasy = false) => {
      if (hasSubmitted) return;
      const elapsedMs = getElapsedMs();
      setSelectedChoice(choiceId);
      setIsCorrect(correct);
      setHasSubmitted(true);
      setStreakCount((prev) => (correct ? prev + 1 : 0));
      const autoRating = mapResponseToRating({
        correct,
        usedHint,
        hesitatedOrChanged,
        elapsedMs,
        markedEasy,
      });
      setRecommendedRating(autoRating);
      setChosenRating(autoRating);
      triggerAutoCommit(autoRating, correct, usedHint, elapsedMs);
    },
    [hasSubmitted, usedHint, hesitatedOrChanged, triggerAutoCommit]
  );

  const handleQuickEasy = useCallback(async () => {
    if (!currentItem || !question || advanceLockRef.current) return;
    advanceLockRef.current = true;
    const gen = sessionGenRef.current;
    try {
      setStreakCount((prev) => prev + 1);
      const elapsedMs = getElapsedMs();
      const sentenceId =
        question.mode === 'context_choice'
          ? question.sentence.sentence_id
          : question.mode === 'same_char_compare'
            ? question.variant === 'exam_4choice'
              ? question.stemSentence.sentence_id
              : question.sentenceA.sentence_id
            : null;

      await commitReview({
        targetType: currentItem.targetType,
        targetId: currentItem.targetId,
        exerciseMode: currentItem.mode,
        sentenceId,
        rating: 4,
        responseMs: elapsedMs,
        usedHint: false,
        isCorrect: true,
        enableFuzz: settings?.enableFuzz ?? false,
      });
      if (sessionGenRef.current !== gen) return;
      setSessionDoneCount((c) => c + 1);
      setCursor((idx) => idx + 1);
    } finally {
      if (sessionGenRef.current === gen) {
        advanceLockRef.current = false;
      }
    }
  }, [currentItem, question, settings?.enableFuzz]);

  const handleAdvanceNext = useCallback(async () => {
    if (!currentItem || !question || advanceLockRef.current) return;
    advanceLockRef.current = true;
    const gen = sessionGenRef.current;
    try {
      const elapsedMs = getElapsedMs();
      const sentenceId =
        question.mode === 'context_choice'
          ? question.sentence.sentence_id
          : question.mode === 'same_char_compare'
            ? question.variant === 'exam_4choice'
              ? question.stemSentence.sentence_id
              : question.sentenceA.sentence_id
            : null;

      const retryDecision = evaluateSessionRetryDecision(
        chosenRating,
        Boolean(currentItem.isRetry)
      );

      if (retryDecision.shouldWriteReviewLog && !hasAutoCommittedRef.current) {
        hasAutoCommittedRef.current = true;
        await commitReview({
          targetType: currentItem.targetType,
          targetId: currentItem.targetId,
          exerciseMode: currentItem.mode,
          sentenceId,
          rating: chosenRating,
          responseMs: elapsedMs,
          usedHint,
          isCorrect,
          enableFuzz: settings?.enableFuzz ?? false,
          previewCard: ratingPreviews[chosenRating].card,
        });
      }

      if (sessionGenRef.current !== gen) return;

      if (retryDecision.shouldAppendSessionRetry) {
        setQueue((prev) => [...prev, { ...currentItem, isRetry: true }]);
        setRetryToast(true);
        if (retryToastTimerRef.current !== null) {
          window.clearTimeout(retryToastTimerRef.current);
        }
        retryToastTimerRef.current = window.setTimeout(() => {
          retryToastTimerRef.current = null;
          if (sessionGenRef.current === gen) setRetryToast(false);
        }, 2200);
      }

      if (!currentItem.isRetry) {
        setSessionDoneCount((c) => c + 1);
      }
      setCursor((idx) => idx + 1);
    } finally {
      if (sessionGenRef.current === gen) {
        advanceLockRef.current = false;
      }
    }
  }, [currentItem, question, chosenRating, usedHint, isCorrect, settings?.enableFuzz]);

  const handleToggleBookmark = useCallback(async () => {
    if (!question) return;
    const [type, id] =
      question.mode === 'grammar_drill' ||
      question.mode === 'punctuation_drill' ||
      question.mode === 'dictation_drill' ||
      question.mode === 'translation_drill' ||
      question.mode === 'culture_drill'
        ? (['drill', question.drill.drill_id] as const)
        : (['entry', question.entry.entry_id] as const);
    const next = await toggleBookmark(type, id);
    setBookmarked(next);
  }, [question]);

  const triggerCurrentTts = useCallback(() => {
    if (!question) return;
    if (question.mode === 'context_choice') {
      handlePlayTts(question.sentence.text, question.sentence.tts_text, question.sentence.audio_key);
    } else if (question.mode === 'same_char_compare') {
      const s = question.variant === 'exam_4choice' ? question.stemSentence : question.sentenceA;
      handlePlayTts(s.text, s.tts_text, s.audio_key);
    } else if (question.mode === 'grammar_drill') {
      handlePlayTts(
        question.drill.prompt_sentence,
        question.drill.tts_text,
        question.drill.audio_key
      );
    } else if (question.mode === 'punctuation_drill') {
      handlePlayTts(question.drill.raw_text, question.drill.tts_text, question.drill.audio_key);
    } else if (question.mode === 'dictation_drill') {
      handlePlayTts(question.drill.quote_text, question.drill.tts_text, question.drill.audio_key);
    } else if (question.mode === 'translation_drill') {
      handlePlayTts(question.drill.source_text, question.drill.tts_text, question.drill.audio_key);
    } else if (question.mode === 'culture_drill') {
      handlePlayTts(
        question.drill.context_sentence ?? question.drill.term,
        question.drill.tts_text,
        question.drill.audio_key
      );
    }
  }, [question, handlePlayTts]);

  const hasPinyinData = useMemo(() => questionHasPinyinData(question), [question]);

  // Desktop keyboard shortcuts: 1-4 / A-D, H, P, R, B, Enter/Space
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.metaKey || e.ctrlKey || e.altKey) return;
      const target = e.target as HTMLElement | null;
      if (
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable)
      ) {
        return;
      }
      if (isTransitioning || !question) return;

      const key = e.key.toLowerCase();

      if (hasSubmitted) {
        if (key === 'enter' || e.key === ' ') {
          e.preventDefault();
          void handleAdvanceNext();
          return;
        }
        if (showFsrsRatingBar && key >= '1' && key <= '4') {
          e.preventDefault();
          setChosenRating(Number(key) as NumericRating);
          return;
        }
      } else {
        if (
          (key === 'enter' || e.key === ' ') &&
          (question.mode === 'punctuation_drill' ||
            question.mode === 'dictation_drill' ||
            question.mode === 'translation_drill') &&
          drillSubmitMeta.canSubmit
        ) {
          e.preventDefault();
          drillSubmitRef.current?.();
          return;
        }

        const choiceIdx =
          key === '1' || key === 'a'
            ? 0
            : key === '2' || key === 'b'
              ? 1
              : key === '3' || key === 'c'
                ? 2
                : key === '4' || key === 'd'
                  ? 3
                  : -1;

        if (choiceIdx >= 0) {
          if (
            question.mode === 'context_choice' ||
            question.mode === 'grammar_drill' ||
            (question.mode === 'same_char_compare' && question.variant === 'exam_4choice')
          ) {
            const c = question.choices[choiceIdx];
            if (c) {
              e.preventDefault();
              finalizeSelection(c.id, c.isCorrect);
              return;
            }
          } else if (question.mode === 'culture_drill') {
            const letters: Array<'A' | 'B' | 'C' | 'D'> = ['A', 'B', 'C', 'D'];
            const letter = letters[choiceIdx];
            if (letter) {
              e.preventDefault();
              drillCultureChooseRef.current?.(letter);
              return;
            }
          } else if (question.mode === 'same_char_compare' && question.variant === 'binary') {
            if (choiceIdx === 0) {
              e.preventDefault();
              finalizeSelection('SAME', question.expectSame === true);
              return;
            }
            if (choiceIdx === 1) {
              e.preventDefault();
              finalizeSelection('DIFF', question.expectSame === false);
              return;
            }
          }
        }
      }

      if (key === 'h') {
        e.preventDefault();
        if (question.mode === 'context_choice' && !hasSubmitted && !usedHint) {
          setUsedHint(true);
        } else if (
          (question.mode === 'punctuation_drill' ||
            question.mode === 'dictation_drill' ||
            question.mode === 'translation_drill' ||
            question.mode === 'culture_drill') &&
          !hasSubmitted
        ) {
          drillHintRef.current?.();
        }
        return;
      }

      if (key === 'p' && hasPinyinData) {
        e.preventDefault();
        setShowPinyin((v) => !v);
        return;
      }

      if (key === 'r') {
        e.preventDefault();
        triggerCurrentTts();
        return;
      }

      if (key === 'b' && question.mode !== 'same_char_compare') {
        e.preventDefault();
        void handleToggleBookmark();
      } else if (key === 'b' && hasSubmitted) {
        e.preventDefault();
        void handleToggleBookmark();
      }
    };

    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    isTransitioning,
    question,
    hasSubmitted,
    showFsrsRatingBar,
    usedHint,
    hasPinyinData,
    drillSubmitMeta.canSubmit,
    finalizeSelection,
    handleAdvanceNext,
    triggerCurrentTts,
    handleToggleBookmark,
  ]);

  const handleInstallExamPackFallback = async (packId = EXTRA_EXAM_PACK_ID) => {
    setReloadingExamPack(true);
    setExamInstallError(null);
    try {
      const latestRegistry = await refreshRegistry();
      const target = (latestRegistry?.packs ?? []).find((p) => p.pack_id === packId);
      if (!target) {
        setExamInstallError('未在资源目录中找到该专项包，请稍后重试。');
        return;
      }
      await installPack(target);
      setReloadNonce((n) => n + 1);
    } catch (err) {
      setExamInstallError(
        err instanceof Error ? `下载失败：${err.message}` : '下载失败，请检查网络后重试。'
      );
    } finally {
      setReloadingExamPack(false);
    }
  };

  const activeTopTab: 'vocab' | ExamScopedMode =
    modeParam === 'punctuation_drill' ||
    modeParam === 'dictation_drill' ||
    modeParam === 'translation_drill' ||
    modeParam === 'culture_drill'
      ? modeParam
      : 'vocab';

  const switchTopStudyTab = (tab: 'vocab' | ExamScopedMode) => {
    setStreakCount(0);
    writePersistedStudySession(null);
    if (tab === 'vocab') {
      navigate(wbParam ? `/study?wordbook=${wbParam}` : '/study');
    } else {
      navigate(`/study?mode=${tab}`);
    }
  };

  const handleSaveScopePref = async (next: ExamScopePref) => {
    if (activeTopTab === 'vocab') return;
    writePersistedStudySession(null);
    const cur = await ensureDefaultSettings(db);
    await updateUserSettings({
      examScopes: {
        ...(cur.examScopes ?? {}),
        [activeTopTab]: next,
      },
    });
  };

  const switchVocabSubFilter = (nextMode: 'mixed' | 'context_choice' | 'same_char_compare' | 'grammar_drill') => {
    if (nextMode === modeParam) return;
    setStreakCount(0);
    writePersistedStudySession(null);
    const params = new URLSearchParams();
    if (nextMode !== 'mixed') params.set('mode', nextMode);
    if (wbParam) params.set('wordbook', wbParam);
    const qs = params.toString();
    navigate(qs ? `/study?${qs}` : '/study');
  };

  const activeScopePref: ExamScopePref =
    activeTopTab !== 'vocab'
      ? settings?.examScopes?.[activeTopTab] ?? { stage: 'auto', scope: 'all' }
      : { stage: 'auto', scope: 'all' };

  const renderTopModeBar = () => (
    <div className="shrink-0 px-4 pb-2 space-y-1.5 border-b border-[var(--sd-divider)]">
      <div className="flex items-center justify-between gap-2">
        {/* Horizontally scrollable single-row 5-mode pill strip */}
        <div
          className="flex items-center gap-1 overflow-x-auto no-scrollbar bg-[var(--sd-surface-variant)] p-0.5 rounded-lg border border-[var(--sd-border)] shrink min-w-0"
          role="tablist"
          aria-label="练习题型切换"
        >
          {(
            [
              { key: 'vocab', label: '字词' },
              { key: 'punctuation_drill', label: '断句' },
              { key: 'dictation_drill', label: '默写' },
              { key: 'translation_drill', label: '翻译' },
              { key: 'culture_drill', label: '常识' },
            ] as const
          ).map((tab) => {
            const active =
              activeTopTab === tab.key &&
              modeParam !== 'mistakes' &&
              modeParam !== 'bookmarks' &&
              modeParam !== 'comprehensive';
            return (
              <button
                key={tab.key}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => switchTopStudyTab(tab.key)}
                className={`px-3 py-1.5 text-xs font-semibold rounded-md border whitespace-nowrap shrink-0 transition-all ${
                  active
                    ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-primary)] shadow-sm'
                    : 'border-transparent text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)]'
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* 1 Compact Scope Pill for exam modes */}
        {activeTopTab !== 'vocab' && (
          <button
            type="button"
            onClick={() => setScopePopoverOpen(true)}
            className="px-2.5 py-1.5 text-[11px] font-medium bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-text-secondary)] hover:border-[var(--sd-primary)] rounded-lg whitespace-nowrap shrink-0"
          >
            {formatExamScopeLabel(activeScopePref, activeWordbookStage ?? 'senior')} ▾
          </button>
        )}
      </div>

      {modeParam === 'comprehensive' && (
        <div className="flex items-center gap-2 text-[11px] text-[var(--sd-text-secondary)]">
          <span className="px-2 py-0.5 bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] rounded font-medium">
            综合模式
          </span>
          {currentItem?.isRetry && (
            <span className="px-2 py-0.5 bg-[var(--sd-accent-seal)]/15 text-[var(--sd-accent-seal)] rounded font-medium">
              本轮再练一次
            </span>
          )}
        </div>
      )}

      {modeParam === 'mistakes' && (
        <span className="inline-block px-2.5 py-0.5 text-xs font-semibold bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-full">
          错题重练
        </span>
      )}

      {modeParam === 'bookmarks' && (
        <span className="inline-block px-2.5 py-0.5 text-xs font-semibold bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded-full">
          生词收藏专练
        </span>
      )}

      {autoSwitchedToGrammar && modeParam === 'grammar_drill' && (
        <span className="inline-block px-2.5 py-0.5 text-[11px] font-medium bg-[var(--sd-info-bg)] text-[var(--sd-info)] rounded-full">
          已自动切换至虚词与语法专项库
        </span>
      )}

      {retryToast && (
        <div className="text-[11px] text-[var(--sd-accent-seal)] font-medium">
          已安排明天复习，本轮末尾会再练一次加深印象
        </div>
      )}

      {activeTopTab === 'vocab' &&
        modeParam !== 'mistakes' &&
        modeParam !== 'bookmarks' &&
        modeParam !== 'comprehensive' && (
          <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5">
            {(
              [
                { key: 'mixed', label: '智能混合' },
                { key: 'context_choice', label: '语境选义' },
                { key: 'same_char_compare', label: '同字辨析' },
                { key: 'grammar_drill', label: '虚词与句式' },
              ] as const
            ).map((sub) => {
              const active = modeParam === sub.key;
              return (
                <button
                  key={sub.key}
                  type="button"
                  onClick={() => switchVocabSubFilter(sub.key)}
                  className={`px-2.5 py-0.5 text-[11px] rounded-full border shrink-0 transition-all ${
                    active
                      ? 'bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] border-[var(--sd-secondary)]/40 font-semibold'
                      : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                  }`}
                >
                  {sub.label}
                </button>
              );
            })}
          </div>
        )}
    </div>
  );

  const formatTimer = (sec: number) => {
    const m = Math.floor(sec / 60)
      .toString()
      .padStart(2, '0');
    const s = (sec % 60).toString().padStart(2, '0');
    return `${m}:${s}`;
  };

  if (isUnknownMode) {
    return (
      <AppShell hideBottomNav viewportLocked>
        <div className="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-4">
          <div className="w-16 h-16 flex items-center justify-center bg-[var(--sd-warning-bg)] text-[var(--sd-warning)] rounded-full">
            <HelpCircle className="w-8 h-8" />
          </div>
          <h2 className="text-xl font-bold font-reading">未找到指定的练习模式</h2>
          <p className="text-sm text-[var(--sd-text-secondary)] max-w-sm">
            链接参数「{rawModeParam}」无效。你可以返回练习首页，或直接进入生词收藏专练。
          </p>
          <div className="flex flex-wrap justify-center gap-3 pt-2">
            <button
              type="button"
              onClick={() => navigate('/')}
              className="min-h-[44px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl"
            >
              返回练习首页
            </button>
            <button
              type="button"
              onClick={() => navigate('/study?mode=bookmarks')}
              className="min-h-[44px] px-5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-sm font-medium rounded-xl"
            >
              生词收藏专练
            </button>
          </div>
        </div>
      </AppShell>
    );
  }

  if (isTransitioning || (currentItem && !question && !buildQuestionError)) {
    return (
      <AppShell hideBottomNav viewportLocked>
        <div className="flex-1 flex flex-col items-center justify-center p-8 space-y-3">
          <div className="w-full max-w-[540px] space-y-3 animate-pulse">
            <div className="h-6 bg-[var(--sd-surface-variant)] rounded w-1/3 mx-auto" />
            <div className="h-36 bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-xl" />
            <div className="h-12 bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-xl" />
            <div className="h-12 bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-xl" />
          </div>
          <span className="text-xs text-[var(--sd-text-muted)]">正在准备今日练习内容…</span>
        </div>
      </AppShell>
    );
  }

  if (loadError || buildQuestionError) {
    return (
      <AppShell hideBottomNav viewportLocked>
        <header className="shrink-0 px-4 pt-3 pb-2 flex items-center justify-between gap-3">
          <button
            type="button"
            onClick={() => navigate('/')}
            aria-label="返回"
            className="w-10 h-10 flex items-center justify-center text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <span className="text-sm font-semibold">练习</span>
          <div className="w-10" />
        </header>
        {renderTopModeBar()}
        <div className="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-4">
          <div className="w-16 h-16 flex items-center justify-center bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-full">
            <XCircle className="w-8 h-8" />
          </div>
          <h2 className="text-xl font-bold font-reading">题目加载异常</h2>
          <p className="text-sm text-[var(--sd-text-secondary)] max-w-sm">
            {loadError ?? buildQuestionError}
          </p>
          <div className="flex gap-3">
            <button
              type="button"
              onClick={() => {
                writePersistedStudySession(null);
                setReloadNonce((n) => n + 1);
              }}
              className="min-h-[44px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl"
            >
              重新加载
            </button>
            <button
              type="button"
              onClick={() => navigate('/')}
              className="min-h-[44px] px-5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-sm font-medium rounded-xl"
            >
              返回首页
            </button>
          </div>
        </div>
      </AppShell>
    );
  }

  if (!currentItem || !question) {
    const isV2Mode =
      modeParam === 'translation_drill' || modeParam === 'culture_drill';
    const isV1ExamMode =
      modeParam === 'punctuation_drill' || modeParam === 'dictation_drill';
    const isV2Missing = isV2Mode && !examPackInstalled;
    const isExamEmptyWithoutPack = isV1ExamMode && !examPackInstalled;
    const isScopedEmpty = (isV1ExamMode || isV2Mode) && examPackInstalled && examTotalAvailable === 0;
    const v2SizeBytes = (registry?.packs ?? []).find(
      (p) => p.pack_id === EXTRA_EXAM_V2_PACK_ID
    )?.total_size_bytes;
    const v2SizeLabel =
      typeof v2SizeBytes === 'number' && v2SizeBytes > 0
        ? `（约 ${Math.max(1, Math.round(v2SizeBytes / 1024))} KB）`
        : '';

    return (
      <AppShell hideBottomNav viewportLocked>
        <header className="shrink-0 px-4 pt-3 pb-2 flex items-center justify-between gap-3">
          <button
            type="button"
            onClick={() => navigate('/')}
            aria-label="返回"
            className="w-10 h-10 flex items-center justify-center text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <span className="text-sm font-semibold">练习</span>
          <div className="w-10" />
        </header>
        {renderTopModeBar()}
        <div className="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-4">
          <div
            className={`w-16 h-16 flex items-center justify-center rounded-full ${
              isScopedEmpty
                ? 'bg-[var(--sd-warning-bg)] text-[var(--sd-warning)]'
                : 'bg-[var(--sd-success-bg)] text-[var(--sd-success)]'
            }`}
          >
            {isScopedEmpty ? <HelpCircle className="w-8 h-8" /> : <CheckCircle2 className="w-8 h-8" />}
          </div>
          <h2 className="text-xl font-bold font-reading">
            {isV2Missing
              ? '翻译与文化常识扩展包尚未下载'
              : isExamEmptyWithoutPack
                ? '断句与默写题库尚未下载'
                : isScopedEmpty
                  ? '当前筛选范围内暂无题目'
                  : '本轮练习已完成'}
          </h2>
          {isV2Missing ? (
            <button
              type="button"
              disabled={reloadingExamPack}
              onClick={() => void handleInstallExamPackFallback(EXTRA_EXAM_V2_PACK_ID)}
              className="px-5 py-2.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl disabled:opacity-50"
            >
              {reloadingExamPack ? '正在下载…' : `一键下载扩展包${v2SizeLabel}`}
            </button>
          ) : null}
          {examInstallError && (
            <p className="text-xs text-[var(--sd-error)] bg-[var(--sd-error-bg)] border border-[var(--sd-error)]/30 px-3 py-2 rounded-lg max-w-sm">
              {examInstallError}
            </p>
          )}
          {isScopedEmpty ? (
            <div className="flex flex-wrap justify-center gap-2.5">
              <button
                type="button"
                onClick={() =>
                  void handleSaveScopePref({ stage: 'all', scope: 'all', genre: 'all' })
                }
                className="px-5 py-2.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl"
              >
                重置为全部范围
              </button>
              <button
                type="button"
                onClick={() => setScopePopoverOpen(true)}
                className="px-5 py-2.5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-sm font-medium rounded-xl"
              >
                调整筛选范围
              </button>
            </div>
          ) : null}
          <p className="text-sm text-[var(--sd-text-secondary)] max-w-sm">
            {isExamEmptyWithoutPack
              ? '断句与默写扩展包尚未下载，可点击下方下载或前往词书与离线包管理页查看。'
              : isScopedEmpty
                ? '当前所选学段、分册或体裁下没有匹配的练习题，可重置为「全部范围」继续练习。'
                : sessionDoneCount > 0
                  ? `本次共完成 ${sessionDoneCount} 题，复习安排已保存至本机。`
                  : modeParam === 'mistakes'
                    ? '太棒了！当前筛选范围内已没有未消除的活跃错题。'
                    : modeParam === 'bookmarks'
                      ? '当前收藏夹内暂无可出题复习的词条/义项，可先在课文精读或词典中收藏生词。'
                      : '当前词书/题库下暂无到期的待学或待复习项目。'}
          </p>
          <div className="flex flex-wrap justify-center gap-3 pt-2">
            {isExamEmptyWithoutPack && (
              <button
                type="button"
                disabled={reloadingExamPack}
                onClick={() => void handleInstallExamPackFallback()}
                className="min-h-[48px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold inline-flex items-center gap-1.5"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <RefreshCw className={`w-4 h-4 ${reloadingExamPack ? 'animate-spin' : ''}`} />
                刷新并导入专项包
              </button>
            )}
            <button
              type="button"
              onClick={() => navigate('/')}
              className="min-h-[48px] px-5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-sm font-semibold"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              返回今日看板
            </button>
            <Link
              to="/packs"
              className="min-h-[48px] px-5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-sm font-medium inline-flex items-center"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              词书与资源包
            </Link>
          </div>
        </div>
        <ExamScopePopover
          open={scopePopoverOpen}
          mode={activeTopTab === 'vocab' ? 'punctuation_drill' : activeTopTab}
          value={activeScopePref}
          activeWordbookStage={activeWordbookStage ?? 'senior'}
          onChange={(next) => void handleSaveScopePref(next)}
          onClose={() => setScopePopoverOpen(false)}
        />
      </AppShell>
    );
  }

  const progressPct = queue.length > 0 ? Math.round(((cursor + (hasSubmitted ? 1 : 0)) / queue.length) * 100) : 0;

  return (
    <AppShell hideBottomNav viewportLocked>
      {/* Top Progress Header */}
      <header className="shrink-0 px-4 pt-3 pb-2 flex items-center justify-between gap-3">
        <button
          type="button"
          onClick={() => navigate('/')}
          aria-label="返回"
          className="w-10 h-10 flex items-center justify-center text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)]"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          <ArrowLeft className="w-5 h-5" />
        </button>

        <div className="flex-1 flex flex-col items-center gap-1.5 min-w-0">
          <div className="flex items-center gap-2 text-xs text-[var(--sd-text-secondary)]">
            <span className="truncate font-medium">
              {modeParam === 'punctuation_drill'
                ? '文言断句专项'
                : modeParam === 'dictation_drill'
                  ? '名句情景默写'
                  : modeParam === 'translation_drill'
                    ? '句子翻译专项'
                    : modeParam === 'culture_drill'
                      ? '文化常识专项'
                      : modeParam === 'comprehensive'
                        ? '综合练习'
                        : modeParam === 'mistakes'
                          ? '错题重练'
                          : modeParam === 'bookmarks'
                            ? '收藏专练'
                            : wordbook?.title ?? '今日学习'}
            </span>
            {streakCount >= 2 && (
              <span
                className="px-1.5 py-0.5 text-[10px] font-bold bg-[var(--sd-success-bg)] text-[var(--sd-success)] shrink-0"
                style={{ borderRadius: 'var(--sd-radius-pill)' }}
              >
                连对 {streakCount}
              </span>
            )}
            <span className="tabular-nums font-semibold shrink-0">
              {cursor + 1} / {queue.length}
            </span>
          </div>
          <div className="w-full h-1.5 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
            <div
              className="h-full bg-[var(--sd-secondary)] rounded-full transition-all duration-300"
              style={{ width: `${progressPct}%` }}
            />
          </div>
        </div>

        <div className="flex items-center gap-1.5 shrink-0">
          <span className="font-mono-tabular text-xs text-[var(--sd-text-muted)]">
            {formatTimer(elapsedSecondsDisplay)}
          </span>
          <button
            type="button"
            onClick={() => void handleToggleBookmark()}
            aria-label="收藏疑难"
            className={`w-10 h-10 flex items-center justify-center ${
              bookmarked ? 'text-[var(--sd-accent-seal)]' : 'text-[var(--sd-text-secondary)]'
            }`}
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <Bookmark className="w-5 h-5" fill={bookmarked ? 'currentColor' : 'none'} />
          </button>
        </div>
      </header>

      {renderTopModeBar()}

      <main className="flex-1 min-h-0 overflow-y-auto px-4 py-3 max-w-[640px] w-full mx-auto flex flex-col gap-3">
        {/* TTS Visual Fallback Notice */}
        {ttsFallbackNotice && (
          <div
            className="px-3 py-2 text-xs bg-[var(--sd-info-bg)] text-[var(--sd-info)] border border-[var(--sd-info)]/25"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            当前设备未安装中文语音包，已展开重点注音。
          </div>
        )}

        {/* MODE 1: Context 4-Choice */}
        {question.mode === 'context_choice' && (
          <>
            <div className="flex items-center gap-2 flex-wrap">
              <span
                className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)]"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                语境四选一
              </span>
              {question.sentence.grammar_tags.map((tag) => (
                <span
                  key={tag}
                  className="px-2.5 py-1 text-xs bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)]"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  {getGrammarTagLabel(tag)}
                </span>
              ))}
              {!question.sentence.source.is_textbook && (
                <span
                  className="px-2 py-0.5 text-xs bg-[var(--sd-warning-bg)] text-[var(--sd-warning)]"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  课外迁移句
                </span>
              )}
            </div>

            <section
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 text-center space-y-3"
              style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
            >
              <p className="text-[22px] leading-[1.9] tracking-wide font-medium py-2">
                <RubySentence
                  text={question.sentence.text}
                  highlightSpan={question.sentence.target_span}
                  contextPinyin={question.sentence.context_pinyin}
                  showPinyin={showPinyin}
                />
              </p>

              <p className="text-xs text-[var(--sd-text-secondary)]">
                《{question.sentence.source.work}》
                {question.sentence.source.is_textbook ? ' · 统编教材' : ' · 课外拓展'}
              </p>

              <div className="h-px bg-[var(--sd-divider)]" />

              <div className="flex items-center justify-between gap-2">
                {hasPinyinData ? (
                  <button
                    type="button"
                    onClick={() => setShowPinyin((v) => !v)}
                    className={`px-3 py-1.5 text-xs font-medium border transition-all ${
                      showPinyin
                        ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/30'
                        : 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                    }`}
                    style={{ borderRadius: 'var(--sd-radius-sm)' }}
                  >
                    {showPinyin ? '隐藏注音' : '显示注音'}
                  </button>
                ) : (
                  <span />
                )}

                <button
                  type="button"
                  onClick={() => setUsedHint(true)}
                  disabled={hasSubmitted || usedHint}
                  className="inline-flex items-center gap-1 px-3 py-1.5 text-xs font-medium bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border border-[var(--sd-border)] disabled:opacity-50"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  <HelpCircle className="w-3.5 h-3.5" />
                  {usedHint ? '已看线索' : '字源线索'}
                </button>

                <button
                  type="button"
                  onClick={() =>
                    handlePlayTts(
                      question.sentence.text,
                      question.sentence.tts_text,
                      question.sentence.audio_key
                    )
                  }
                  className={`inline-flex items-center gap-1 px-3 py-1.5 text-xs font-medium border transition-all ${
                    isSpeaking
                      ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]'
                      : 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                  }`}
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  <Volume2 className="w-3.5 h-3.5" />
                  {(settings?.ttsRate ?? 0.88).toFixed(2)}x 朗读
                </button>
              </div>

              {usedHint && !hasSubmitted && (
                <div
                  className="text-left text-xs p-3 bg-[var(--sd-warning-bg)] text-[var(--sd-warning)] border border-[var(--sd-warning)]/25"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  字源线索：{buildContextChoiceNonSpoilerHint(question)}
                </div>
              )}
            </section>

            <h2 className="text-sm font-semibold text-[var(--sd-text-secondary)] flex items-center justify-between gap-2">
              <span>
                请选择加点词「<span className="text-[var(--sd-highlight-target)]">{question.entry.char}</span>」在句中的含义
              </span>
              <span className="hidden lg:inline text-[11px] font-normal text-[var(--sd-text-muted)]">
                快捷键 1–4 / A–D · H 线索 · P 注音 · R 朗读
              </span>
            </h2>

            <div className="flex flex-col gap-2">
              {question.choices.map((c) => {
                const picked = selectedChoice === c.id;
                const isUnselectedDistractor = hasSubmitted && !c.isCorrect && !picked;
                let cardStyle =
                  'bg-[var(--sd-surface)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]';
                if (hasSubmitted) {
                  if (c.isCorrect) {
                    cardStyle = 'bg-[var(--sd-success-bg)] border-[var(--sd-success)]';
                  } else if (picked && !c.isCorrect) {
                    cardStyle = 'bg-[var(--sd-error-bg)] border-[var(--sd-error)]';
                  } else if (isUnselectedDistractor) {
                    cardStyle =
                      'bg-[var(--sd-surface-variant)]/40 border-[var(--sd-border)] text-[var(--sd-text-muted)] opacity-65';
                  }
                } else if (picked) {
                  cardStyle = 'bg-[var(--sd-primary-container)] border-[var(--sd-primary)]';
                }

                return (
                  <button
                    key={c.id}
                    type="button"
                    disabled={hasSubmitted}
                    onClick={() => {
                      if (selectedChoice && selectedChoice !== c.id) {
                        setHesitatedOrChanged(true);
                      }
                      finalizeSelection(c.id, c.isCorrect);
                    }}
                    className={`w-full min-h-[50px] px-4 py-2.5 border flex items-center gap-3 text-left transition-all ${cardStyle}`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <span className="w-7 h-7 rounded-full border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-xs font-semibold flex items-center justify-center shrink-0">
                      {c.id}
                    </span>
                    <span className="text-[15px] font-medium flex-1">{c.gloss}</span>
                    {hasSubmitted && c.isCorrect && (
                      <CheckCircle2 className="w-5 h-5 text-[var(--sd-success)] shrink-0" />
                    )}
                    {hasSubmitted && picked && !c.isCorrect && (
                      <XCircle className="w-5 h-5 text-[var(--sd-error)] shrink-0" />
                    )}
                  </button>
                );
              })}
            </div>

            {hasSubmitted && (
              <section
                className={`border p-3.5 space-y-1.5 ${
                  isCorrect
                    ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)]'
                    : 'bg-[var(--sd-error-bg)]/55 border-[var(--sd-error)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-md)' }}
                aria-label="作答解析"
              >
                <div className="flex items-center justify-between gap-2">
                  <span
                    className={`text-xs font-bold ${
                      isCorrect ? 'text-[var(--sd-success)]' : 'text-[var(--sd-error)]'
                    }`}
                  >
                    {isCorrect ? '✓ 回答正确' : '✗ 再记一次'}
                  </span>
                  <Link
                    to={`/lexicon/${question.entry.entry_id}?sense=${question.sense.sense_id}`}
                    className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-semibold bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-primary)] rounded"
                  >
                    <GitFork className="w-3.5 h-3.5" />
                    字源详情
                  </Link>
                </div>
                {(() => {
                  const tr = formatTranslationDisplay(question.sentence.translation);
                  return (
                    <p className="text-sm text-[var(--sd-text-primary)] leading-relaxed">
                      <span className="font-semibold">{tr.label}：</span>
                      {tr.displayText}
                    </p>
                  );
                })()}
                <p className="text-xs text-[var(--sd-text-secondary)]">
                  {question.entry.char}（{question.sense.pinyin} · {question.sense.pos} · 繁：{question.sense.trad_form}）：{question.sense.gloss}
                </p>
                {question.sense.mnemonic_tip && (
                  <p className="text-xs text-[var(--sd-text-secondary)] bg-[var(--sd-surface)]/80 px-2.5 py-1.5 rounded">
                    记忆线索：{question.sense.mnemonic_tip}
                  </p>
                )}
              </section>
            )}
          </>
        )}

        {/* MODE 2: Same-Char Different-Sentence Comparison */}
        {question.mode === 'same_char_compare' && question.variant === 'exam_4choice' && (
          <>
            <div className="flex items-center gap-2">
              <span
                className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-primary-container)] text-[var(--sd-primary)]"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                同字辨析 · 课内外对照题
              </span>
              <span className="text-xs text-[var(--sd-text-muted)]">课内教材 × 课外迁移</span>
            </div>

            <section
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-2"
              style={{ borderRadius: 'var(--sd-radius-lg)' }}
            >
              <p className="text-sm font-medium text-[var(--sd-text-secondary)]">
                下列各句中，加点词「<span className="text-[var(--sd-highlight-target)] font-semibold">{question.entry.char}</span>」的意义和用法与例句相同的一项是：
              </p>
              <div className="p-3 bg-[var(--sd-surface-variant)]/55 border border-[var(--sd-border)] rounded-lg">
                <p className="text-lg font-medium leading-relaxed">
                  <RubySentence
                    text={question.stemSentence.text}
                    highlightSpan={question.stemSentence.target_span}
                    contextPinyin={question.stemSentence.context_pinyin}
                    showPinyin={showPinyin}
                  />
                </p>
                <div className="flex items-center justify-between mt-1.5 text-xs text-[var(--sd-text-muted)]">
                  <span>
                    《{question.stemSentence.source.work}》 ·{' '}
                    {question.stemSentence.source.is_textbook ? '课内例句' : '课外拓展'}
                  </span>
                  <button
                    type="button"
                    onClick={() =>
                      handlePlayTts(
                        question.stemSentence.text,
                        question.stemSentence.tts_text,
                        question.stemSentence.audio_key
                      )
                    }
                    className="inline-flex items-center gap-1 text-[var(--sd-primary)]"
                  >
                    <Volume2 className="w-3.5 h-3.5" />
                    朗读例句
                  </button>
                </div>
              </div>
            </section>

            <div className="flex flex-col gap-2">
              {question.choices.map((c) => {
                const picked = selectedChoice === c.id;
                const keepFull = !hasSubmitted || c.isCorrect || picked;
                if (!keepFull) {
                  return (
                    <div
                      key={c.id}
                      className="px-3 py-1.5 text-[11px] text-[var(--sd-text-muted)] bg-[var(--sd-surface-variant)]/60 truncate"
                      style={{ borderRadius: 'var(--sd-radius-sm)' }}
                    >
                      {c.id} · 《{c.sentence.source.work}》 → {c.sense.gloss}
                    </div>
                  );
                }

                let cardStyle = 'bg-[var(--sd-surface)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]';
                if (hasSubmitted) {
                  if (c.isCorrect) cardStyle = 'bg-[var(--sd-success-bg)] border-[var(--sd-success)]';
                  else if (picked) cardStyle = 'bg-[var(--sd-error-bg)] border-[var(--sd-error)]';
                } else if (picked) {
                  cardStyle = 'bg-[var(--sd-primary-container)] border-[var(--sd-primary)]';
                }

                return (
                  <button
                    key={c.id}
                    type="button"
                    disabled={hasSubmitted}
                    onClick={() => finalizeSelection(c.id, c.isCorrect)}
                    className={`w-full min-h-[50px] p-3 border text-left transition-all ${cardStyle}`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <div className="flex items-start gap-3">
                      <span className="w-7 h-7 rounded-md bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] text-xs font-semibold flex items-center justify-center shrink-0 mt-0.5">
                        {c.id}
                      </span>
                      <div className="flex-1 min-w-0 space-y-1">
                        <p className="text-base leading-relaxed">
                          <RubySentence
                            text={c.sentence.text}
                            highlightSpan={c.sentence.target_span}
                            contextPinyin={c.sentence.context_pinyin}
                            showPinyin={showPinyin}
                          />
                        </p>
                        <div className="flex items-center gap-2 text-xs text-[var(--sd-text-muted)] flex-wrap">
                          <span>《{c.sentence.source.work}》</span>
                          <span className="px-1.5 py-0.5 rounded bg-[var(--sd-surface-variant)]">
                            {c.sentence.source.is_textbook ? '课内' : '课外'}
                          </span>
                          {hasSubmitted && (
                            <span className="font-semibold text-[var(--sd-primary)]">
                              [{c.sense.pos}] {c.sense.gloss}
                            </span>
                          )}
                        </div>
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>

            {hasSubmitted && (
              <section
                className={`border p-3.5 space-y-1.5 ${
                  isCorrect
                    ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)]'
                    : 'bg-[var(--sd-error-bg)]/55 border-[var(--sd-error)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-md)' }}
                aria-label="作答解析"
              >
                <div className="flex items-center justify-between gap-2">
                  <span
                    className={`text-xs font-bold ${
                      isCorrect ? 'text-[var(--sd-success)]' : 'text-[var(--sd-error)]'
                    }`}
                  >
                    {isCorrect ? '✓ 回答正确' : '✗ 再记一次'}
                  </span>
                  <Link
                    to={`/lexicon/${question.entry.entry_id}?sense=${question.targetSense.sense_id}`}
                    className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-semibold bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-primary)] rounded"
                  >
                    <GitFork className="w-3.5 h-3.5" />
                    字源详情
                  </Link>
                </div>
                {(() => {
                  const tr = formatTranslationDisplay(question.stemSentence.translation);
                  return (
                    <p className="text-sm text-[var(--sd-text-primary)]">
                      <span className="font-semibold">例句{tr.label}：</span>
                      {tr.displayText}
                    </p>
                  );
                })()}
                <p className="text-xs text-[var(--sd-text-secondary)]">
                  目标义项：[{question.targetSense.pos}] {question.targetSense.gloss}
                </p>
              </section>
            )}
          </>
        )}

        {question.mode === 'same_char_compare' && question.variant === 'binary' && (
          <>
            <div className="flex items-center gap-2">
              <span
                className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-primary-container)] text-[var(--sd-primary)]"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                同字异句辨析 · 两句对照
              </span>
            </div>

            <p className="text-sm font-semibold text-[var(--sd-text-secondary)]">
              判断下列两句中加点词「<span className="text-[var(--sd-highlight-target)]">{question.entry.char}</span>」的意义和用法是否相同：
            </p>

            <section
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
              style={{ borderRadius: 'var(--sd-radius-lg)' }}
            >
              <div className="space-y-1">
                <p className="text-lg leading-relaxed">
                  ①{' '}
                  <RubySentence
                    text={question.sentenceA.text}
                    highlightSpan={question.sentenceA.target_span}
                    contextPinyin={question.sentenceA.context_pinyin}
                    showPinyin={showPinyin}
                  />
                </p>
                <div className="text-xs text-[var(--sd-text-muted)] flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span>《{question.sentenceA.source.work}》</span>
                    <span className="px-1.5 py-0.5 rounded bg-[var(--sd-surface-variant)]">
                      {question.sentenceA.source.is_textbook ? '课内' : '课外'}
                    </span>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      handlePlayTts(
                        question.sentenceA.text,
                        question.sentenceA.tts_text,
                        question.sentenceA.audio_key
                      )
                    }
                    className="inline-flex items-center gap-1 text-[var(--sd-primary)]"
                  >
                    <Volume2 className="w-3.5 h-3.5" />
                    朗读句①
                  </button>
                </div>
                {hasSubmitted && (() => {
                  const tr = formatTranslationDisplay(question.sentenceA.translation);
                  return (
                    <p className="text-xs text-[var(--sd-primary)] font-medium">
                      释义：{question.senseA.gloss}（{tr.displayText}）
                    </p>
                  );
                })()}
              </div>

              <div className="h-px bg-[var(--sd-divider)]" />

              <div className="space-y-1">
                <p className="text-lg leading-relaxed">
                  ②{' '}
                  <RubySentence
                    text={question.sentenceB.text}
                    highlightSpan={question.sentenceB.target_span}
                    contextPinyin={question.sentenceB.context_pinyin}
                    showPinyin={showPinyin}
                  />
                </p>
                <div className="text-xs text-[var(--sd-text-muted)] flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span>《{question.sentenceB.source.work}》</span>
                    <span className="px-1.5 py-0.5 rounded bg-[var(--sd-surface-variant)]">
                      {question.sentenceB.source.is_textbook ? '课内' : '课外'}
                    </span>
                  </div>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      disabled={!hasPinyinData}
                      onClick={() => setShowPinyin((v) => !v)}
                      className="text-[var(--sd-text-secondary)] hover:text-[var(--sd-primary)] disabled:opacity-45"
                    >
                      {!hasPinyinData ? '无注音' : showPinyin ? '隐藏注音' : '显示注音'}
                    </button>
                    <button
                      type="button"
                      onClick={() =>
                        handlePlayTts(
                          question.sentenceB.text,
                          question.sentenceB.tts_text,
                          question.sentenceB.audio_key
                        )
                      }
                      className="inline-flex items-center gap-1 text-[var(--sd-primary)]"
                    >
                      <Volume2 className="w-3.5 h-3.5" />
                      朗读句②
                    </button>
                    {hasSubmitted && (
                      <Link
                        to={`/lexicon/${question.entry.entry_id}?sense=${question.targetSense.sense_id}`}
                        className="inline-flex items-center gap-1 text-[var(--sd-primary)] font-medium"
                      >
                        <GitFork className="w-3.5 h-3.5" />
                        字源
                      </Link>
                    )}
                  </div>
                </div>
                {hasSubmitted && (() => {
                  const tr = formatTranslationDisplay(question.sentenceB.translation);
                  return (
                    <p className="text-xs text-[var(--sd-primary)] font-medium">
                      释义：{question.senseB.gloss}（{tr.displayText}）
                    </p>
                  );
                })()}
              </div>
            </section>

            <div className="grid grid-cols-2 gap-3">
              {[
                { id: 'SAME', label: '意义和用法相同', value: true },
                { id: 'DIFF', label: '意义和用法不同', value: false },
              ].map((opt) => {
                const picked = selectedChoice === opt.id;
                const optionIsCorrect = opt.value === question.expectSame;
                let style = 'bg-[var(--sd-surface)] border-[var(--sd-border)]';
                if (hasSubmitted) {
                  if (optionIsCorrect) style = 'bg-[var(--sd-success-bg)] border-[var(--sd-success)]';
                  else if (picked) style = 'bg-[var(--sd-error-bg)] border-[var(--sd-error)]';
                }
                return (
                  <button
                    key={opt.id}
                    type="button"
                    disabled={hasSubmitted}
                    onClick={() => finalizeSelection(opt.id, optionIsCorrect)}
                    className={`min-h-[54px] px-4 py-3 border font-semibold text-sm transition-all ${style}`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    {opt.label}
                  </button>
                );
              })}
            </div>
          </>
        )}

        {/* MODE 3: Grammar Drills */}
        {question.mode === 'grammar_drill' && (
          <>
            <div className="flex items-center gap-2 flex-wrap">
              <span
                className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)]"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                {getGrammarTagLabel(question.drill.drill_type)}
              </span>
              <span className="text-xs text-[var(--sd-text-muted)]">
                《{question.drill.source_work}》
              </span>
            </div>

            <section
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 text-center space-y-3"
              style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
            >
              <p className="text-[22px] leading-[1.85] font-medium py-2">
                <RubySentence
                  text={question.drill.prompt_sentence}
                  highlightSpan={question.drill.highlight_span}
                  contextPinyin={question.drill.context_pinyin}
                  showPinyin={showPinyin}
                />
              </p>

              <div className="flex items-center justify-between pt-2 border-t border-[var(--sd-divider)]">
                {hasPinyinData ? (
                  <button
                    type="button"
                    onClick={() => setShowPinyin((v) => !v)}
                    className="px-3 py-1.5 text-xs bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded"
                  >
                    {showPinyin ? '隐藏注音' : '显示注音'}
                  </button>
                ) : (
                  <span />
                )}
                <button
                  type="button"
                  onClick={() =>
                    handlePlayTts(
                      question.drill.prompt_sentence,
                      question.drill.tts_text,
                      question.drill.audio_key
                    )
                  }
                  className="inline-flex items-center gap-1 px-3 py-1.5 text-xs bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded"
                >
                  <Volume2 className="w-3.5 h-3.5" />
                  {(settings?.ttsRate ?? 0.88).toFixed(2)}x 朗读
                </button>
              </div>
            </section>

            <h2 className="text-sm font-semibold text-[var(--sd-text-secondary)]">
              {question.drill.question}
            </h2>

            <div className="flex flex-col gap-2">
              {question.choices.map((c) => {
                const picked = selectedChoice === c.id;
                const isUnselectedDistractor = hasSubmitted && !c.isCorrect && !picked;
                let style = 'bg-[var(--sd-surface)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]';
                if (hasSubmitted) {
                  if (c.isCorrect) style = 'bg-[var(--sd-success-bg)] border-[var(--sd-success)]';
                  else if (picked) style = 'bg-[var(--sd-error-bg)] border-[var(--sd-error)]';
                  else if (isUnselectedDistractor) {
                    style =
                      'bg-[var(--sd-surface-variant)]/40 border-[var(--sd-border)] text-[var(--sd-text-muted)] opacity-65';
                  }
                }
                return (
                  <button
                    key={c.id}
                    type="button"
                    disabled={hasSubmitted}
                    onClick={() => finalizeSelection(c.id, c.isCorrect)}
                    className={`w-full min-h-[50px] px-4 py-2.5 border flex items-center gap-3 text-left transition-all ${style}`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <span className="w-7 h-7 rounded-full border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-xs font-semibold flex items-center justify-center shrink-0">
                      {c.id}
                    </span>
                    <span className="text-[15px] font-medium flex-1">{c.text}</span>
                    {hasSubmitted && c.isCorrect && (
                      <CheckCircle2 className="w-5 h-5 text-[var(--sd-success)] shrink-0" />
                    )}
                    {hasSubmitted && picked && !c.isCorrect && (
                      <XCircle className="w-5 h-5 text-[var(--sd-error)] shrink-0" />
                    )}
                  </button>
                );
              })}
            </div>

            {hasSubmitted && (
              <section
                className={`border p-3.5 space-y-1.5 ${
                  isCorrect
                    ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)]'
                    : 'bg-[var(--sd-error-bg)]/55 border-[var(--sd-error)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-md)' }}
                aria-label="作答解析"
              >
                <div className="flex items-center justify-between gap-2">
                  <span
                    className={`text-xs font-bold ${
                      isCorrect ? 'text-[var(--sd-success)]' : 'text-[var(--sd-error)]'
                    }`}
                  >
                    {isCorrect ? '✓ 回答正确' : '✗ 再记一次'} · 语法解析
                  </span>
                  {question.drill.entry_id && (
                    <Link
                      to={`/lexicon/${question.drill.entry_id}`}
                      className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-semibold bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-primary)] rounded"
                    >
                      <GitFork className="w-3.5 h-3.5" />
                      字源详情
                    </Link>
                  )}
                </div>
                <p className="text-sm leading-relaxed text-[var(--sd-text-primary)]">
                  {question.drill.explanation}
                </p>
              </section>
            )}
          </>
        )}

        {/* MODE 4: Classical Punctuation */}
        {question.mode === 'punctuation_drill' && (
          <PunctuationDrillCard
            key={`${cursor}:${question.drill.drill_id}`}
            drill={question.drill}
            subMode={punctSubMode}
            onSubModeChange={setPunctSubMode}
            showPinyin={showPinyin}
            onTogglePinyin={() => setShowPinyin((v) => !v)}
            isSpeaking={isSpeaking}
            onPlayTts={handlePlayTts}
            hasSubmitted={hasSubmitted}
            getElapsedMs={getElapsedMs}
            onHintUsed={() => setUsedHint(true)}
            hideInternalSubmit
            submitRef={drillSubmitRef}
            hintRef={drillHintRef}
            onSubmitMetaChange={handleDrillSubmitMetaChange}
            onSubmitGrade={(res) => {
              setUsedHint(res.usedHint);
              setIsCorrect(res.isCorrect);
              setRecommendedRating(res.rating);
              setChosenRating(res.rating);
              setHasSubmitted(true);
              setStreakCount((prev) => (res.isCorrect ? prev + 1 : 0));
              triggerAutoCommit(res.rating, res.isCorrect, res.usedHint, getElapsedMs());
            }}
          />
        )}

        {/* MODE 5: Dual-Mode Contextual Dictation */}
        {question.mode === 'dictation_drill' && (
          <DictationDrillCard
            key={`${cursor}:${question.drill.drill_id}`}
            drill={question.drill}
            subMode={dictationSubMode}
            onSubModeChange={setDictationSubMode}
            showPinyin={showPinyin}
            onTogglePinyin={() => setShowPinyin((v) => !v)}
            isSpeaking={isSpeaking}
            onPlayTts={handlePlayTts}
            hasSubmitted={hasSubmitted}
            getElapsedMs={getElapsedMs}
            onHintUsed={() => setUsedHint(true)}
            hideInternalSubmit
            submitRef={drillSubmitRef}
            hintRef={drillHintRef}
            onSubmitMetaChange={handleDrillSubmitMetaChange}
            onSubmitGrade={(res) => {
              setUsedHint(res.usedHint);
              setIsCorrect(res.isCorrect);
              setRecommendedRating(res.rating);
              setChosenRating(res.rating);
              setHasSubmitted(true);
              setStreakCount((prev) => (res.isCorrect ? prev + 1 : 0));
              triggerAutoCommit(res.rating, res.isCorrect, res.usedHint, getElapsedMs());
            }}
          />
        )}
        {/* MODE 6: Scoring-Point Sentence Translation */}
        {question.mode === 'translation_drill' && (
          <TranslationDrillCard
            key={`${cursor}:${question.drill.drill_id}`}
            drill={question.drill}
            subMode={transSubMode}
            onSubModeChange={setTransSubMode}
            showPinyin={showPinyin}
            onTogglePinyin={() => setShowPinyin((v) => !v)}
            onSpeak={triggerCurrentTts}
            ttsUnavailable={ttsFallbackNotice}
            bookmarked={bookmarked}
            onToggleBookmark={() => void handleToggleBookmark()}
            hideBookmarkButton
            hasSubmitted={hasSubmitted}
            getElapsedMs={getElapsedMs}
            hideInternalSubmit
            submitRef={drillSubmitRef}
            hintRef={drillHintRef}
            onSubmitMetaChange={handleTranslationSubmitMetaChange}
            onSubmit={(res) => {
              setUsedHint(res.usedHint);
              setIsCorrect(res.isCorrect);
              setRecommendedRating(res.rating);
              setChosenRating(res.rating);
              setHasSubmitted(true);
              setStreakCount((prev) => (res.isCorrect ? prev + 1 : 0));
              triggerAutoCommit(res.rating, res.isCorrect, res.usedHint, res.elapsedMs);
            }}
          />
        )}

        {/* MODE 7: Ancient Cultural Knowledge */}
        {question.mode === 'culture_drill' && (
          <CultureDrillCard
            key={`${cursor}:${question.drill.drill_id}`}
            drill={question.drill}
            showPinyin={showPinyin}
            onTogglePinyin={() => setShowPinyin((v) => !v)}
            onSpeak={triggerCurrentTts}
            ttsUnavailable={ttsFallbackNotice}
            bookmarked={bookmarked}
            onToggleBookmark={() => void handleToggleBookmark()}
            hideBookmarkButton
            hasSubmitted={hasSubmitted}
            getElapsedMs={getElapsedMs}
            hintRef={drillHintRef}
            chooseRef={drillCultureChooseRef}
            onSubmit={(res) => {
              setUsedHint(res.usedHint);
              setIsCorrect(res.isCorrect);
              setRecommendedRating(res.rating);
              setChosenRating(res.rating);
              setHasSubmitted(true);
              setStreakCount((prev) => (res.isCorrect ? prev + 1 : 0));
              triggerAutoCommit(res.rating, res.isCorrect, res.usedHint, res.elapsedMs);
            }}
          />
        )}
      </main>

      {/* Non-occluding Flex Footer: merged submit / quick-easy OR clean Advance */}
      <footer className="shrink-0 bg-[var(--sd-surface)]/95 backdrop-blur-sm border-t border-[var(--sd-border)]">
        <div className="max-w-[640px] mx-auto px-4 pt-2 pb-[max(0.625rem,env(safe-area-inset-bottom))]">
          {!hasSubmitted ? (
            question.mode === 'punctuation_drill' ||
            question.mode === 'dictation_drill' ||
            question.mode === 'translation_drill' ? (
              <div className="flex items-center gap-3">
                <span className="hidden sm:inline text-xs text-[var(--sd-text-muted)] truncate max-w-[180px]">
                  《{question.drill.source.work}》
                </span>
                <button
                  type="button"
                  disabled={!drillSubmitMeta.canSubmit}
                  onClick={() => drillSubmitRef.current?.()}
                  className="flex-1 min-h-[46px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl hover:opacity-95 disabled:bg-[var(--sd-surface-variant)] disabled:text-[var(--sd-text-muted)] disabled:border disabled:border-[var(--sd-border)] disabled:cursor-not-allowed transition-all"
                >
                  {drillSubmitMeta.label}
                </button>
              </div>
            ) : question.mode === 'culture_drill' ? (
              <div className="text-xs text-[var(--sd-text-muted)] text-center py-1">
                选择一项后立即显示解析
              </div>
            ) : (
              <div className="flex items-center gap-3">
                {question.mode === 'context_choice' || question.mode === 'same_char_compare' ? (
                  <Link
                    to={`/lexicon/${question.entry.entry_id}${
                      question.mode === 'context_choice'
                        ? `?sense=${question.sense.sense_id}`
                        : `?sense=${question.targetSense.sense_id}`
                    }`}
                    className="flex-1 min-h-[44px] px-3 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-primary)] text-sm font-medium inline-flex items-center justify-center gap-1.5"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <GitFork className="w-4 h-4" />
                    查看字源图谱
                  </Link>
                ) : question.drill.entry_id ? (
                  <Link
                    to={`/lexicon/${question.drill.entry_id}`}
                    className="flex-1 min-h-[44px] px-3 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-primary)] text-sm font-medium inline-flex items-center justify-center gap-1.5"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <GitFork className="w-4 h-4" />
                    查看关联字源
                  </Link>
                ) : (
                  <div className="flex-1 text-xs text-[var(--sd-text-muted)] truncate">
                    专项题 · 《{question.drill.source_work}》
                  </div>
                )}

                {modeParam !== 'mistakes' && (
                  <button
                    type="button"
                    onClick={() => void handleQuickEasy()}
                    className="min-h-[44px] px-4 border border-[var(--sd-accent-seal)]/40 bg-[var(--sd-primary-container)] text-[var(--sd-accent-seal)] text-sm font-semibold hover:opacity-90 shrink-0"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    太简单 · 斩
                  </button>
                )}
              </div>
            )
          ) : (
            <div className="flex flex-col sm:flex-row sm:items-center gap-1.5 sm:gap-2">
              {showFsrsRatingBar && (
                <div className="flex-1 grid grid-cols-4 gap-1 p-0.5 bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded-lg">
                  {([1, 2, 3, 4] as NumericRating[]).map((r) => {
                    const p = ratingPreviews[r];
                    const active = chosenRating === r;
                    const isRecommended = recommendedRating === r;
                    return (
                      <button
                        key={r}
                        type="button"
                        onClick={() => setChosenRating(r)}
                        className={`min-h-[44px] py-1 px-0.5 text-center rounded-md border transition-all ${
                          active
                            ? 'bg-[var(--sd-surface-elevated)] text-[var(--sd-primary)] border-[var(--sd-border)] font-bold shadow-xs'
                            : 'border-transparent text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)]'
                        }`}
                      >
                        <div className="text-[11px] leading-tight whitespace-nowrap">
                          {p.label}
                          {isRecommended ? '·荐' : ''}
                        </div>
                        <div className="text-[10px] tabular-nums text-[var(--sd-text-muted)] leading-tight whitespace-nowrap">
                          {p.intervalLabel}
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}

              <button
                type="button"
                onClick={() => void handleAdvanceNext()}
                className={`${showFsrsRatingBar ? 'w-full sm:w-auto' : 'w-full'} shrink-0 min-h-[44px] px-4 sm:px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl hover:opacity-95 whitespace-nowrap`}
              >
                下一题<span className="hidden sm:inline text-xs font-normal opacity-90 ml-1">(Enter / Space)</span>
              </button>
            </div>
          )}
        </div>
      </footer>
      <ExamScopePopover
        open={scopePopoverOpen}
        mode={activeTopTab === 'vocab' ? 'punctuation_drill' : activeTopTab}
        value={activeScopePref}
        activeWordbookStage={activeWordbookStage ?? 'senior'}
        onChange={(next) => void handleSaveScopePref(next)}
        onClose={() => setScopePopoverOpen(false)}
      />
    </AppShell>
  );
}
