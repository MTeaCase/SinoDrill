import { useCallback, useEffect, useMemo, useState, type MutableRefObject } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  HelpCircle,
  Keyboard,
  LayoutGrid,
  Volume2,
  XCircle,
} from 'lucide-react';
import type { ExternalDrillSubmitMeta } from '@/components/PunctuationDrillCard';
import { RubySentence } from '@/components/RubySentence';
import {
  buildBlindDictationSlotsHint,
  computeBlindWriteDiff,
  gradeBlankTileDictation,
  type BlindWriteDiffResult,
} from '@/core/examDrills';
import { deterministicShuffleStrings } from '@/core/examScope';
import type { NumericRating } from '@/core/fsrs';
import { formatTranslationDisplay } from '@/core/labels';
import type { DictationDrill } from '@/types/contracts';

export type DictationSubMode = 'blank_tiles' | 'blind_write';

function maskSpoilerCharsFromTip(tip: string, hiddenChars: string[]): string {
  let out = tip;
  for (const ch of hiddenChars) {
    if (!ch) continue;
    out = out.split(ch).join('□');
  }
  return out;
}

interface DictationDrillCardProps {
  drill: DictationDrill;
  subMode: DictationSubMode;
  onSubModeChange: (mode: DictationSubMode) => void;
  showPinyin: boolean;
  onTogglePinyin: () => void;
  isSpeaking: boolean;
  onPlayTts: (text: string, ttsText: string, audioKey: string) => void;
  hasSubmitted: boolean;
  getElapsedMs: () => number;
  onHintUsed: () => void;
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

export function DictationDrillCard({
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
  hideInternalSubmit = false,
  submitRef,
  hintRef,
  onSubmitMetaChange,
  onSubmitGrade,
}: DictationDrillCardProps) {
  const [usedHint, setUsedHint] = useState(false);

  // Sub-mode 5A state: blank tiles
  const [filledBlanks, setFilledBlanks] = useState<Array<string | null>>([]);
  const [activeBlankIdx, setActiveBlankIdx] = useState(0);
  const [blankResult, setBlankResult] = useState<{
    wrongCount: number;
    isCorrect: boolean;
  } | null>(null);

  // Sub-mode 5B state: full-sentence blind write
  const [userInput, setUserInput] = useState('');
  const [diffResult, setDiffResult] = useState<BlindWriteDiffResult | null>(null);

  const hasPinyinData = drill.context_pinyin.length > 0;

  const blankOptions = useMemo(
    () =>
      drill.error_prone_blanks.map((b, idx) =>
        deterministicShuffleStrings(
          Array.from(new Set([b.char, ...b.distractors])),
          `${drill.drill_id}:${idx}`
        )
      ),
    [drill.drill_id, drill.error_prone_blanks]
  );

  useEffect(() => {
    setUsedHint(false);
    setFilledBlanks(new Array<string | null>(drill.error_prone_blanks.length).fill(null));
    setActiveBlankIdx(0);
    setBlankResult(null);
    setUserInput('');
    setDiffResult(null);
  }, [drill.drill_id, drill.error_prone_blanks.length]);

  const quoteChars = useMemo(() => Array.from(drill.quote_text), [drill.quote_text]);

  // Build segments splitting quote_text by error_prone_blanks spans (Unicode code-point safe)
  const quoteSegments = useMemo(() => {
    const sorted = drill.error_prone_blanks
      .map((blank, blankIdx) => ({ blank, blankIdx }))
      .sort((a, b) => a.blank.span[0] - b.blank.span[0]);

    const segs: Array<
      | { kind: 'text'; text: string; key: string }
      | { kind: 'blank'; blankIdx: number; key: string }
    > = [];
    let cursor = 0;
    for (const item of sorted) {
      const [start, end] = item.blank.span;
      if (start > cursor) {
        segs.push({
          kind: 'text',
          text: quoteChars.slice(cursor, start).join(''),
          key: `t_${cursor}_${start}`,
        });
      }
      segs.push({
        kind: 'blank',
        blankIdx: item.blankIdx,
        key: `b_${item.blankIdx}`,
      });
      cursor = Math.max(cursor, end);
    }
    if (cursor < quoteChars.length) {
      segs.push({
        kind: 'text',
        text: quoteChars.slice(cursor).join(''),
        key: `t_${cursor}_end`,
      });
    }
    return segs;
  }, [drill.error_prone_blanks, quoteChars]);

  const firstCharHints = useMemo(
    () => buildBlindDictationSlotsHint(drill.quote_text),
    [drill.quote_text]
  );

  const handleTriggerHint = useCallback(() => {
    if (hasSubmitted || usedHint) return;
    setUsedHint(true);
    onHintUsed();
  }, [hasSubmitted, usedHint, onHintUsed]);

  const handleSelectTile = (opt: string) => {
    if (hasSubmitted) return;
    const next = [...filledBlanks];
    next[activeBlankIdx] = opt;
    setFilledBlanks(next);

    // Move focus to next empty blank
    const nextEmpty = next.findIndex((val, i) => i > activeBlankIdx && val === null);
    if (nextEmpty !== -1) {
      setActiveBlankIdx(nextEmpty);
    } else {
      const firstEmpty = next.findIndex((val) => val === null);
      if (firstEmpty !== -1) setActiveBlankIdx(firstEmpty);
    }
  };

  const handleSubmitBlanks = useCallback(() => {
    if (hasSubmitted) return;
    let wrongCount = 0;
    drill.error_prone_blanks.forEach((blank, idx) => {
      if (filledBlanks[idx] !== blank.char) {
        wrongCount += 1;
      }
    });
    const graded = gradeBlankTileDictation({
      totalBlanks: drill.error_prone_blanks.length,
      wrongBlankCount: wrongCount,
      usedHint,
      elapsedMs: getElapsedMs(),
    });
    setBlankResult({ wrongCount, isCorrect: graded.isCorrect });
    onSubmitGrade({
      isCorrect: graded.isCorrect,
      rating: graded.rating,
      usedHint,
    });
  }, [hasSubmitted, drill.error_prone_blanks, filledBlanks, usedHint, getElapsedMs, onSubmitGrade]);

  const handleSubmitBlindWrite = useCallback(() => {
    if (hasSubmitted) return;
    const res = computeBlindWriteDiff({
      quoteText: drill.quote_text,
      errorProneBlanks: drill.error_prone_blanks,
      userInput,
      usedHint,
      elapsedMs: getElapsedMs(),
    });
    setDiffResult(res);
    onSubmitGrade({
      isCorrect: res.isCorrect,
      rating: res.rating,
      usedHint,
    });
  }, [hasSubmitted, drill.quote_text, drill.error_prone_blanks, userInput, usedHint, getElapsedMs, onSubmitGrade]);

  const activeBlank = drill.error_prone_blanks[activeBlankIdx];
  const allBlanksFilled =
    filledBlanks.length === drill.error_prone_blanks.length &&
    filledBlanks.every((x) => x !== null);

  useEffect(() => {
    if (submitRef) {
      submitRef.current =
        subMode === 'blank_tiles' ? handleSubmitBlanks : handleSubmitBlindWrite;
    }
  }, [submitRef, subMode, handleSubmitBlanks, handleSubmitBlindWrite]);

  useEffect(() => {
    if (hintRef) hintRef.current = handleTriggerHint;
  }, [hintRef, handleTriggerHint]);

  useEffect(() => {
    const canSubmit =
      !hasSubmitted && (subMode === 'blank_tiles' ? allBlanksFilled : userInput.trim().length > 0);
    const label = subMode === 'blind_write' ? '提交默写核对 (Ctrl+Enter)' : '提交默写核对';
    onSubmitMetaChange?.({ canSubmit, label });
  }, [hasSubmitted, subMode, allBlanksFilled, userInput, onSubmitMetaChange]);

  return (
    <div className="space-y-3">
      {/* Sub-mode switcher + genre badge */}
      <div className="flex items-center justify-between gap-2 flex-wrap">
        <div className="flex items-center gap-1.5">
          <span
            className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            名句默写 · {drill.genre === 'prose' ? '必背文言文' : '必背古诗词'}
          </span>
          <span className="text-xs text-[var(--sd-text-muted)]">
            《{drill.source.work}》
          </span>
        </div>

        <div className="inline-flex bg-[var(--sd-surface-variant)] p-0.5 rounded-lg border border-[var(--sd-border)]">
          <button
            type="button"
            disabled={hasSubmitted}
            onClick={() => onSubModeChange('blank_tiles')}
            className={`px-2.5 py-1 text-xs font-medium rounded-md border inline-flex items-center gap-1 transition-all ${
              subMode === 'blank_tiles'
                ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-primary)] shadow-sm font-semibold'
                : 'border-transparent text-[var(--sd-text-secondary)]'
            }`}
          >
            <LayoutGrid className="w-3.5 h-3.5" />
            易错字挖空
          </button>
          <button
            type="button"
            disabled={hasSubmitted}
            onClick={() => onSubModeChange('blind_write')}
            className={`px-2.5 py-1 text-xs font-medium rounded-md border inline-flex items-center gap-1 transition-all ${
              subMode === 'blind_write'
                ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-primary)] shadow-sm font-semibold'
                : 'border-transparent text-[var(--sd-text-secondary)]'
            }`}
          >
            <Keyboard className="w-3.5 h-3.5" />
            全句盲写
          </button>
        </div>
      </div>

      {/* Scenario Prompt Card */}
      <section
        className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 sm:p-5 space-y-3"
        style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
      >
        <p className="text-sm sm:text-[15px] leading-relaxed font-medium text-[var(--sd-text-primary)]">
          {drill.scenario_prompt}
        </p>
        <p className="text-xs text-[var(--sd-text-muted)]">
          {drill.source.dynasty ? `${drill.source.dynasty} · ` : ''}
          {drill.source.author ? `${drill.source.author} ` : ''}《{drill.source.work}》
        </p>

        {/* Sub-Mode 5A: Blank Tiles */}
        {subMode === 'blank_tiles' && (
          <div className="pt-2 border-t border-[var(--sd-divider)] space-y-3">
            <div className="text-[20px] sm:text-[22px] leading-[2.45] font-reading text-center py-1 break-normal">
              {quoteSegments.map((seg) => {
                if (seg.kind === 'text') {
                  return <span key={seg.key}>{seg.text}</span>;
                }
                const blank = drill.error_prone_blanks[seg.blankIdx];
                const chosen = filledBlanks[seg.blankIdx];
                const isActive = activeBlankIdx === seg.blankIdx && !hasSubmitted;
                const isRight = chosen === blank.char;

                let btnStyle =
                  'border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-[var(--sd-text-primary)]';
                if (hasSubmitted) {
                  btnStyle = isRight
                    ? 'border-[var(--sd-success)] bg-[var(--sd-success-bg)] text-[var(--sd-success)]'
                    : 'border-[var(--sd-error)] bg-[var(--sd-error-bg)] text-[var(--sd-error)]';
                } else if (isActive) {
                  btnStyle =
                    'border-[var(--sd-primary)] bg-[var(--sd-primary-container)] text-[var(--sd-primary)] ring-2 ring-[var(--sd-primary)]/25';
                } else if (chosen) {
                  btnStyle =
                    'border-[var(--sd-primary)]/50 bg-[var(--sd-surface)] text-[var(--sd-primary)]';
                }

                return (
                  <button
                    key={seg.key}
                    type="button"
                    disabled={hasSubmitted}
                    onClick={() => setActiveBlankIdx(seg.blankIdx)}
                    aria-label={`易错空位 ${seg.blankIdx + 1}`}
                    className={`inline-flex align-middle items-center justify-center min-w-[44px] h-10 px-2 mx-1 border-2 rounded-lg font-bold transition-all ${btnStyle}`}
                  >
                    {chosen ?? `①②③④⑤⑥`[seg.blankIdx]}
                  </button>
                );
              })}
            </div>

            {!hasSubmitted && activeBlank && (
              <div className="space-y-2 pt-2 border-t border-[var(--sd-divider)]">
                <div className="text-xs text-[var(--sd-text-secondary)] flex items-center justify-between">
                  <span>
                    为第 <strong className="text-[var(--sd-primary)]">{activeBlankIdx + 1}</strong> 处易错字选择正确字形：
                  </span>
                  <button
                    type="button"
                    onClick={handleTriggerHint}
                    disabled={usedHint}
                    className="inline-flex items-center gap-1 text-xs text-[var(--sd-primary)] hover:underline disabled:opacity-50"
                  >
                    <HelpCircle className="w-3.5 h-3.5" />
                    {usedHint ? '已看提示' : '字形提示'}
                  </button>
                </div>

                {usedHint && (
                  <div className="px-3 py-2 text-xs bg-[var(--sd-info-bg)] text-[var(--sd-info)] rounded-lg">
                    提示：{maskSpoilerCharsFromTip(activeBlank.tip, [activeBlank.char])}
                  </div>
                )}

                <div className="grid grid-cols-4 gap-2">
                  {(blankOptions[activeBlankIdx] ?? []).map((opt) => {
                    const selected = filledBlanks[activeBlankIdx] === opt;
                    return (
                      <button
                        key={opt}
                        type="button"
                        onClick={() => handleSelectTile(opt)}
                        className={`min-h-[48px] text-lg font-reading font-bold border rounded-xl transition-all ${
                          selected
                            ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)]'
                            : 'bg-[var(--sd-surface-variant)]/70 text-[var(--sd-text-primary)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]'
                        }`}
                      >
                        {opt}
                      </button>
                    );
                  })}
                </div>
              </div>
            )}
          </div>
        )}

        {/* Sub-Mode 5B: Full-sentence keyboard blind write */}
        {subMode === 'blind_write' && !hasSubmitted && (
          <div className="pt-2 border-t border-[var(--sd-divider)] space-y-2.5">
            <div className="flex items-center justify-between gap-2 text-xs text-[var(--sd-text-muted)]">
              <span>全句盲写（忽略标点 · Ctrl/⌘+Enter 提交）</span>
              <button
                type="button"
                onClick={handleTriggerHint}
                disabled={usedHint}
                className="inline-flex items-center gap-1 text-xs text-[var(--sd-primary)] hover:underline disabled:opacity-50 shrink-0"
              >
                <HelpCircle className="w-3.5 h-3.5" />
                {usedHint ? '已看提示' : '句首/字数提示'}
              </button>
            </div>

            {usedHint && (
              <div className="px-3 py-2 text-xs bg-[var(--sd-info-bg)] text-[var(--sd-info)] rounded-lg space-y-1">
                <div className="font-reading tracking-wide">句首字格：{firstCharHints}</div>
                {drill.error_prone_blanks.map((b, idx) => (
                  <div key={idx}>
                    • 易错点 {idx + 1}：
                    {maskSpoilerCharsFromTip(
                      b.tip,
                      drill.error_prone_blanks.map((x) => x.char)
                    )}
                  </div>
                ))}
              </div>
            )}

            <textarea
              rows={3}
              value={userInput}
              onChange={(e) => setUserInput(e.target.value)}
              onKeyDown={(e) => {
                if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' && userInput.trim().length > 0) {
                  e.preventDefault();
                  handleSubmitBlindWrite();
                }
              }}
              placeholder="在此输入完整默写名句（Ctrl/⌘+Enter 提交核对）…"
              aria-label="全句默写输入框"
              className="w-full p-3 text-base font-reading bg-[var(--sd-surface-variant)]/60 border border-[var(--sd-border)] rounded-xl focus:outline-none focus:border-[var(--sd-primary)]"
            />
          </div>
        )}
      </section>

      {/* Pre-answer Submit (hidden when StudyPage renders unified footer) */}
      {!hasSubmitted && !hideInternalSubmit && (
        <button
          type="button"
          onClick={() =>
            subMode === 'blank_tiles' ? handleSubmitBlanks() : handleSubmitBlindWrite()
          }
          disabled={subMode === 'blank_tiles' ? !allBlanksFilled : userInput.trim().length === 0}
          className="w-full min-h-[46px] px-5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-xl hover:opacity-95 disabled:bg-[var(--sd-surface-variant)] disabled:text-[var(--sd-text-muted)] disabled:border disabled:border-[var(--sd-border)] disabled:cursor-not-allowed transition-all"
        >
          提交默写核对
        </button>
      )}

      {/* Post-answer Review Card */}
      {hasSubmitted && (
        <section
          className={`border p-3.5 space-y-2.5 ${
            (subMode === 'blank_tiles' ? blankResult?.isCorrect : diffResult?.isCorrect)
              ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)]'
              : 'bg-[var(--sd-error-bg)]/55 border-[var(--sd-error)]'
          }`}
          style={{ borderRadius: 'var(--sd-radius-md)' }}
          aria-label="默写批改解析"
        >
          <div className="flex items-center justify-between gap-2">
            <span
              className={`text-xs font-bold inline-flex items-center gap-1 ${
                (subMode === 'blank_tiles' ? blankResult?.isCorrect : diffResult?.isCorrect)
                  ? 'text-[var(--sd-success)]'
                  : 'text-[var(--sd-error)]'
              }`}
            >
              {(subMode === 'blank_tiles' ? blankResult?.isCorrect : diffResult?.isCorrect) ? (
                <>
                  <CheckCircle2 className="w-4 h-4" />
                  默写完全正确！
                </>
              ) : (
                <>
                  <XCircle className="w-4 h-4" />
                  {subMode === 'blank_tiles'
                    ? `错填 ${blankResult?.wrongCount ?? 0} 处易错字`
                    : `共发现 ${diffResult?.editDistance ?? 0} 处字符差异`}
                </>
              )}
            </span>

            <div className="flex items-center gap-1.5">
              <button
                type="button"
                disabled={!hasPinyinData}
                onClick={onTogglePinyin}
                className="px-2.5 py-1 text-[11px] border border-[var(--sd-border)] bg-[var(--sd-surface)] rounded disabled:opacity-45"
              >
                {!hasPinyinData ? '无生僻注音' : showPinyin ? '隐藏注音' : '显示注音'}
              </button>
              <button
                type="button"
                onClick={() => onPlayTts(drill.quote_text, drill.tts_text, drill.audio_key)}
                className="px-2.5 py-1 text-xs border border-[var(--sd-border)] bg-[var(--sd-surface)] rounded inline-flex items-center gap-1"
              >
                <Volume2 className={`w-3.5 h-3.5 ${isSpeaking ? 'text-[var(--sd-primary)] animate-pulse' : ''}`} />
                朗读
              </button>
            </div>
          </div>

          {/* Blind write visual diff */}
          {subMode === 'blind_write' && diffResult && (
            <div className="space-y-2">
              {diffResult.missedErrorProneBlanks.length > 0 && (
                <div className="p-2.5 rounded bg-[var(--sd-error-bg)] border border-[var(--sd-error)]/40 text-xs text-[var(--sd-error)] flex items-start gap-2">
                  <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                  <div>
                    <span className="font-bold">
                      命中必考易错字错写：{diffResult.missedErrorProneBlanks.join('、')}
                    </span>
                    <span className="block text-[11px] mt-0.5">
                      中高考默写规定一字之差该空零分，已自动建议「重来」。
                    </span>
                  </div>
                </div>
              )}

              <div className="p-2.5 rounded bg-[var(--sd-surface)] border border-[var(--sd-border)] text-base font-reading flex flex-wrap items-center gap-1">
                {diffResult.ops.map((op, i) => {
                  if (op.op === 'equal') {
                    return <span key={i}>{op.expected}</span>;
                  }
                  if (op.op === 'substitute') {
                    return (
                      <span
                        key={i}
                        className="inline-flex items-center gap-0.5 px-1 rounded bg-[var(--sd-error-bg)] text-sm"
                      >
                        <del className="text-[var(--sd-error)]">{op.actual}</del>
                        <span className="font-bold text-[var(--sd-success)]">{op.expected}</span>
                      </span>
                    );
                  }
                  if (op.op === 'delete') {
                    return (
                      <span
                        key={i}
                        className="px-1 rounded bg-[var(--sd-warning-bg)] text-[var(--sd-warning)] font-bold underline"
                        title="漏写"
                      >
                        {op.expected}
                      </span>
                    );
                  }
                  return (
                    <del
                      key={i}
                      className="px-1 rounded bg-[var(--sd-error-bg)] text-[var(--sd-error)]"
                      title="多写"
                    >
                      {op.actual}
                    </del>
                  );
                })}
              </div>
            </div>
          )}

          {/* Canonical quote with unified RubySentence */}
          <div className="p-2.5 rounded bg-[var(--sd-surface)] border border-[var(--sd-border)] text-base font-medium leading-loose">
            <RubySentence
              text={drill.quote_text}
              contextPinyin={drill.context_pinyin}
              showPinyin={showPinyin}
            />
          </div>

          {(() => {
            const tr = formatTranslationDisplay(drill.translation);
            return (
              <p className="text-xs leading-relaxed text-[var(--sd-text-secondary)]">
                {tr.label}：{tr.displayText}
              </p>
            );
          })()}

          {/* Error-prone tips */}
          <div className="space-y-1 pt-1 border-t border-[var(--sd-divider)]">
            {drill.error_prone_blanks.map((blank, idx) => (
              <div key={idx} className="text-xs text-[var(--sd-text-primary)]">
                <strong className="text-[var(--sd-primary)]">「{blank.char}」</strong>：{blank.tip}
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}
