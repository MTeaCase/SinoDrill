import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowLeft,
  Bookmark,
  CheckCircle2,
  GitFork,
  HelpCircle,
  Volume2,
  XCircle,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { RubySentence } from '@/components/RubySentence';
import {
  mapResponseToRating,
  previewAllRatings,
  type NumericRating,
} from '@/core/fsrs';
import { speakClassicalText, stopSpeaking } from '@/core/tts';
import type { BuiltQuestion, QueuedStudyItem } from '@/core/quizEngine';
import {
  buildQuestionForQueuedItem,
  commitReview,
  loadSessionQueue,
  toggleBookmark,
} from '@/db/queries';
import { db } from '@/db/schema';
import type { ExerciseMode, Wordbook } from '@/types/contracts';

const GRAMMAR_TAG_LABELS: Record<string, string> = {
  tongjia: '通假字',
  gujin_yiyi: '古今异义',
  pianyi_fuci: '偏义复词',
  cilei_huoyong: '词类活用',
  ming_zuo_dong: '名作动',
  ming_zuo_zhuang: '名作状',
  xing_zuo_dong: '形作动',
  xing_zuo_ming: '形作名',
  dong_zuo_ming: '动作名',
  shidong: '使动用法',
  yidong: '意动用法',
  weidong: '为动用法',
  panduanju: '判断句',
  beidongju: '被动句',
  shenglueju: '省略句',
  daozhuangju: '倒装句',
  binyu_qianzhi: '宾语前置',
  dingyu_houzhi: '定语后置',
  zhuangyu_houzhi: '状语后置',
  zhuwei_daozhuang: '主谓倒装',
  guding_jushi: '固定句式',
  xuci_usage: '虚词用法',
  special_syntax: '特殊句式',
};

export function StudyPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const modeParam = (searchParams.get('mode') as 'mixed' | ExerciseMode | null) ?? 'mixed';
  const wbParam = searchParams.get('wordbook') ?? undefined;

  const settings = useLiveQuery(() => db.settings.get('user'), []);

  const [wordbook, setWordbook] = useState<Wordbook | null>(null);
  const [queue, setQueue] = useState<QueuedStudyItem[]>([]);
  const [cursor, setCursor] = useState(0);
  const [question, setQuestion] = useState<BuiltQuestion | null>(null);
  const [loading, setLoading] = useState(true);
  const [sessionDoneCount, setSessionDoneCount] = useState(0);

  // Per-question state
  const [showPinyin, setShowPinyin] = useState(true);
  const [usedHint, setUsedHint] = useState(false);
  const [selectedChoice, setSelectedChoice] = useState<string | null>(null);
  const [hasSubmitted, setHasSubmitted] = useState(false);
  const [isCorrect, setIsCorrect] = useState(false);
  const [hesitatedOrChanged, setHesitatedOrChanged] = useState(false);
  const [chosenRating, setChosenRating] = useState<NumericRating>(3);
  const [ttsFallbackNotice, setTtsFallbackNotice] = useState(false);
  const [isSpeaking, setIsSpeaking] = useState(false);
  const [bookmarked, setBookmarked] = useState(false);

  // Elapsed timer paused when document hidden
  const activeElapsedMsRef = useRef(0);
  const lastVisibleStartRef = useRef<number | null>(null);
  const [elapsedSecondsDisplay, setElapsedSecondsDisplay] = useState(0);

  const currentItem = queue[cursor] ?? null;

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    loadSessionQueue({ wordbookId: wbParam, modeFilter: modeParam })
      .then(({ wordbook: wb, stats }) => {
        if (cancelled) return;
        setWordbook(wb);
        setQueue(stats.queue);
        setCursor(0);
        setLoading(false);
      })
      .catch(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
      stopSpeaking();
    };
  }, [modeParam, wbParam]);

  useEffect(() => {
    if (!currentItem || !wordbook) {
      setQuestion(null);
      return;
    }
    let cancelled = false;
    setSelectedChoice(null);
    setHasSubmitted(false);
    setIsCorrect(false);
    setUsedHint(false);
    setHesitatedOrChanged(false);
    setTtsFallbackNotice(false);
    activeElapsedMsRef.current = 0;
    lastVisibleStartRef.current = document.visibilityState === 'visible' ? Date.now() : null;
    setElapsedSecondsDisplay(0);

    buildQuestionForQueuedItem(currentItem, wordbook).then(async (q) => {
      if (cancelled) return;
      setQuestion(q);
      if (q) {
        const bmTarget =
          q.mode === 'grammar_drill'
            ? (['drill', q.drill.drill_id] as const)
            : (['entry', q.entry.entry_id] as const);
        const existingBm = await db.bookmarks.get([bmTarget[0], bmTarget[1]]);
        if (!cancelled) setBookmarked(Boolean(existingBm));
      }
    });

    return () => {
      cancelled = true;
      stopSpeaking();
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

  const finalizeSelection = (choiceId: string, correct: boolean, markedEasy = false) => {
    if (hasSubmitted) return;
    const elapsedMs = getElapsedMs();
    setSelectedChoice(choiceId);
    setIsCorrect(correct);
    setHasSubmitted(true);
    const autoRating = mapResponseToRating({
      correct,
      usedHint,
      hesitatedOrChanged,
      elapsedMs,
      markedEasy,
    });
    setChosenRating(autoRating);
  };

  const handleQuickEasy = async () => {
    if (!currentItem || !question) return;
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
    setSessionDoneCount((c) => c + 1);
    setCursor((idx) => idx + 1);
  };

  const handleAdvanceNext = async () => {
    if (!currentItem || !question) return;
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
      rating: chosenRating,
      responseMs: elapsedMs,
      usedHint,
      isCorrect,
      enableFuzz: settings?.enableFuzz ?? false,
    });

    setSessionDoneCount((c) => c + 1);
    setCursor((idx) => idx + 1);
  };

  const handleToggleBookmark = async () => {
    if (!question) return;
    const [type, id] =
      question.mode === 'grammar_drill'
        ? (['drill', question.drill.drill_id] as const)
        : (['entry', question.entry.entry_id] as const);
    const next = await toggleBookmark(type, id);
    setBookmarked(next);
  };

  const formatTimer = (sec: number) => {
    const m = Math.floor(sec / 60)
      .toString()
      .padStart(2, '0');
    const s = (sec % 60).toString().padStart(2, '0');
    return `${m}:${s}`;
  };

  if (loading) {
    return (
      <AppShell hideBottomNav>
        <div className="flex-1 flex items-center justify-center p-8 text-sm text-[var(--sd-text-muted)]">
          正在生成今日 FSRS-6 学习队列…
        </div>
      </AppShell>
    );
  }

  if (!currentItem || !question) {
    return (
      <AppShell hideBottomNav>
        <div className="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-4">
          <div
            className="w-16 h-16 flex items-center justify-center bg-[var(--sd-success-bg)] text-[var(--sd-success)] rounded-full"
          >
            <CheckCircle2 className="w-8 h-8" />
          </div>
          <h2 className="text-xl font-bold font-reading">本轮学习完成！</h2>
          <p className="text-sm text-[var(--sd-text-secondary)] max-w-sm">
            {sessionDoneCount > 0
              ? `本次共完成 ${sessionDoneCount} 题，FSRS-6 记忆调度已同步保存至本地数据库。`
              : '当前词书下暂无到期的待学/待复习项目。'}
          </p>
          <div className="flex gap-3 pt-2">
            <button
              type="button"
              onClick={() => navigate('/')}
              className="min-h-[48px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              返回今日看板
            </button>
            <Link
              to="/packs"
              className="min-h-[48px] px-5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-sm font-medium inline-flex items-center"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              切换词书
            </Link>
          </div>
        </div>
      </AppShell>
    );
  }

  const progressPct = queue.length > 0 ? Math.round(((cursor + (hasSubmitted ? 1 : 0)) / queue.length) * 100) : 0;

  return (
    <AppShell hideBottomNav>
      {/* Top Progress Header */}
      <header className="px-4 pt-3 pb-2 flex items-center justify-between gap-3">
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
            <span className="truncate font-medium">{wordbook?.title}</span>
            <span className="tabular-nums font-semibold">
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

      <main className="flex-1 px-4 pt-2 pb-28 max-w-[640px] w-full mx-auto flex flex-col gap-4">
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
                  {GRAMMAR_TAG_LABELS[tag] ?? tag}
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

                <button
                  type="button"
                  onClick={() => setUsedHint(true)}
                  disabled={hasSubmitted || usedHint}
                  className="inline-flex items-center gap-1 px-3 py-1.5 text-xs font-medium bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border border-[var(--sd-border)] disabled:opacity-50"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  <HelpCircle className="w-3.5 h-3.5" />
                  {usedHint ? '已看提示' : '字源提示'}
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
                  提示：{question.sense.mnemonic_tip || question.entry.etymology_branches[0]?.shuowen_plain}
                </div>
              )}
            </section>

            <h2 className="text-sm font-semibold text-[var(--sd-text-secondary)]">
              请选择加点词「<span className="text-[var(--sd-highlight-target)]">{question.entry.char}</span>」在句中的含义
            </h2>

            <div className="flex flex-col gap-2.5">
              {question.choices.map((c) => {
                const picked = selectedChoice === c.id;
                let cardStyle =
                  'bg-[var(--sd-surface)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]';
                if (hasSubmitted) {
                  if (c.isCorrect) {
                    cardStyle = 'bg-[var(--sd-success-bg)] border-[var(--sd-success)]';
                  } else if (picked && !c.isCorrect) {
                    cardStyle = 'bg-[var(--sd-error-bg)] border-[var(--sd-error)]';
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
                    className={`w-full min-h-[54px] px-4 py-3 border flex items-center gap-3 text-left transition-all ${cardStyle}`}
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
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-2"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="flex items-center justify-between text-xs">
                  <span className="font-semibold text-[var(--sd-primary)]">
                    [{question.sense.pos}] {question.sense.pinyin} · 释义：{question.sense.gloss}
                  </span>
                  <span className="text-[var(--sd-text-muted)]">繁体：{question.sense.trad_form}</span>
                </div>
                <p className="text-sm text-[var(--sd-text-primary)]">{question.sentence.translation}</p>
                {question.sense.mnemonic_tip && (
                  <p className="text-xs text-[var(--sd-text-secondary)] bg-[var(--sd-surface-variant)]/60 p-2.5 rounded">
                    记忆点拨：{question.sense.mnemonic_tip}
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
                同字异句辨析 · 高考王牌题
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

            <div className="flex flex-col gap-2.5">
              {question.choices.map((c) => {
                const picked = selectedChoice === c.id;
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
                    className={`w-full min-h-[54px] p-3.5 border text-left transition-all ${cardStyle}`}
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
                        <div className="flex items-center gap-2 text-xs text-[var(--sd-text-muted)]">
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
                <div className="text-xs text-[var(--sd-text-muted)] flex items-center gap-2">
                  <span>《{question.sentenceA.source.work}》</span>
                  <span className="px-1.5 py-0.5 rounded bg-[var(--sd-surface-variant)]">
                    {question.sentenceA.source.is_textbook ? '课内' : '课外'}
                  </span>
                </div>
                {hasSubmitted && (
                  <p className="text-xs text-[var(--sd-primary)] font-medium">
                    释义：{question.senseA.gloss}（{question.sentenceA.translation}）
                  </p>
                )}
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
                <div className="text-xs text-[var(--sd-text-muted)] flex items-center gap-2">
                  <span>《{question.sentenceB.source.work}》</span>
                  <span className="px-1.5 py-0.5 rounded bg-[var(--sd-surface-variant)]">
                    {question.sentenceB.source.is_textbook ? '课内' : '课外'}
                  </span>
                </div>
                {hasSubmitted && (
                  <p className="text-xs text-[var(--sd-primary)] font-medium">
                    释义：{question.senseB.gloss}（{question.sentenceB.translation}）
                  </p>
                )}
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
                {GRAMMAR_TAG_LABELS[question.drill.drill_type] ?? question.drill.drill_type}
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
                <button
                  type="button"
                  onClick={() => setShowPinyin((v) => !v)}
                  className="px-3 py-1.5 text-xs bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded"
                >
                  {showPinyin ? '隐藏注音' : '显示注音'}
                </button>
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

            <div className="flex flex-col gap-2.5">
              {question.choices.map((c) => {
                const picked = selectedChoice === c.id;
                let style = 'bg-[var(--sd-surface)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]';
                if (hasSubmitted) {
                  if (c.isCorrect) style = 'bg-[var(--sd-success-bg)] border-[var(--sd-success)]';
                  else if (picked) style = 'bg-[var(--sd-error-bg)] border-[var(--sd-error)]';
                }
                return (
                  <button
                    key={c.id}
                    type="button"
                    disabled={hasSubmitted}
                    onClick={() => finalizeSelection(c.id, c.isCorrect)}
                    className={`w-full min-h-[54px] px-4 py-3 border flex items-center gap-3 text-left transition-all ${style}`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <span className="w-7 h-7 rounded-full border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-xs font-semibold flex items-center justify-center shrink-0">
                      {c.id}
                    </span>
                    <span className="text-[15px] font-medium flex-1">{c.text}</span>
                  </button>
                );
              })}
            </div>

            {hasSubmitted && (
              <section
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-2"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="text-xs font-semibold text-[var(--sd-primary)]">语法解析</div>
                <p className="text-sm leading-relaxed">{question.drill.explanation}</p>
                {question.drill.entry_id && (
                  <Link
                    to={`/lexicon/${question.drill.entry_id}`}
                    className="inline-flex items-center gap-1 text-xs font-medium text-[var(--sd-primary)] hover:underline"
                  >
                    <GitFork className="w-3.5 h-3.5" />
                    查看关联词条字源图谱
                  </Link>
                )}
              </section>
            )}
          </>
        )}

        {/* FSRS-6 Rating Bar after answering */}
        {hasSubmitted && (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 space-y-2.5"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
          >
            <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)]">
              <span>FSRS-6 智能评分（可手动微调）</span>
              <span>下次复习间隔预览</span>
            </div>
            <div className="grid grid-cols-4 gap-2">
              {([1, 2, 3, 4] as NumericRating[]).map((r) => {
                const p = ratingPreviews[r];
                const active = chosenRating === r;
                return (
                  <button
                    key={r}
                    type="button"
                    onClick={() => setChosenRating(r)}
                    className={`min-h-[48px] py-2 px-1 border text-center transition-all ${
                      active
                        ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)]'
                        : 'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-primary)] border-[var(--sd-border)]'
                    }`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <div className="text-xs font-semibold">{p.label}</div>
                    <div
                      className={`text-[11px] tabular-nums mt-0.5 ${
                        active ? 'opacity-90' : 'text-[var(--sd-text-muted)]'
                      }`}
                    >
                      {p.intervalLabel}
                    </div>
                  </button>
                );
              })}
            </div>
          </section>
        )}
      </main>

      {/* Bottom Action Bar */}
      <footer className="fixed bottom-0 left-0 right-0 z-30 bg-[var(--sd-surface)]/95 backdrop-blur-sm border-t border-[var(--sd-border)]">
        <div className="max-w-[640px] mx-auto px-4 py-3 flex items-center gap-3">
          {question.mode !== 'grammar_drill' ? (
            <Link
              to={`/lexicon/${question.entry.entry_id}`}
              className="flex-1 min-h-[48px] px-3 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-primary)] text-sm font-medium inline-flex items-center justify-center gap-1.5"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <GitFork className="w-4 h-4" />
              查看字源图谱
            </Link>
          ) : (
            <div className="flex-1 text-xs text-[var(--sd-text-muted)]">
              专项题 · 《{question.drill.source_work}》
            </div>
          )}

          {!hasSubmitted ? (
            <button
              type="button"
              onClick={() => void handleQuickEasy()}
              className="min-h-[48px] px-4 border border-[var(--sd-accent-seal)]/40 bg-[var(--sd-primary-container)] text-[var(--sd-accent-seal)] text-sm font-semibold hover:opacity-90"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              太简单 · 斩
            </button>
          ) : (
            <button
              type="button"
              onClick={() => void handleAdvanceNext()}
              className="flex-1 min-h-[48px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold hover:opacity-95"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              下一题
            </button>
          )}
        </div>
      </footer>
    </AppShell>
  );
}
