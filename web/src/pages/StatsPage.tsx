import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  AlertCircle,
  Bookmark,
  CheckCircle2,
  ChevronRight,
  Clock,
  Play,
  Settings,
  TrendingUp,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { isMastered } from '@/core/fsrs';
import { getGrammarTagLabel } from '@/core/labels';
import {
  loadMistakeNotebookData,
  matchesMistakeCategory,
  type MistakeFilterCategory,
} from '@/db/queries';
import { db } from '@/db/schema';
import type { ExerciseMode } from '@/types/contracts';

const MODE_DISPLAY_LABELS: Record<ExerciseMode, string> = {
  context_choice: '语境四选一',
  same_char_compare: '同字辨析',
  grammar_drill: '虚词语法',
  punctuation_drill: '文言断句',
  dictation_drill: '名句默写',
};

export function StatsPage() {
  const navigate = useNavigate();
  const [mistakeTab, setMistakeTab] = useState<'active' | 'resolved'>('active');
  const [modeFilter, setModeFilter] = useState<MistakeFilterCategory>('all');

  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);
  const drillStates = useLiveQuery(() => db.drill_states.toArray(), []);
  const reviewLogs = useLiveQuery(() => db.review_logs.toArray(), []);
  const bookmarks = useLiveQuery(() => db.bookmarks.toArray(), []);
  const entries = useLiveQuery(() => db.entries.toArray(), []);
  const totalSenses = useLiveQuery(() => db.senses.count(), []);
  const mistakeData = useLiveQuery(() => loadMistakeNotebookData(), []);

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

  const filteredMistakes = useMemo(() => {
    return (mistakeData?.items ?? []).filter((item) => {
      if (mistakeTab === 'active' && !item.active) return false;
      if (mistakeTab === 'resolved' && item.status !== 'resolved') return false;
      return matchesMistakeCategory(item.exerciseMode, modeFilter);
    });
  }, [mistakeData?.items, mistakeTab, modeFilter]);

  const activeRetestCount = useMemo(
    () =>
      (mistakeData?.items ?? []).filter(
        (item) => item.active && matchesMistakeCategory(item.exerciseMode, modeFilter)
      ).length,
    [mistakeData?.items, modeFilter]
  );

  return (
    <AppShell>
      <header className="px-4 pt-4 pb-3 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <h1 className="text-lg font-bold font-reading">学习统计与错题诊断</h1>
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

        {/* Unified Error Diagnosis & Mistake Notebook (v1.2) */}
        <section
          id="mistakes"
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-4"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
          aria-label="错因诊断与统一错题本"
        >
          <div className="flex items-start justify-between gap-2 flex-wrap">
            <div>
              <h2 className="text-sm font-bold flex items-center gap-1.5">
                <AlertCircle className="w-4 h-4 text-[var(--sd-error)]" />
                统一错题本与错因诊断
              </h2>
              <p className="text-xs text-[var(--sd-text-muted)] mt-0.5">
                未消除 {mistakeData?.diagnosis.activeCount ?? 0} 题 · 已攻克{' '}
                {mistakeData?.diagnosis.resolvedCount ?? 0} 题（提示答对仅记 Hard，需 Good/Easy 才消除）
              </p>
            </div>
            <button
              type="button"
              disabled={activeRetestCount === 0}
              onClick={() => navigate(`/study?mode=mistakes&filter=${modeFilter}`)}
              className="min-h-[38px] px-3.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold rounded-lg inline-flex items-center gap-1.5 disabled:opacity-45"
            >
              <Play className="w-3.5 h-3.5" />
              一键重练错题（{activeRetestCount}）
            </button>
          </div>

          {/* Error Diagnosis breakdown */}
          {mistakeData && mistakeData.diagnosis.activeCount > 0 && (
            <div className="p-3 bg-[var(--sd-surface-variant)]/60 rounded-lg space-y-2.5">
              <div className="text-xs font-semibold text-[var(--sd-text-secondary)]">
                活跃错题题型分布
              </div>
              <div className="flex flex-wrap gap-1.5">
                {(Object.entries(mistakeData.diagnosis.modeCounts) as Array<[ExerciseMode, number]>)
                  .filter(([, cnt]) => cnt > 0)
                  .map(([mode, cnt]) => (
                    <span
                      key={mode}
                      className="px-2 py-0.5 text-[11px] bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded text-[var(--sd-text-primary)] tabular-nums"
                    >
                      {MODE_DISPLAY_LABELS[mode]}：{cnt}
                    </span>
                  ))}
              </div>

              {mistakeData.diagnosis.weakGrammarTags.length > 0 && (
                <div className="space-y-1">
                  <div className="text-[11px] font-medium text-[var(--sd-text-muted)]">
                    薄弱语法 / 考纲标签
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {mistakeData.diagnosis.weakGrammarTags.map((item) => (
                      <span
                        key={item.tag}
                        className="px-2 py-0.5 text-[11px] bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)] rounded tabular-nums"
                      >
                        {getGrammarTagLabel(item.tag)} ×{item.count}
                      </span>
                    ))}
                  </div>
                </div>
              )}

              {mistakeData.diagnosis.missedErrorProneBlanks.length > 0 && (
                <div className="space-y-1">
                  <div className="text-[11px] font-medium text-[var(--sd-text-muted)]">
                    高频默写易错字
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {mistakeData.diagnosis.missedErrorProneBlanks.map((b, idx) => (
                      <span
                        key={`${b.char}-${idx}`}
                        title={b.tip}
                        className="px-2 py-0.5 text-[11px] bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded"
                      >
                        「{b.char}」（《{b.work}》）
                      </span>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}

          {/* Status tabs: active vs resolved */}
          <div className="flex items-center justify-between gap-2 flex-wrap">
            <div className="inline-flex bg-[var(--sd-surface-variant)] p-0.5 rounded-lg border border-[var(--sd-border)]">
              <button
                type="button"
                onClick={() => setMistakeTab('active')}
                className={`px-3 py-1 text-xs rounded-md font-medium ${
                  mistakeTab === 'active'
                    ? 'bg-[var(--sd-surface)] text-[var(--sd-error)] font-semibold shadow-sm'
                    : 'text-[var(--sd-text-secondary)]'
                }`}
              >
                未消除（{mistakeData?.diagnosis.activeCount ?? 0}）
              </button>
              <button
                type="button"
                onClick={() => setMistakeTab('resolved')}
                className={`px-3 py-1 text-xs rounded-md font-medium ${
                  mistakeTab === 'resolved'
                    ? 'bg-[var(--sd-surface)] text-[var(--sd-success)] font-semibold shadow-sm'
                    : 'text-[var(--sd-text-secondary)]'
                }`}
              >
                已攻克（{mistakeData?.diagnosis.resolvedCount ?? 0}）
              </button>
            </div>

            <div className="flex gap-1 flex-wrap">
              {(
                [
                  { key: 'all', label: '全部' },
                  { key: 'vocab', label: '实词' },
                  { key: 'grammar', label: '虚词语法' },
                  { key: 'punctuation', label: '断句' },
                  { key: 'dictation', label: '默写' },
                ] as const
              ).map((f) => (
                <button
                  key={f.key}
                  type="button"
                  onClick={() => setModeFilter(f.key)}
                  className={`px-2 py-1 text-[11px] rounded-full border ${
                    modeFilter === f.key
                      ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40 font-semibold'
                      : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                  }`}
                >
                  {f.label}
                </button>
              ))}
            </div>
          </div>

          {/* Mistake List */}
          {filteredMistakes.length > 0 ? (
            <div className="space-y-2 max-h-[340px] overflow-y-auto pr-0.5">
              {filteredMistakes.slice(0, 40).map((item) => (
                <div
                  key={`${item.targetType}:${item.targetId}`}
                  className="p-3 border border-[var(--sd-border)] rounded-lg flex items-start justify-between gap-2.5 bg-[var(--sd-background)]/40"
                >
                  <div className="min-w-0 space-y-1">
                    <div className="flex items-center gap-1.5 flex-wrap">
                      <span className="px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] rounded">
                        {MODE_DISPLAY_LABELS[item.exerciseMode]}
                      </span>
                      <span className="text-[11px] tabular-nums text-[var(--sd-text-muted)]">
                        错 {item.wrongCount} 次 · Lapses {item.lapses}
                      </span>
                    </div>
                    <div className="text-sm font-medium text-[var(--sd-text-primary)] line-clamp-2">
                      {item.title}
                    </div>
                    {item.subtitle && (
                      <div className="text-xs text-[var(--sd-text-secondary)] truncate">
                        {item.subtitle}
                      </div>
                    )}
                  </div>

                  {item.entryId && (
                    <Link
                      to={`/lexicon/${item.entryId}`}
                      className="text-xs font-semibold text-[var(--sd-primary)] shrink-0 hover:underline"
                    >
                      字源
                    </Link>
                  )}
                </div>
              ))}
            </div>
          ) : (
            <div className="text-xs text-[var(--sd-text-muted)] py-4 text-center border border-dashed border-[var(--sd-border)] rounded-lg">
              {mistakeTab === 'active'
                ? '当前筛选范围内暂无活跃错题，继续保持！'
                : '当前筛选范围内暂无已攻克错题记录。'}
            </div>
          )}
        </section>

        {/* Bookmarks Preview & Manager Link */}
        <section className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold flex items-center gap-1.5">
              <Bookmark className="w-4 h-4 text-[var(--sd-accent-seal)]" />
              生词收藏夹（{bookmarks?.length ?? 0}）
            </h2>
            <Link
              to="/bookmarks"
              className="text-xs font-semibold text-[var(--sd-primary)] inline-flex items-center gap-0.5 hover:underline"
            >
              管理全部与专练
              <ChevronRight className="w-3.5 h-3.5" />
            </Link>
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
