import { useEffect, useMemo, useState, type MutableRefObject } from 'react';
import {
  Bookmark,
  CheckCircle2,
  Eye,
  EyeOff,
  Lightbulb,
  Volume2,
  XCircle,
} from 'lucide-react';
import { RubySentence } from './RubySentence';
import { gradeCultureDrill } from '@/core/examScope';
import type { NumericRating } from '@/core/fsrs';
import { getCultureCategoryLabel } from '@/core/labels';
import { shuffleCultureOptions } from '@/core/quizEngine';
import type { CultureDrill } from '@/types/contracts';

export interface CultureDrillSubmitResult {
  isCorrect: boolean;
  rating: NumericRating;
  usedHint: boolean;
  elapsedMs: number;
  selectedKey: 'A' | 'B' | 'C' | 'D';
}

interface CultureDrillCardProps {
  drill: CultureDrill;
  showPinyin: boolean;
  onTogglePinyin: () => void;
  onSpeak: () => void;
  ttsUnavailable: boolean;
  bookmarked: boolean;
  onToggleBookmark: () => void;
  hideBookmarkButton?: boolean;
  hasSubmitted?: boolean;
  getElapsedMs?: () => number;
  onSubmit: (result: CultureDrillSubmitResult) => void;
  hintRef?: MutableRefObject<(() => void) | null>;
  chooseRef?: MutableRefObject<((key: 'A' | 'B' | 'C' | 'D') => void) | null>;
  disabled?: boolean;
}

export function CultureDrillCard({
  drill,
  showPinyin,
  onTogglePinyin,
  onSpeak,
  ttsUnavailable,
  bookmarked,
  onToggleBookmark,
  hideBookmarkButton = false,
  hasSubmitted,
  getElapsedMs,
  onSubmit,
  hintRef,
  chooseRef,
  disabled = false,
}: CultureDrillCardProps) {
  const [selectedKey, setSelectedKey] = useState<'A' | 'B' | 'C' | 'D' | null>(null);
  const [hintShown, setHintShown] = useState(false);
  const [startMs, setStartMs] = useState(() => Date.now());
  const shuffledOptions = useMemo(
    () => shuffleCultureOptions(drill),
    [drill.drill_id, drill.options]
  );

  useEffect(() => {
    setSelectedKey(null);
    setHintShown(false);
    setStartMs(Date.now());
  }, [drill.drill_id]);

  const submitted = Boolean(hasSubmitted || selectedKey !== null);
  const hasPinyin = (drill.context_pinyin?.length ?? 0) > 0;

  const handleRevealHint = () => {
    if (!submitted) setHintShown(true);
  };

  const handleChoose = (key: 'A' | 'B' | 'C' | 'D') => {
    if (submitted || disabled) return;
    const option = shuffledOptions.find((o) => o.key === key);
    if (!option) return;
    const elapsedMs = getElapsedMs ? getElapsedMs() : Date.now() - startMs;
    const graded = gradeCultureDrill({
      isCorrectOption: option.is_correct,
      usedHint: hintShown,
      elapsedMs,
    });
    setSelectedKey(key);
    onSubmit({
      ...graded,
      usedHint: hintShown,
      elapsedMs,
      selectedKey: key,
    });
  };

  useEffect(() => {
    if (hintRef) hintRef.current = handleRevealHint;
    if (chooseRef) chooseRef.current = handleChoose;
  });

  return (
    <div className="space-y-4">
      {/* Top Meta & Action Bar */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-1.5">
          <span
            className="px-2 py-0.5 text-xs font-medium bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            {getCultureCategoryLabel(drill.category)}
          </span>
          <span
            className="px-2 py-0.5 text-xs bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            {drill.subtype === 'error_spot' ? '选不正确项' : '选正确项'}
          </span>
        </div>

        <div className="flex items-center gap-1.5">
          {!submitted && (
            <button
              type="button"
              onClick={handleRevealHint}
              disabled={hintShown}
              className="inline-flex items-center gap-1 px-2 py-1 text-xs bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)] disabled:opacity-45"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Lightbulb className="w-3.5 h-3.5" />
              提示
            </button>
          )}
          {drill.context_sentence && hasPinyin && (
            <button
              type="button"
              onClick={onTogglePinyin}
              className="inline-flex items-center gap-1 px-2 py-1 text-xs bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)]"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              {showPinyin ? <EyeOff className="w-3.5 h-3.5" /> : <Eye className="w-3.5 h-3.5" />}
              <span>{showPinyin ? '隐藏注音' : '显示注音'}</span>
            </button>
          )}
          <button
            type="button"
            onClick={onSpeak}
            aria-label="朗读"
            className="inline-flex items-center gap-1 px-2 py-1 text-xs bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            <Volume2 className="w-3.5 h-3.5" />
            <span>{ttsUnavailable ? '暂无语音' : '朗读'}</span>
          </button>
          {!hideBookmarkButton && (
            <button
              type="button"
              onClick={onToggleBookmark}
              aria-label={bookmarked ? '取消收藏' : '收藏本题'}
              className={`p-1.5 border ${
                bookmarked
                  ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40'
                  : 'bg-[var(--sd-surface-variant)]/70 text-[var(--sd-text-secondary)] border-[var(--sd-divider)]'
              }`}
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Bookmark className="w-3.5 h-3.5" fill={bookmarked ? 'currentColor' : 'none'} />
            </button>
          )}
        </div>
      </div>

      {/* Stem Card */}
      <div
        className="p-4 sm:p-5 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-3"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      >
        <h2 className="text-base font-bold leading-relaxed">{drill.prompt}</h2>
        {drill.context_sentence && (
          <div
            className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)] text-base sm:text-lg font-reading leading-loose"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <RubySentence
              text={drill.context_sentence}
              highlightSpan={drill.highlight_span ?? undefined}
              contextPinyin={drill.context_pinyin}
              showPinyin={showPinyin}
            />
          </div>
        )}
        {/* Anti-spoiler hint: ONLY category + source.work */}
        {hintShown && !submitted && (
          <div
            className="px-3 py-2 text-xs bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            专题归属：{getCultureCategoryLabel(drill.category)} · 出处：《{drill.source.work}》
          </div>
        )}
      </div>

      {/* 4 Options */}
      <div className="space-y-2.5">
        {shuffledOptions.map((opt) => {
          const isPicked = selectedKey === opt.key;
          let cls =
            'bg-[var(--sd-surface)] border-[var(--sd-border)] text-[var(--sd-text-primary)] hover:border-[var(--sd-primary)]';
          if (submitted) {
            if (opt.is_correct) {
              cls =
                'bg-[var(--sd-secondary)]/12 border-[var(--sd-secondary)] text-[var(--sd-text-primary)] font-semibold';
            } else if (isPicked) {
              cls =
                'bg-[var(--sd-error)]/12 border-[var(--sd-error)] text-[var(--sd-error)]';
            } else {
              cls =
                'bg-[var(--sd-surface)] border-[var(--sd-divider)] text-[var(--sd-text-muted)] opacity-75';
            }
          }
          return (
            <button
              key={opt.key}
              type="button"
              disabled={submitted}
              onClick={() => handleChoose(opt.key)}
              className={`w-full p-3.5 border text-left transition-colors space-y-1.5 ${cls}`}
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <div className="flex items-start justify-between gap-2.5">
                <div className="flex items-start gap-2.5 min-w-0">
                  <span className="font-bold text-xs mt-0.5 shrink-0">{opt.key}.</span>
                  <span className="text-sm leading-relaxed">{opt.text}</span>
                </div>
                {submitted && opt.is_correct && (
                  <CheckCircle2 className="w-4 h-4 text-[var(--sd-secondary)] shrink-0 mt-0.5" />
                )}
                {submitted && isPicked && !opt.is_correct && (
                  <XCircle className="w-4 h-4 text-[var(--sd-error)] shrink-0 mt-0.5" />
                )}
              </div>
              {submitted && opt.item_note && (
                <p className="text-xs text-[var(--sd-text-secondary)] pl-5 leading-relaxed">
                  {opt.item_note}
                </p>
              )}
            </button>
          );
        })}
      </div>

      {/* Post-answer Explanation & Memory Tip */}
      {submitted && (
        <div
          className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-2"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          <div className="text-xs font-semibold text-[var(--sd-text-muted)]">解析</div>
          <p className="text-sm leading-relaxed">{drill.explanation}</p>
          {drill.mnemonic_tip && (
            <div
              className="mt-2 px-3 py-2 text-xs bg-[var(--sd-primary-container)]/55 text-[var(--sd-on-primary-container)]"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              记忆提示：{drill.mnemonic_tip}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
