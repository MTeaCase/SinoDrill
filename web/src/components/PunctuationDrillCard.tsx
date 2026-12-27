import { useCallback, useEffect, useMemo, useState, type MutableRefObject } from 'react';
import { CheckCircle2, HelpCircle, RotateCcw, Volume2, XCircle } from 'lucide-react';
import {
  gradePunctuationDrill,
  shouldPenalizePunctuationHint,
  type PunctuationGradeResult,
} from '@/core/examDrills';
import type { NumericRating } from '@/core/fsrs';
import { formatTranslationDisplay } from '@/core/labels';
import { tokenizeSentenceWithRuby } from '@/core/unicode';
import type { PunctuationDrill } from '@/types/contracts';

export type PunctuationSubMode = 'free' | 'slots';

export interface ExternalDrillSubmitMeta {
  canSubmit: boolean;
  label: string;
}

interface PunctuationDrillCardProps {
  drill: PunctuationDrill;
  subMode: PunctuationSubMode;
  onSubModeChange: (mode: PunctuationSubMode) => void;
  showPinyin: boolean;
  onTogglePinyin: () => void;
  isSpeaking: boolean;
  onPlayTts: (text: string, ttsText: string, audioKey: string) => void;
  hasSubmitted: boolean;
  getElapsedMs: () => number;
  onHintUsed: () => void;
  onHintPenaltyChange?: (penalized: boolean) => void;
  hideInternalSubmit?: boolean;
  submitRef?: MutableRefObject<(() => void) | null>;
  hintRef?: MutableRefObject<(() => void) | null>;
  onSubmitMetaChange?: (meta: ExternalDrillSubmitMeta) => void;
  onSubmitGrade: (result: {
    isCorrect: boolean;
    rating: NumericRating;
    usedHint: boolean;
  }) => void;
}

export function PunctuationDrillCard({
  drill,
  subMode,
  onSubModeChange,
  showPinyin,
  onTogglePinyin,
  isSpeaking,
  onPlayTts,
  hasSubmitted,
  getElapsedMs,
  onHintUsed,
  onHintPenaltyChange,
  hideInternalSubmit = false,
  submitRef,
  hintRef,
  onSubmitMetaChange,
  onSubmitGrade,
}: PunctuationDrillCardProps) {
  const candidateSlots = useMemo(
    () => [...(drill.candidate_slots ?? [])].sort((a, b) => a - b),
    [drill.candidate_slots]
  );
  const canUseSlotsMode = candidateSlots.length > 0;
  const effectiveSubMode: PunctuationSubMode =
    subMode === 'slots' && canUseSlotsMode ? 'slots' : 'free';
  const hasPinyinData = drill.context_pinyin.length > 0;

  const [userBreaks, setUserBreaks] = useState<number[]>([]);
  const [revealedClueCount, setRevealedClueCount] = useState(0);
  const [gradeResult, setGradeResult] = useState<PunctuationGradeResult | null>(null);

  useEffect(() => {
    setUserBreaks([]);
    setRevealedClueCount(0);
    setGradeResult(null);
  }, [drill.drill_id]);

  const hintPenalized = shouldPenalizePunctuationHint(drill.clue_spans.length, revealedClueCount);

  const tokens = useMemo(
    () => tokenizeSentenceWithRuby(drill.raw_text, null, drill.context_pinyin),
    [drill.raw_text, drill.context_pinyin]
  );

  const visibleClues = useMemo(
    () => (hasSubmitted ? drill.clue_spans : drill.clue_spans.slice(0, revealedClueCount)),
    [drill.clue_spans, hasSubmitted, revealedClueCount]
  );

  const clueIndexSet = useMemo(() => {
    const set = new Set<number>();
    for (const clue of visibleClues) {
      for (let idx = clue.span[0]; idx < clue.span[1]; idx += 1) {
        set.add(idx);
      }
    }
    return set;
  }, [visibleClues]);

  const slotLabelByBreakIndex = useMemo(() => {
    const map = new Map<number, string>();
    candidateSlots.forEach((pos, idx) => {
      map.set(pos, String.fromCharCode(65 + idx));
    });
    return map;
  }, [candidateSlots]);

  const toggleBreak = (breakIdx: number) => {
    if (hasSubmitted) return;
    setUserBreaks((prev) =>
      prev.includes(breakIdx)
        ? prev.filter((x) => x !== breakIdx)
        : [...prev, breakIdx].sort((a, b) => a - b)
    );
  };

  const handleTriggerHint = useCallback(() => {
    if (hasSubmitted || revealedClueCount >= drill.clue_spans.length) return;
    const nextCount = revealedClueCount + 1;
    setRevealedClueCount(nextCount);
    const nextPenalized = shouldPenalizePunctuationHint(drill.clue_spans.length, nextCount);
    onHintPenaltyChange?.(nextPenalized);
    if (nextPenalized) {
      onHintUsed();
    }
  }, [hasSubmitted, revealedClueCount, drill.clue_spans.length, onHintPenaltyChange, onHintUsed]);

  const handleSubmit = useCallback(() => {
    if (hasSubmitted || userBreaks.length === 0) return;
    const res = gradePunctuationDrill({
      rawText: drill.raw_text,
      breakIndices: drill.break_indices,
      acceptableExtraBreaks: drill.acceptable_extra_breaks,
      userBreaks,
      usedHint: hintPenalized,
      elapsedMs: getElapsedMs(),
    });
    setGradeResult(res);
    onSubmitGrade({
      isCorrect: res.isCorrect,
      rating: res.rating,
      usedHint: hintPenalized,
    });
  }, [
    hasSubmitted,
    userBreaks,
    drill.raw_text,
    drill.break_indices,
    drill.acceptable_extra_breaks,
    hintPenalized,
    getElapsedMs,
    onSubmitGrade,
  ]);

  useEffect(() => {
    if (submitRef) submitRef.current = handleSubmit;
  }, [submitRef, handleSubmit]);

  useEffect(() => {
    if (hintRef) hintRef.current = handleTriggerHint;
  }, [hintRef, handleTriggerHint]);

  useEffect(() => {
    onSubmitMetaChange?.({
      canSubmit: userBreaks.length > 0 && !hasSubmitted,
      label: `提交断句答案（已选 ${userBreaks.length} 处）`,
    });
  }, [userBreaks.length, hasSubmitted, onSubmitMetaChange]);

  const selectedSet = new Set(userBreaks);
  const requiredSet = new Set(drill.break_indices);
  const acceptableSet = new Set(drill.acceptable_extra_breaks ?? []);
  const missedSet = new Set(gradeResult?.missedBreaks ?? []);
  const wrongSet = new Set(gradeResult?.wrongBreaks ?? []);
  const extraOkSet = new Set(gradeResult?.acceptedExtraBreaks ?? []);

  return (
    <div className="space-y-3">
      {/* Sub-mode switcher + meta tags */}
      <div className="flex items-center justify-between gap-2 flex-wrap">
        <div className="flex items-center gap-1.5 flex-wrap">
          <span
            className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            文言断句
          </span>
          <span className="text-xs text-[var(--sd-text-muted)]">
            共需断 <strong className="text-[var(--sd-primary)] tabular-nums">{drill.break_indices.length}</strong> 处
            {!hasSubmitted && (
              <>
                {' '}· 已选 <strong className="tabular-nums">{userBreaks.length}</strong> 处
              </>
            )}
          </span>
        </div>

        <div className="inline-flex bg-[var(--sd-surface-variant)] p-0.5 rounded-lg border border-[var(--sd-border)]">
          <button
            type="button"
            disabled={hasSubmitted}
            onClick={() => onSubModeChange('free')}
            className={`px-2.5 py-1 text-xs font-medium rounded-md border transition-all ${
              effectiveSubMode === 'free'
                ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-primary)] shadow-sm font-semibold'
                : 'border-transparent text-[var(--sd-text-secondary)]'
            }`}
          >
            自由插 /
          </button>
          <button
            type="button"
            disabled={hasSubmitted || !canUseSlotsMode}
            onClick={() => onSubModeChange('slots')}
            className={`px-2.5 py-1 text-xs font-medium rounded-md border transition-all disabled:opacity-40 ${
              effectiveSubMode === 'slots'
                ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-primary)] shadow-sm font-semibold'
                : 'border-transparent text-[var(--sd-text-secondary)]'
            }`}
          >
            新高考 A–H 涂卡
          </button>
        </div>
      </div>

      {/* Main unpunctuated prompt card */}
      <section
        className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 sm:p-5 space-y-3"
        style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
      >
        <p className="text-xs text-[var(--sd-text-secondary)] flex items-center justify-between gap-2">
          <span>
            {effectiveSubMode === 'free'
              ? `请点击字缝插入「/」（共需断 ${drill.break_indices.length} 处）`
              : `请选择 ${drill.break_indices.length} 处断句字母位置（A–${String.fromCharCode(
                  64 + candidateSlots.length
                )} 涂卡）`}
          </span>
          <span className="shrink-0">《{drill.source.work}》</span>
        </p>

        {/* Interactive code-point character & gap ribbon */}
        <div
          className="text-[22px] sm:text-[24px] leading-[2.2] font-reading tracking-wide flex flex-wrap items-end gap-y-2 py-2"
          aria-label="断句原文作答区"
        >
          {tokens.map((tok, idx) => {
            const breakIdx = idx + 1;
            const hasGapAfter = idx < tokens.length - 1;
            const slotLetter = slotLabelByBreakIndex.get(breakIdx);
            const isSelected = selectedSet.has(breakIdx);
            const isClueChar = clueIndexSet.has(idx);

            let gapNode: React.ReactNode = null;
            if (hasGapAfter) {
              if (hasSubmitted) {
                if (wrongSet.has(breakIdx)) {
                  gapNode = (
                    <span
                      className="inline-flex items-center px-1 mx-0.5 text-base font-bold text-[var(--sd-error)] bg-[var(--sd-error-bg)] rounded"
                      title="错断"
                    >
                      ✗
                    </span>
                  );
                } else if (missedSet.has(breakIdx)) {
                  gapNode = (
                    <span
                      className="inline-flex items-center px-1 mx-0.5 text-base font-bold text-[var(--sd-warning)] border border-dashed border-[var(--sd-warning)] rounded"
                      title="漏断"
                    >
                      /
                    </span>
                  );
                } else if (extraOkSet.has(breakIdx)) {
                  gapNode = (
                    <span
                      className="inline-flex items-center px-1 mx-0.5 text-base font-bold text-[var(--sd-warning)] bg-[var(--sd-warning-bg)] rounded"
                      title="次要可断（不扣分）"
                    >
                      /
                    </span>
                  );
                } else if (requiredSet.has(breakIdx) && isSelected) {
                  gapNode = (
                    <span
                      className="inline-flex items-center px-1 mx-0.5 text-base font-bold text-[var(--sd-success)] bg-[var(--sd-success-bg)] rounded"
                      title="命中必断处"
                    >
                      /
                    </span>
                  );
                }
              } else if (effectiveSubMode === 'slots') {
                if (slotLetter) {
                  gapNode = (
                    <button
                      type="button"
                      onClick={() => toggleBreak(breakIdx)}
                      aria-label={`涂卡位 ${slotLetter}`}
                      className={`inline-flex items-center justify-center self-center min-w-[26px] h-7 px-1 mx-0.5 text-xs font-bold rounded-md border transition-all leading-none ${
                        isSelected
                          ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)] scale-105'
                          : 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]'
                      }`}
                    >
                      {isSelected ? `${slotLetter}/` : slotLetter}
                    </button>
                  );
                }
              } else {
                gapNode = (
                  <button
                    type="button"
                    onClick={() => toggleBreak(breakIdx)}
                    aria-label={`字缝 ${breakIdx}${isSelected ? ' 已断' : ''}`}
                    className={`inline-flex items-center justify-center self-center min-w-[26px] h-9 px-0.5 mx-0 rounded-md transition-all ${
                      isSelected
                        ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] font-bold text-lg'
                        : 'text-[var(--sd-text-muted)] hover:text-[var(--sd-primary)] hover:bg-[var(--sd-surface-variant)] text-sm'
                    }`}
                  >
                    {isSelected ? '/' : '·'}
                  </button>
                );
              }
            }

            return (
              <span key={idx} className="inline-flex items-center">
                <span
                  className={`inline-flex flex-col items-center px-0.5 rounded ${
                    isClueChar
                      ? 'bg-[var(--sd-highlight-target-bg)] text-[var(--sd-highlight-target)] font-semibold'
                      : ''
                  }`}
                >
                  {showPinyin && tok.pinyin && (
                    <span className="text-[11px] leading-none text-[var(--sd-pinyin-text)] mb-1">
                      {tok.pinyin}
                    </span>
                  )}
                  <span>{tok.char}</span>
                </span>
                {gapNode}
              </span>
            );
          })}
        </div>

        {/* Gaokao A-H Bubble Bar for rapid tapping */}
        {effectiveSubMode === 'slots' && !hasSubmitted && (
          <div className="pt-2 border-t border-[var(--sd-divider)] flex items-center gap-2 flex-wrap">
            <span className="text-xs text-[var(--sd-text-muted)]">涂卡区：</span>
            {candidateSlots.map((slotPos, idx) => {
              const letter = String.fromCharCode(65 + idx);
              const active = selectedSet.has(slotPos);
              return (
                <button
                  key={slotPos}
                  type="button"
                  onClick={() => toggleBreak(slotPos)}
                  className={`min-w-[40px] h-9 px-2.5 text-xs font-bold border rounded-lg transition-all ${
                    active
                      ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)]'
                      : 'bg-[var(--sd-surface-variant)]/70 text-[var(--sd-text-primary)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]'
                  }`}
                >
                  {letter}
                </button>
              );
            })}
          </div>
        )}

        {/* Hint clues when revealed step-by-step or after submit */}
        {visibleClues.length > 0 && (
          <div className="pt-2 border-t border-[var(--sd-divider)] space-y-1.5">
            <div className="flex items-center justify-between gap-2 text-xs font-semibold text-[var(--sd-highlight-target)]">
              <span>
                断句关键线索（{visibleClues.length} / {drill.clue_spans.length} 条）
              </span>
              {!hasSubmitted && drill.clue_spans.length >= 2 && revealedClueCount === 1 && (
                <span className="text-[11px] font-normal text-[var(--sd-success)]">
                  轻度启发 · 不扣分
                </span>
              )}
            </div>
            <div className="space-y-1">
              {visibleClues.map((clue, idx) => {
                const seg = Array.from(drill.raw_text).slice(clue.span[0], clue.span[1]).join('');
                return (
                  <div
                    key={idx}
                    className="text-xs px-2.5 py-1.5 rounded bg-[var(--sd-surface-variant)]/70 flex items-start gap-2"
                  >
                    <span className="px-1.5 py-0.5 rounded bg-[var(--sd-highlight-target-bg)] text-[var(--sd-highlight-target)] font-semibold shrink-0">
                      {clue.label}「{seg}」
                    </span>
                    <span className="text-[var(--sd-text-secondary)] leading-relaxed">
                      {clue.explanation}
                    </span>
                  </div>
                );
              })}
            </div>
          </div>
        )}

        <div className="h-px bg-[var(--sd-divider)]" />

        {/* Toolbar row */}
        <div className="flex items-center justify-between gap-2 flex-wrap">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => onPlayTts(drill.raw_text, drill.tts_text, drill.audio_key)}
              className="min-h-[38px] px-3 border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/60 text-xs font-medium inline-flex items-center gap-1.5 rounded-lg"
            >
              <Volume2 className={`w-4 h-4 ${isSpeaking ? 'text-[var(--sd-primary)] animate-pulse' : ''}`} />
              <span>{isSpeaking ? '朗读中…' : '朗读'}</span>
            </button>
            {hasPinyinData && (
              <button
                type="button"
                onClick={onTogglePinyin}
                className="min-h-[38px] px-2.5 border border-[var(--sd-border)] text-xs text-[var(--sd-text-secondary)] rounded-lg"
              >
                {showPinyin ? '隐藏注音' : '显示注音'}
              </button>
            )}
          </div>

          {!hasSubmitted && (
            <div className="flex items-center gap-2">
              {drill.clue_spans.length > 0 && (
                <button
                  type="button"
                  onClick={handleTriggerHint}
                  disabled={revealedClueCount >= drill.clue_spans.length}
                  className="min-h-[38px] px-3 border border-[var(--sd-border)] text-xs text-[var(--sd-text-secondary)] inline-flex items-center gap-1 rounded-lg disabled:opacity-50"
                >
                  <HelpCircle className="w-3.5 h-3.5" />
                  {revealedClueCount === 0
                    ? '思路提示'
                    : revealedClueCount < drill.clue_spans.length
                      ? `再看提示 (${revealedClueCount}/${drill.clue_spans.length})`
                      : `已全部提示 (${revealedClueCount}/${drill.clue_spans.length})`}
                </button>
              )}
              <button
                type="button"
                onClick={() => setUserBreaks([])}
                disabled={userBreaks.length === 0}
                className="min-h-[38px] px-2.5 border border-[var(--sd-border)] text-xs text-[var(--sd-text-secondary)] inline-flex items-center gap-1 rounded-lg disabled:opacity-40"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                清空
              </button>
            </div>
          )}
        </div>
      </section>

      {/* Pre-answer Submit Button (hidden when StudyPage renders unified footer) */}
      {!hasSubmitted && !hideInternalSubmit && (
        <button
          type="button"
          onClick={() => handleSubmit()}
          disabled={userBreaks.length === 0}
          className="w-full min-h-[46px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl hover:opacity-95 disabled:bg-[var(--sd-surface-variant)] disabled:text-[var(--sd-text-muted)] disabled:border disabled:border-[var(--sd-border)] disabled:cursor-not-allowed transition-all"
        >
          提交断句答案（已选 {userBreaks.length} 处）
        </button>
      )}

      {/* Post-answer Canonical Punctuation + Translation */}
      {hasSubmitted && gradeResult && (
        <section
          className={`border p-3.5 space-y-2 ${
            gradeResult.isCorrect
              ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)]'
              : 'bg-[var(--sd-error-bg)]/55 border-[var(--sd-error)]'
          }`}
          style={{ borderRadius: 'var(--sd-radius-md)' }}
          aria-label="断句结果解析"
        >
          <div className="flex items-center justify-between gap-2 flex-wrap">
            <span
              className={`text-xs font-bold inline-flex items-center gap-1 ${
                gradeResult.isCorrect ? 'text-[var(--sd-success)]' : 'text-[var(--sd-error)]'
              }`}
            >
              {gradeResult.isCorrect ? (
                <>
                  <CheckCircle2 className="w-4 h-4" />
                  断句全部正确！
                </>
              ) : (
                <>
                  <XCircle className="w-4 h-4" />
                  漏断 {gradeResult.missedBreaks.length} 处 · 错断 {gradeResult.wrongBreaks.length} 处
                </>
              )}
              {gradeResult.acceptedExtraBreaks.length > 0 && '（含次要可断处，不扣分）'}
            </span>
            <span className="text-[11px] text-[var(--sd-text-muted)]">
              {[...acceptableSet].length > 0 ? '绿/命中 · 琥珀/次要可断 · 红✗错断' : '绿/命中 · 琥珀虚线漏断 · 红✗错断'}
            </span>
          </div>

          <div className="p-2.5 rounded bg-[var(--sd-surface)] border border-[var(--sd-border)] text-base font-reading font-medium text-[var(--sd-text-primary)]">
            {drill.punctuated_text}
          </div>

          {(() => {
            const tr = formatTranslationDisplay(drill.translation);
            return (
              <p className="text-sm leading-relaxed text-[var(--sd-text-primary)]">
                {tr.label}：{tr.displayText}
              </p>
            );
          })()}
        </section>
      )}
    </div>
  );
}
