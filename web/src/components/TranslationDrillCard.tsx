import { useEffect, useMemo, useRef, useState, type MutableRefObject } from 'react';
import {
  Bookmark,
  Check,
  CheckCircle2,
  Eye,
  EyeOff,
  Lightbulb,
  Volume2,
  XCircle,
} from 'lucide-react';
import { RubySentence } from './RubySentence';
import {
  deterministicShuffleStrings,
  gradeTranslationBlanks,
  gradeTranslationSelfEval,
} from '@/core/examScope';
import type { NumericRating } from '@/core/fsrs';
import { getPointTypeLabel } from '@/core/labels';
import { sliceByCodePoints } from '@/core/unicode';
import type { TranslationDrill } from '@/types/contracts';

export type TranslationSubMode = 'blanks' | 'self_eval';

export interface TranslationDrillSubmitResult {
  isCorrect: boolean;
  rating: NumericRating;
  usedHint: boolean;
  elapsedMs: number;
  subMode: TranslationSubMode;
}

interface TranslationDrillCardProps {
  drill: TranslationDrill;
  subMode: TranslationSubMode;
  onSubModeChange: (mode: TranslationSubMode) => void;
  showPinyin: boolean;
  onTogglePinyin: () => void;
  onSpeak: () => void;
  ttsUnavailable: boolean;
  bookmarked: boolean;
  onToggleBookmark: () => void;
  hideBookmarkButton?: boolean;
  hasSubmitted?: boolean;
  getElapsedMs?: () => number;
  onSubmit: (result: TranslationDrillSubmitResult) => void;
  hideInternalSubmit?: boolean;
  submitRef?: MutableRefObject<(() => void) | null>;
  hintRef?: MutableRefObject<(() => void) | null>;
  onSubmitMetaChange?: (meta: { label: string; disabled: boolean }) => void;
  disabled?: boolean;
}

export function TranslationDrillCard({
  drill,
  subMode,
  onSubModeChange,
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
  hideInternalSubmit = false,
  submitRef,
  hintRef,
  onSubmitMetaChange,
  disabled = false,
}: TranslationDrillCardProps) {
  const [selectedByPoint, setSelectedByPoint] = useState<Record<string, string>>({});
  const [revealedHintPointIds, setRevealedHintPointIds] = useState<string[]>([]);
  const [selfDraft, setSelfDraft] = useState('');
  const [selfRevealed, setSelfRevealed] = useState(false);
  const [checkedIds, setCheckedIds] = useState<Record<string, boolean>>({});
  const [submitted, setSubmitted] = useState(false);
  const [lastResult, setLastResult] = useState<TranslationDrillSubmitResult | null>(null);
  const [startMs, setStartMs] = useState(() => Date.now());

  useEffect(() => {
    setSelectedByPoint({});
    setRevealedHintPointIds([]);
    setSelfDraft('');
    setSelfRevealed(false);
    setCheckedIds({});
    setSubmitted(false);
    setLastResult(null);
    setStartMs(Date.now());
  }, [drill.drill_id, subMode]);

  const effectiveSubmitted = Boolean(hasSubmitted || submitted);

  const shuffledChoicesByPoint = useMemo(() => {
    const map: Record<string, string[]> = {};
    for (const pt of drill.scoring_points) {
      map[pt.point_id] = deterministicShuffleStrings(
        [pt.correct_translation, ...pt.distractors],
        `${drill.drill_id}:${pt.point_id}`
      );
    }
    return map;
  }, [drill]);

  const hasPinyin = (drill.context_pinyin?.length ?? 0) > 0;
  const usedHint = revealedHintPointIds.length > 0;

  // Build highlighted sentence segments sorted by span start
  const sentenceSegments = useMemo(() => {
    const chars = Array.from(drill.source_text);
    const pts = drill.scoring_points
      .map((pt, idx) => ({ pt, num: idx + 1 }))
      .sort((a, b) => a.pt.span[0] - b.pt.span[0]);

    const segs: Array<
      | { kind: 'text'; text: string }
      | { kind: 'point'; text: string; pointId: string; num: number }
    > = [];
    let cursor = 0;
    for (const { pt, num } of pts) {
      const [s, e] = pt.span;
      if (s > cursor) {
        segs.push({ kind: 'text', text: chars.slice(cursor, s).join('') });
      }
      if (e > s) {
        segs.push({
          kind: 'point',
          text: sliceByCodePoints(drill.source_text, [s, e]).slice,
          pointId: pt.point_id,
          num,
        });
        cursor = Math.max(cursor, e);
      }
    }
    if (cursor < chars.length) {
      segs.push({ kind: 'text', text: chars.slice(cursor).join('') });
    }
    return segs;
  }, [drill]);

  const checklistItems = useMemo(() => {
    const items = drill.scoring_points.map((pt, idx) => ({
      id: pt.point_id,
      label: `①②③④`[idx] ? `${`①②③④`[idx]} 「${pt.term}」译为「${pt.correct_translation}」` : `「${pt.term}」译为「${pt.correct_translation}」`,
      note: pt.note,
    }));
    items.push({
      id: '__fluency__',
      label: '句意通顺、符合现代汉语表达习惯',
      note: '',
    });
    return items;
  }, [drill]);

  const handleRevealHint = () => {
    if (submitted) return;
    const nextUnanswered = drill.scoring_points.find(
      (pt) => !revealedHintPointIds.includes(pt.point_id)
    );
    if (nextUnanswered) {
      setRevealedHintPointIds((prev) => [...prev, nextUnanswered.point_id]);
    }
  };

  const allBlanksSelected = drill.scoring_points.every((pt) => Boolean(selectedByPoint[pt.point_id]));

  const handleSubmit = () => {
    if (submitted || disabled) return;
    const elapsedMs = getElapsedMs ? getElapsedMs() : Date.now() - startMs;

    if (subMode === 'blanks') {
      if (!allBlanksSelected) return;
      const wrongPoints = drill.scoring_points.filter(
        (pt) => selectedByPoint[pt.point_id] !== pt.correct_translation
      ).length;
      const graded = gradeTranslationBlanks({
        totalPoints: drill.scoring_points.length,
        wrongPoints,
        usedHint,
        elapsedMs,
      });
      const res: TranslationDrillSubmitResult = {
        ...graded,
        usedHint,
        elapsedMs,
        subMode: 'blanks',
      };
      setSubmitted(true);
      setLastResult(res);
      onSubmit(res);
    } else {
      if (!selfRevealed) {
        setSelfRevealed(true);
        return;
      }
      const checkedCount = checklistItems.filter((item) => checkedIds[item.id]).length;
      const graded = gradeTranslationSelfEval({
        totalChecklist: checklistItems.length,
        checkedCount,
        usedHint,
        elapsedMs,
      });
      const res: TranslationDrillSubmitResult = {
        isCorrect: graded.isCorrect,
        rating: graded.rating,
        usedHint,
        elapsedMs,
        subMode: 'self_eval',
      };
      setSubmitted(true);
      setLastResult(res);
      onSubmit(res);
    }
  };

  useEffect(() => {
    if (submitRef) submitRef.current = handleSubmit;
    if (hintRef) hintRef.current = handleRevealHint;
  });

  const onSubmitMetaChangeRef = useRef(onSubmitMetaChange);
  onSubmitMetaChangeRef.current = onSubmitMetaChange;

  useEffect(() => {
    const cb = onSubmitMetaChangeRef.current;
    if (!cb) return;
    if (subMode === 'blanks') {
      cb({
        label: '提交核对',
        disabled: disabled || effectiveSubmitted || !allBlanksSelected,
      });
    } else if (!selfRevealed) {
      cb({
        label: '核对采分点',
        disabled: disabled || effectiveSubmitted,
      });
    } else {
      cb({
        label: '完成自评',
        disabled: disabled || effectiveSubmitted,
      });
    }
  }, [subMode, selfRevealed, allBlanksSelected, disabled, effectiveSubmitted]);

  const activePillClass =
    'bg-[var(--sd-surface-elevated)] text-[var(--sd-text-primary)] border border-[var(--sd-border)] font-semibold';
  const idlePillClass =
    'text-[var(--sd-text-secondary)] border border-transparent hover:text-[var(--sd-text-primary)]';

  return (
    <div className="space-y-4">
      {/* Mode Switch + Actions */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div
          className="inline-flex p-0.5 bg-[var(--sd-surface-variant)] border border-[var(--sd-divider)]"
          style={{ borderRadius: 'var(--sd-radius-sm)' }}
        >
          <button
            type="button"
            disabled={effectiveSubmitted}
            onClick={() => onSubModeChange('blanks')}
            className={`px-2.5 py-1 text-xs transition-colors disabled:opacity-50 ${
              subMode === 'blanks' ? activePillClass : idlePillClass
            }`}
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            采分点选译
          </button>
          <button
            type="button"
            disabled={effectiveSubmitted}
            onClick={() => onSubModeChange('self_eval')}
            className={`px-2.5 py-1 text-xs transition-colors disabled:opacity-50 ${
              subMode === 'self_eval' ? activePillClass : idlePillClass
            }`}
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            整句自译核对
          </button>
        </div>

        <div className="flex items-center gap-1.5">
          {!effectiveSubmitted && (
            <button
              type="button"
              onClick={handleRevealHint}
              disabled={revealedHintPointIds.length >= drill.scoring_points.length}
              className="inline-flex items-center gap-1 px-2 py-1 text-xs bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)] disabled:opacity-45"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Lightbulb className="w-3.5 h-3.5" />
              提示
            </button>
          )}
          {hasPinyin && (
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
            aria-label="朗读原句"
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

      {/* Prompt Card */}
      <div
        className="p-4 sm:p-5 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-3"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      >
        <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)]">
          <span>《{drill.source.work}》{drill.source.author ? ` · ${drill.source.author}` : ''}</span>
          <span>{drill.scoring_points.length} 个采分点</span>
        </div>

        {effectiveSubmitted ? (
          <div className="text-lg sm:text-xl font-reading leading-loose">
            <RubySentence
              text={drill.source_text}
              contextPinyin={drill.context_pinyin}
              showPinyin={showPinyin}
            />
          </div>
        ) : (
          <p className="text-lg sm:text-xl font-reading leading-loose">
            {sentenceSegments.map((seg, i) =>
              seg.kind === 'text' ? (
                <span key={i}>
                  <RubySentence
                    text={seg.text}
                    contextPinyin={[]}
                    showPinyin={false}
                  />
                </span>
              ) : (
                <mark
                  key={seg.pointId}
                  className="bg-[var(--sd-primary-container)]/75 text-[var(--sd-on-primary-container)] px-1 py-0.5 mx-0.5 rounded inline-flex items-baseline gap-0.5 font-semibold"
                >
                  <span className="text-[11px] font-sans opacity-80">{seg.num}</span>
                  <span>{seg.text}</span>
                </mark>
              )
            )}
            {showPinyin && hasPinyin && (
              <span className="block mt-1.5 text-xs font-sans text-[var(--sd-pinyin-text)] tracking-normal">
                注音：{drill.context_pinyin
                  .map((p) => `${p.char}（${p.pinyin}）`)
                  .join(' · ')}
              </span>
            )}
          </p>
        )}

        {/* Anti-spoiler progressive hint: reveals only point_type label */}
        {revealedHintPointIds.length > 0 && !submitted && (
          <div className="flex flex-wrap gap-1.5 pt-2 border-t border-[var(--sd-divider)]">
            {revealedHintPointIds.map((pid) => {
              const idx = drill.scoring_points.findIndex((p) => p.point_id === pid);
              const pt = drill.scoring_points[idx];
              if (!pt) return null;
              return (
                <span
                  key={pid}
                  className="px-2 py-0.5 text-xs bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border border-[var(--sd-divider)]"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  采分点 {idx + 1}「{pt.term}」考点：{getPointTypeLabel(pt.point_type)}
                </span>
              );
            })}
          </div>
        )}
      </div>

      {/* Sub-mode 6A: Scoring-point blank choices */}
      {subMode === 'blanks' && (
        <div className="space-y-3">
          {drill.scoring_points.map((pt, idx) => {
            const chosen = selectedByPoint[pt.point_id];
            const options = shuffledChoicesByPoint[pt.point_id] ?? [];
            const pointRight = chosen === pt.correct_translation;
            return (
              <div
                key={pt.point_id}
                className="p-3.5 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-2.5"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="flex items-center justify-between gap-2 text-xs">
                  <div className="font-semibold">
                    采分点 {idx + 1}：<span className="font-reading text-sm text-[var(--sd-primary)]">「{pt.term}」</span>
                  </div>
                  {(submitted || revealedHintPointIds.includes(pt.point_id)) && (
                    <span className="px-1.5 py-0.5 text-[11px] bg-[var(--sd-surface-variant)] text-[var(--sd-text-muted)] rounded">
                      {getPointTypeLabel(pt.point_type)}
                    </span>
                  )}
                </div>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                  {options.map((opt) => {
                    const isPicked = chosen === opt;
                    const isCanonical = opt === pt.correct_translation;
                    let cls =
                      'bg-[var(--sd-background)] border-[var(--sd-divider)] text-[var(--sd-text-primary)] hover:border-[var(--sd-primary)]';
                    if (submitted) {
                      if (isCanonical) {
                        cls =
                          'bg-[var(--sd-secondary)]/12 border-[var(--sd-secondary)] text-[var(--sd-text-primary)] font-semibold';
                      } else if (isPicked && !isCanonical) {
                        cls =
                          'bg-[var(--sd-error)]/12 border-[var(--sd-error)] text-[var(--sd-error)]';
                      } else {
                        cls =
                          'bg-[var(--sd-background)] border-[var(--sd-divider)] text-[var(--sd-text-muted)] opacity-60';
                      }
                    } else if (isPicked) {
                      cls =
                        'bg-[var(--sd-primary-container)] border-[var(--sd-primary)] text-[var(--sd-on-primary-container)] font-semibold';
                    }
                    return (
                      <button
                        key={opt}
                        type="button"
                        disabled={submitted}
                        onClick={() =>
                          setSelectedByPoint((prev) => ({ ...prev, [pt.point_id]: opt }))
                        }
                        className={`px-3 py-2 text-xs text-left border transition-colors flex items-center justify-between gap-2 ${cls}`}
                        style={{ borderRadius: 'var(--sd-radius-sm)' }}
                      >
                        <span>{opt}</span>
                        {submitted && isCanonical && (
                          <CheckCircle2 className="w-3.5 h-3.5 text-[var(--sd-secondary)] shrink-0" />
                        )}
                        {submitted && isPicked && !isCanonical && (
                          <XCircle className="w-3.5 h-3.5 text-[var(--sd-error)] shrink-0" />
                        )}
                      </button>
                    );
                  })}
                </div>
                {submitted && (
                  <p className={`text-xs leading-relaxed ${pointRight ? 'text-[var(--sd-text-secondary)]' : 'text-[var(--sd-error)]'}`}>
                    {pt.note}
                  </p>
                )}
              </div>
            );
          })}
        </div>
      )}

      {/* Sub-mode 6B: Full-sentence self-eval */}
      {subMode === 'self_eval' && (
        <div className="space-y-3">
          <div
            className="p-3.5 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-2"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <label className="text-xs font-medium text-[var(--sd-text-secondary)] block">
              写下你的译文（也可在心中默译后直接核对）
            </label>
            <textarea
              value={selfDraft}
              onChange={(e) => setSelfDraft(e.target.value)}
              disabled={submitted}
              rows={3}
              placeholder="在此输入你的白话译文…"
              className="w-full p-2.5 text-sm bg-[var(--sd-background)] border border-[var(--sd-border)] focus:outline-none focus:border-[var(--sd-primary)] resize-none"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            />
          </div>

          {selfRevealed && (
            <div
              className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-3"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <div>
                <div className="text-xs font-semibold text-[var(--sd-text-muted)] mb-1">
                  参考译文
                </div>
                <p className="text-sm leading-relaxed">{drill.reference_translation}</p>
              </div>
              <div className="space-y-2 pt-2 border-t border-[var(--sd-divider)]">
                <div className="text-xs font-semibold text-[var(--sd-text-muted)]">
                  勾选你已准确译出的项
                </div>
                {checklistItems.map((item) => {
                  const checked = Boolean(checkedIds[item.id]);
                  return (
                    <button
                      key={item.id}
                      type="button"
                      disabled={submitted}
                      onClick={() =>
                        setCheckedIds((prev) => ({ ...prev, [item.id]: !prev[item.id] }))
                      }
                      className={`w-full p-2.5 text-left text-xs border flex items-start gap-2.5 transition-colors ${
                        checked
                          ? 'bg-[var(--sd-secondary)]/12 border-[var(--sd-secondary)] text-[var(--sd-text-primary)]'
                          : 'bg-[var(--sd-background)] border-[var(--sd-divider)] text-[var(--sd-text-secondary)]'
                      }`}
                      style={{ borderRadius: 'var(--sd-radius-sm)' }}
                    >
                      <span
                        className={`w-4 h-4 mt-0.5 shrink-0 flex items-center justify-center border ${
                          checked
                            ? 'bg-[var(--sd-secondary)] border-[var(--sd-secondary)] text-[var(--sd-on-secondary)]'
                            : 'border-[var(--sd-border)]'
                        }`}
                        style={{ borderRadius: '4px' }}
                      >
                        {checked && <Check className="w-3 h-3" />}
                      </span>
                      <div className="space-y-0.5">
                        <div className="font-medium">{item.label}</div>
                        {submitted && item.note && (
                          <div className="text-[11px] text-[var(--sd-text-muted)]">{item.note}</div>
                        )}
                      </div>
                    </button>
                  );
                })}
              </div>
            </div>
          )}
        </div>
      )}

      {/* Post-answer result badge (self-eval) */}
      {effectiveSubmitted && subMode === 'self_eval' && lastResult && (
        <div
          className={`p-3 border text-xs font-semibold flex items-center gap-2 ${
            lastResult.isCorrect
              ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)] text-[var(--sd-success)]'
              : lastResult.rating === 2
                ? 'bg-[var(--sd-warning-bg)]/65 border-[var(--sd-warning)] text-[var(--sd-warning)]'
                : 'bg-[var(--sd-error-bg)]/55 border-[var(--sd-error)] text-[var(--sd-error)]'
          }`}
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          {lastResult.isCorrect ? (
            <>
              <CheckCircle2 className="w-4 h-4 shrink-0" />
              <span>自评通过，已计入复习安排</span>
            </>
          ) : lastResult.rating === 2 ? (
            <>
              <CheckCircle2 className="w-4 h-4 shrink-0" />
              <span>基本掌握，仍有遗漏项，已安排较短间隔复习</span>
            </>
          ) : (
            <>
              <XCircle className="w-4 h-4 shrink-0" />
              <span>尚待巩固，已安排明天复习并在本轮再练一次</span>
            </>
          )}
        </div>
      )}

      {/* Post-answer reference translation (for blanks mode) */}
      {submitted && subMode === 'blanks' && (
        <div
          className={`p-4 border space-y-1.5 ${
            lastResult?.isCorrect
              ? 'bg-[var(--sd-secondary)]/8 border-[var(--sd-secondary)]/40'
              : 'bg-[var(--sd-error)]/8 border-[var(--sd-error)]/40'
          }`}
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          <div className="text-xs font-semibold text-[var(--sd-text-muted)]">参考译文</div>
          <p className="text-sm leading-relaxed">{drill.reference_translation}</p>
        </div>
      )}

      {!hideInternalSubmit && !submitted && (
        <button
          type="button"
          onClick={handleSubmit}
          disabled={disabled || (subMode === 'blanks' && !allBlanksSelected)}
          className="w-full py-3 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold disabled:bg-[var(--sd-surface-variant)] disabled:text-[var(--sd-text-muted)] disabled:border disabled:border-[var(--sd-border)] disabled:cursor-not-allowed transition-colors"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          {subMode === 'blanks' ? '提交核对' : selfRevealed ? '完成自评' : '核对采分点'}
        </button>
      )}
    </div>
  );
}
