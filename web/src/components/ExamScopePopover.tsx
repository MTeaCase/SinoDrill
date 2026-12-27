import { useEffect } from 'react';
import { X } from 'lucide-react';
import {
  CULTURE_CATEGORIES_ORDER,
  getCultureCategoryLabel,
  getTextbookShortLabel,
  JUNIOR_VOLUMES,
  SENIOR_VOLUMES,
} from '@/core/labels';
import type { ExamScopePref, ExamScopeStage } from '@/types/contracts';

interface ExamScopePopoverProps {
  open: boolean;
  mode: 'punctuation_drill' | 'dictation_drill' | 'translation_drill' | 'culture_drill';
  value: ExamScopePref;
  activeWordbookStage: 'junior' | 'senior' | 'all';
  onChange: (next: ExamScopePref) => void;
  onClose: () => void;
}

const MODE_TITLES: Record<ExamScopePopoverProps['mode'], string> = {
  punctuation_drill: '文言断句练习范围',
  dictation_drill: '名句默写练习范围',
  translation_drill: '句子翻译练习范围',
  culture_drill: '文化常识练习范围',
};

export function ExamScopePopover({
  open,
  mode,
  value,
  activeWordbookStage,
  onChange,
  onClose,
}: ExamScopePopoverProps) {
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onClose]);

  if (!open) return null;

  const autoStageLabel =
    activeWordbookStage === 'junior'
      ? '跟随当前词书（初中）'
      : activeWordbookStage === 'senior'
        ? '跟随当前词书（高中）'
        : '跟随当前词书';

  const effectiveStage =
    value.stage === 'auto'
      ? activeWordbookStage === 'junior' || activeWordbookStage === 'senior'
        ? activeWordbookStage
        : 'all'
      : value.stage;

  const stageOptions: Array<{ id: ExamScopeStage; label: string }> = [
    { id: 'auto', label: autoStageLabel },
    { id: 'junior', label: '初中' },
    { id: 'senior', label: '高中' },
    { id: 'all', label: '全部学段' },
  ];

  const volumeChoices =
    effectiveStage === 'junior'
      ? [...JUNIOR_VOLUMES]
      : effectiveStage === 'senior'
        ? [...SENIOR_VOLUMES]
        : [...JUNIOR_VOLUMES, ...SENIOR_VOLUMES];

  const activePillClass =
    'bg-[var(--sd-surface-elevated)] text-[var(--sd-text-primary)] border border-[var(--sd-primary)] font-semibold';
  const idlePillClass =
    'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-secondary)] border border-[var(--sd-divider)] hover:border-[var(--sd-border)]';

  return (
    <div
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-[var(--sd-scrim)] p-0 sm:p-4"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-label={MODE_TITLES[mode]}
        className="w-full sm:max-w-md bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 sm:p-5 space-y-4 max-h-[82vh] overflow-y-auto"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-base font-bold">{MODE_TITLES[mode]}</h3>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭范围选择"
            className="p-1.5 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Stage selector */}
        <div className="space-y-2">
          <div className="text-xs font-semibold text-[var(--sd-text-muted)]">第一步：选择学段</div>
          <div className="flex flex-wrap gap-2">
            {stageOptions.map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() =>
                  onChange({
                    ...value,
                    stage: opt.id,
                    scope:
                      value.scope.startsWith('cat:') ||
                      value.scope === 'all' ||
                      value.scope === 'textbook_all' ||
                      value.scope === 'extracurricular'
                        ? value.scope
                        : 'all',
                  })
                }
                className={`px-3 py-1.5 text-xs transition-colors ${
                  value.stage === opt.id ? activePillClass : idlePillClass
                }`}
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>

        {/* Scope / Volume / Category selector */}
        <div className="space-y-2">
          <div className="text-xs font-semibold text-[var(--sd-text-muted)]">
            {mode === 'culture_drill' ? '第二步：选择专题' : '第二步：选择分册或来源'}
          </div>
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => onChange({ ...value, scope: 'all' })}
              className={`px-3 py-1.5 text-xs transition-colors ${
                value.scope === 'all' ? activePillClass : idlePillClass
              }`}
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              全部范围
            </button>
            <button
              type="button"
              onClick={() => onChange({ ...value, scope: 'textbook_all' })}
              className={`px-3 py-1.5 text-xs transition-colors ${
                value.scope === 'textbook_all' ? activePillClass : idlePillClass
              }`}
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              课内全册
            </button>
            {mode !== 'dictation_drill' && (
              <button
                type="button"
                onClick={() => onChange({ ...value, scope: 'extracurricular' })}
                className={`px-3 py-1.5 text-xs transition-colors ${
                  value.scope === 'extracurricular' ? activePillClass : idlePillClass
                }`}
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                课外迁移
              </button>
            )}
          </div>

          {mode === 'culture_drill' ? (
            <div className="flex flex-wrap gap-2 pt-1">
              {CULTURE_CATEGORIES_ORDER.map((cat) => {
                const scopeKey = `cat:${cat}`;
                return (
                  <button
                    key={cat}
                    type="button"
                    onClick={() => onChange({ ...value, scope: scopeKey })}
                    className={`px-3 py-1.5 text-xs transition-colors ${
                      value.scope === scopeKey ? activePillClass : idlePillClass
                    }`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    {getCultureCategoryLabel(cat)}
                  </button>
                );
              })}
            </div>
          ) : (
            <div className="flex flex-wrap gap-2 pt-1">
              {volumeChoices.map((vol) => (
                <button
                  key={vol}
                  type="button"
                  onClick={() => onChange({ ...value, scope: vol })}
                  className={`px-3 py-1.5 text-xs transition-colors ${
                    value.scope === vol ? activePillClass : idlePillClass
                  }`}
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  {getTextbookShortLabel(vol)}
                </button>
              ))}
            </div>
          )}
        </div>

        {/* Genre selector for dictation */}
        {mode === 'dictation_drill' && (
          <div className="space-y-2 pt-1 border-t border-[var(--sd-divider)]">
            <div className="text-xs font-semibold text-[var(--sd-text-muted)]">体裁筛选</div>
            <div className="flex flex-wrap gap-2">
              {(
                [
                  { id: 'all', label: '全部' },
                  { id: 'prose', label: '文言文' },
                  { id: 'poetry', label: '古诗词' },
                ] as const
              ).map((g) => (
                <button
                  key={g.id}
                  type="button"
                  onClick={() => onChange({ ...value, genre: g.id })}
                  className={`px-3 py-1.5 text-xs transition-colors ${
                    (value.genre ?? 'all') === g.id ? activePillClass : idlePillClass
                  }`}
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  {g.label}
                </button>
              ))}
            </div>
          </div>
        )}

        <button
          type="button"
          onClick={onClose}
          className="w-full py-2.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          确定
        </button>
      </div>
    </div>
  );
}
