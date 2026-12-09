import { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { Bookmark, CheckCircle2, Clock, Settings, TrendingUp } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { isMastered } from '@/core/fsrs';
import { db } from '@/db/schema';

export function StatsPage() {
  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);
  const drillStates = useLiveQuery(() => db.drill_states.toArray(), []);
  const reviewLogs = useLiveQuery(() => db.review_logs.toArray(), []);
  const bookmarks = useLiveQuery(() => db.bookmarks.toArray(), []);
  const entries = useLiveQuery(() => db.entries.toArray(), []);
  const totalSenses = useLiveQuery(() => db.senses.count(), []);

  const entryMap = useMemo(
    () => new Map((entries ?? []).map((e) => [e.entry_id, e])),
    [entries]
  );

  const stats = useMemo(() => {
    const masteredSenses = (senseStates ?? []).filter((s) => isMastered(s.state, s.stability)).length;
    const masteredDrills = (drillStates ?? []).filter((d) => isMastered(d.state, d.stability)).length;
    const logs = reviewLogs ?? [];
    const correctCount = logs.filter((l) => l.is_correct).length;
    const accuracy = logs.length > 0 ? Math.round((correctCount / logs.length) * 100) : 0;

    // 7-day activity count
    const days: Array<{ label: string; count: number }> = [];
    for (let i = 6; i >= 0; i -= 1) {
      const d = new Date();
      d.setDate(d.getDate() - i);
      const dayPrefix = d.toISOString().slice(0, 10);
      const count = logs.filter((l) => l.reviewed_at.startsWith(dayPrefix)).length;
      days.push({
        label: `${d.getMonth() + 1}/${d.getDate()}`,
        count,
      });
    }
    const maxCount = Math.max(1, ...days.map((d) => d.count));

    return { masteredSenses, masteredDrills, totalLogs: logs.length, accuracy, days, maxCount };
  }, [senseStates, drillStates, reviewLogs]);

  return (
    <AppShell>
      <header className="px-4 pt-4 pb-3 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <h1 className="text-lg font-bold font-reading">学习统计与收藏夹</h1>
        <Link
          to="/settings"
          className="inline-flex items-center gap-1 px-3 py-1.5 text-xs border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-text-secondary)]"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          <Settings className="w-3.5 h-3.5" />
          设置 / 备份
        </Link>
      </header>

      <main className="px-4 py-4 space-y-5">
        {/* Metric Cards */}
        <section className="grid grid-cols-3 gap-2.5">
          <div
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-1 text-xs text-[var(--sd-text-muted)]">
              <CheckCircle2 className="w-3.5 h-3.5 text-[var(--sd-success)]" />
              已掌握义项
            </div>
            <div className="text-2xl font-bold tabular-nums mt-1 text-[var(--sd-success)]">
              {stats.masteredSenses}
              <span className="text-xs font-normal text-[var(--sd-text-muted)]">
                /{totalSenses ?? 0}
              </span>
            </div>
          </div>

          <div
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-1 text-xs text-[var(--sd-text-muted)]">
              <TrendingUp className="w-3.5 h-3.5 text-[var(--sd-primary)]" />
              综合正确率
            </div>
            <div className="text-2xl font-bold tabular-nums mt-1 text-[var(--sd-primary)]">
              {stats.accuracy}%
            </div>
          </div>

          <div
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-1 text-xs text-[var(--sd-text-muted)]">
              <Clock className="w-3.5 h-3.5 text-[var(--sd-secondary)]" />
              总复习次数
            </div>
            <div className="text-2xl font-bold tabular-nums mt-1">{stats.totalLogs}</div>
          </div>
        </section>

        {/* 7-day Bar Chart */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <h2 className="text-sm font-semibold">近 7 日刷题量（UTC 日期统计）</h2>
          <div className="grid grid-cols-7 gap-2 items-end h-28 pt-2">
            {stats.days.map((d) => {
              const hPct = Math.round((d.count / stats.maxCount) * 100);
              return (
                <div key={d.label} className="flex flex-col items-center gap-1 h-full justify-end">
                  <span className="text-[10px] tabular-nums text-[var(--sd-text-muted)]">
                    {d.count}
                  </span>
                  <div className="w-full max-w-[28px] bg-[var(--sd-surface-variant)] rounded-t flex-1 flex items-end overflow-hidden">
                    <div
                      className="w-full bg-[var(--sd-primary)] rounded-t transition-all"
                      style={{ height: `${Math.max(d.count > 0 ? 12 : 4, hPct)}%` }}
                    />
                  </div>
                  <span className="text-[10px] tabular-nums text-[var(--sd-text-muted)]">
                    {d.label}
                  </span>
                </div>
              );
            })}
          </div>
        </section>

        {/* Bookmarks */}
        <section className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold flex items-center gap-1.5">
              <Bookmark className="w-4 h-4 text-[var(--sd-accent-seal)]" />
              疑难收藏夹（{bookmarks?.length ?? 0}）
            </h2>
          </div>

          {bookmarks && bookmarks.length > 0 ? (
            <div className="space-y-2">
              {bookmarks.map((bm) => {
                const entry = bm.target_type === 'entry' ? entryMap.get(bm.target_id) : undefined;
                const href =
                  bm.target_type === 'entry'
                    ? `/lexicon/${bm.target_id}`
                    : bm.target_type === 'passage'
                      ? `/passages/${bm.target_id}`
                      : undefined;
                return (
                  <div
                    key={`${bm.target_type}:${bm.target_id}`}
                    className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 flex items-center justify-between gap-3"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <div className="min-w-0">
                      <div className="text-sm font-medium">
                        {entry ? `词条「${entry.char}」` : `${bm.target_type}: ${bm.target_id}`}
                      </div>
                      <div className="text-xs text-[var(--sd-text-muted)]">
                        收藏于 {new Date(bm.created_at).toLocaleDateString('zh-CN')}
                      </div>
                    </div>
                    {href && (
                      <Link
                        to={href}
                        className="text-xs font-semibold text-[var(--sd-primary)] hover:underline shrink-0"
                      >
                        查看
                      </Link>
                    )}
                  </div>
                );
              })}
            </div>
          ) : (
            <div className="text-xs text-[var(--sd-text-muted)] py-4 text-center bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-lg">
              暂无收藏记录，刷题或阅读课文时点击右上角书签即可加入疑难本。
            </div>
          )}
        </section>
      </main>
    </AppShell>
  );
}
