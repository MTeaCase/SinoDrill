import { useEffect, useState } from 'react';
import { useLiveQuery } from 'dexie-react-hooks';
import { Award, Sparkles } from 'lucide-react';
import {
  BADGE_CATEGORIES,
  computeBadgeStates,
  getSeenBadgeIds,
  markBadgesSeen,
  type ComputedBadge,
} from '@/core/badges';
import { loadBadgeMetrics } from '@/db/queries';

function accentColors(accent: ComputedBadge['accent'], unlocked: boolean) {
  if (!unlocked) {
    return {
      border: 'border-[var(--sd-divider)]',
      sealBg: 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-muted)] border-[var(--sd-divider)]',
      bar: 'bg-[var(--sd-border)]',
    };
  }
  if (accent === 'accentSeal') {
    return {
      border: 'border-[var(--sd-accent-seal)]/45',
      sealBg: 'bg-[var(--sd-accent-seal)] text-[var(--sd-on-primary)] border-[var(--sd-accent-seal)]',
      bar: 'bg-[var(--sd-accent-seal)]',
    };
  }
  if (accent === 'secondary') {
    return {
      border: 'border-[var(--sd-secondary)]/45',
      sealBg: 'bg-[var(--sd-secondary)] text-[var(--sd-on-secondary)] border-[var(--sd-secondary)]',
      bar: 'bg-[var(--sd-secondary)]',
    };
  }
  return {
    border: 'border-[var(--sd-primary)]/45',
    sealBg: 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)]',
    bar: 'bg-[var(--sd-primary)]',
  };
}

export function BadgesWallSection() {
  const [newlyUnlockedTitles, setNewlyUnlockedTitles] = useState<string[]>([]);
  const metrics = useLiveQuery(() => loadBadgeMetrics(), []);

  const evaluated = metrics ? computeBadgeStates(metrics) : null;

  useEffect(() => {
    if (!evaluated) return;
    const seen = getSeenBadgeIds();
    const fresh = evaluated.badges.filter((b) => b.unlocked && !seen.has(b.badge_id));
    if (fresh.length > 0) {
      setNewlyUnlockedTitles(fresh.map((b) => b.title));
      markBadgesSeen(Array.from(new Set([...seen, ...evaluated.unlockedIds])));
    }
  }, [evaluated?.unlockedIds.join(',')]);

  if (!evaluated) {
    return (
      <div
        className="h-32 bg-[var(--sd-surface-variant)] animate-pulse"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      />
    );
  }

  return (
    <section
      id="badges"
      className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-4"
      style={{ borderRadius: 'var(--sd-radius-lg)' }}
      aria-label="学习勋章"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Award className="w-4 h-4 text-[var(--sd-accent-seal)]" />
          <h2 className="text-sm font-bold">学习勋章</h2>
        </div>
        <span className="text-xs font-medium text-[var(--sd-text-muted)] tabular-nums">
          已点亮 {evaluated.unlockedCount} / {evaluated.totalCount}
        </span>
      </div>

      {newlyUnlockedTitles.length > 0 && (
        <div
          className="px-3 py-2 text-xs bg-[var(--sd-accent-seal)]/10 border border-[var(--sd-accent-seal)]/35 text-[var(--sd-text-primary)] flex items-center gap-2"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          <Sparkles className="w-3.5 h-3.5 text-[var(--sd-accent-seal)] shrink-0" />
          <span>
            新解锁勋章：<strong>{newlyUnlockedTitles.join('、')}</strong>
          </span>
        </div>
      )}

      <div className="space-y-4">
        {BADGE_CATEGORIES.map((cat) => {
          const items = evaluated.badges.filter((b) => b.category === cat.id);
          return (
            <div key={cat.id} className="space-y-2">
              <div className="text-[11px] font-semibold text-[var(--sd-text-muted)]">
                {cat.label}
              </div>
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
                {items.map((badge) => {
                  const colors = accentColors(badge.accent, badge.unlocked);
                  const pct = Math.round(badge.progress * 100);
                  return (
                    <div
                      key={badge.badge_id}
                      className={`p-3 border ${colors.border} bg-[var(--sd-background)]/60 flex flex-col items-center text-center gap-2 ${
                        badge.unlocked ? '' : 'opacity-75'
                      }`}
                      style={{ borderRadius: 'var(--sd-radius-md)' }}
                    >
                      <div
                        className={`w-11 h-11 border-2 flex items-center justify-center font-reading text-xs font-bold tracking-widest leading-tight ${colors.sealBg}`}
                        style={{
                          borderRadius: 'var(--sd-radius-sm)',
                          writingMode: 'horizontal-tb',
                        }}
                      >
                        <span className="max-w-[2.2em] text-center">{badge.seal_text}</span>
                      </div>
                      <div className="space-y-0.5 min-w-0 w-full">
                        <div className="text-xs font-bold truncate">{badge.title}</div>
                        <div className="text-[10px] text-[var(--sd-text-muted)] line-clamp-2 leading-snug">
                          {badge.description}
                        </div>
                      </div>
                      <div className="w-full space-y-1 mt-auto">
                        <div className="h-1 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                          <div
                            className={`h-full rounded-full ${colors.bar}`}
                            style={{ width: `${pct}%` }}
                          />
                        </div>
                        <div className="text-[10px] tabular-nums text-[var(--sd-text-muted)]">
                          {badge.unlocked
                            ? '已点亮'
                            : `${badge.currentValue} / ${badge.threshold}`}
                        </div>
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          );
        })}
      </div>
    </section>
  );
}
