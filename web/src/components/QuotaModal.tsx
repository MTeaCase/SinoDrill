import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ChevronRight, Minus, Plus, X } from 'lucide-react';

interface QuotaModalProps {
  open: boolean;
  dailyNewLimit: number;
  dailyReviewLimit: number;
  dailyMixedExamPerMode: number;
  onSave: (values: {
    dailyNewLimit: number;
    dailyReviewLimit: number;
    dailyMixedExamPerMode: number;
  }) => void;
  onClose: () => void;
}

const NEW_PRESETS = [10, 15, 20, 30];

export function QuotaModal({
  open,
  dailyNewLimit,
  dailyReviewLimit,
  dailyMixedExamPerMode,
  onSave,
  onClose,
}: QuotaModalProps) {
  const [newLimit, setNewLimit] = useState(dailyNewLimit);
  const [reviewLimit, setReviewLimit] = useState(dailyReviewLimit);
  const [mixedPerMode, setMixedPerMode] = useState(dailyMixedExamPerMode);

  useEffect(() => {
    if (open) {
      setNewLimit(dailyNewLimit);
      setReviewLimit(dailyReviewLimit);
      setMixedPerMode(dailyMixedExamPerMode);
    }
  }, [open, dailyNewLimit, dailyReviewLimit, dailyMixedExamPerMode]);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onClose]);

  if (!open) return null;

  const clamp = (val: number, min: number, max: number) => Math.max(min, Math.min(max, val));

  return (
    <div
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-[var(--sd-scrim)] p-0 sm:p-4"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-label="调整每日学习配额"
        className="w-full sm:max-w-md bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 space-y-5"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between">
          <h3 className="text-base font-bold">调整每日学习配额</h3>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭弹窗"
            className="p-1.5 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Daily new limit */}
        <div className="space-y-2.5">
          <div className="flex items-center justify-between">
            <span className="text-sm font-medium">每日新学上限</span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                aria-label="减少每日新学"
                onClick={() => setNewLimit((v) => clamp(v - 5, 1, 200))}
                className="w-8 h-8 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/50"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                <Minus className="w-3.5 h-3.5" />
              </button>
              <span className="w-10 text-center text-sm font-bold tabular-nums">{newLimit}</span>
              <button
                type="button"
                aria-label="增加每日新学"
                onClick={() => setNewLimit((v) => clamp(v + 5, 1, 200))}
                className="w-8 h-8 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/50"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                <Plus className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>
          <div className="grid grid-cols-4 gap-2">
            {NEW_PRESETS.map((p) => (
              <button
                key={p}
                type="button"
                onClick={() => setNewLimit(p)}
                className={`py-1.5 text-xs tabular-nums transition-colors ${
                  newLimit === p
                    ? 'bg-[var(--sd-surface-elevated)] text-[var(--sd-text-primary)] border border-[var(--sd-primary)] font-semibold'
                    : 'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-secondary)] border border-[var(--sd-divider)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                {p} 词
              </button>
            ))}
          </div>
        </div>

        {/* Daily review limit */}
        <div className="flex items-center justify-between pt-3 border-t border-[var(--sd-divider)]">
          <div>
            <div className="text-sm font-medium">每日复习上限</div>
            <div className="text-[11px] text-[var(--sd-text-muted)]">优先安排到期的旧词复习</div>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              aria-label="减少每日复习"
              onClick={() => setReviewLimit((v) => clamp(v - 10, 10, 500))}
              className="w-8 h-8 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/50"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Minus className="w-3.5 h-3.5" />
            </button>
            <span className="w-10 text-center text-sm font-bold tabular-nums">{reviewLimit}</span>
            <button
              type="button"
              aria-label="增加每日复习"
              onClick={() => setReviewLimit((v) => clamp(v + 10, 10, 500))}
              className="w-8 h-8 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/50"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Plus className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>

        {/* Daily mixed exam drills per mode */}
        <div className="flex items-center justify-between pt-3 border-t border-[var(--sd-divider)]">
          <div>
            <div className="text-sm font-medium">每项大题穿插数量</div>
            <div className="text-[11px] text-[var(--sd-text-muted)]">综合模式下每项勾选专项的题量</div>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              aria-label="减少大题穿插数量"
              onClick={() => setMixedPerMode((v) => clamp(v - 1, 1, 15))}
              className="w-8 h-8 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/50"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Minus className="w-3.5 h-3.5" />
            </button>
            <span className="w-10 text-center text-sm font-bold tabular-nums">{mixedPerMode}</span>
            <button
              type="button"
              aria-label="增加大题穿插数量"
              onClick={() => setMixedPerMode((v) => clamp(v + 1, 1, 15))}
              className="w-8 h-8 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/50"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Plus className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>

        <div className="flex items-center justify-between pt-2">
          <Link
            to="/me"
            onClick={onClose}
            className="inline-flex items-center gap-0.5 text-xs text-[var(--sd-text-secondary)] hover:text-[var(--sd-primary)]"
          >
            更多设置
            <ChevronRight className="w-3.5 h-3.5" />
          </Link>
          <button
            type="button"
            onClick={() => {
              onSave({
                dailyNewLimit: newLimit,
                dailyReviewLimit: reviewLimit,
                dailyMixedExamPerMode: mixedPerMode,
              });
              onClose();
            }}
            className="px-5 py-2 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            保存
          </button>
        </div>
      </div>
    </div>
  );
}
