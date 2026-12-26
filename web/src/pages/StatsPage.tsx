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
  TrendingUp,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { BadgesWallSection } from '@/components/BadgesWallSection';
import { formatBookmarkDisplay } from '@/core/bookmarkDisplay';
import { isMastered } from '@/core/fsrs';
import { getExerciseModeLabel, getGrammarTagLabel } from '@/core/labels';
import { computeShanghai7DayActivity } from '@/core/mistakesAndCountdown';
import {
  loadMistakeNotebookData,
  matchesMistakeCategory,
  type MistakeFilterCategory,
} from '@/db/queries';
import { db } from '@/db/schema';
import type { ExerciseMode, ReviewLogRecord } from '@/types/contracts';

/**
 * Counts actual quiz submissions, excluding `study_learn` card-study logs
 * so `totalReviews` stays consistent with accuracy and Android parity.
 */
export function countQuizReviews(logs: Pick<ReviewLogRecord, 'exercise_mode'>[]): number {
  return logs.filter((l) => l.exercise_mode !== 'study_learn').length;
}

const MODE_DISPLAY_LABELS: Record<ExerciseMode, string> = {
  context_choice: '语境选义',
  same_char_compare: '同字辨析',
  grammar_drill: '虚词与句式',
  punctuation_drill: '文言断句',
  dictation_drill: '名句默写',
  translation_drill: '句子翻译',
  culture_drill: '文化常识',
};

export function StatsPage() {
  const navigate = useNavigate();
  const [mistakeTab, setMistakeTab] = useState<'active' | 'resolved'>('active');
  const [modeFilter, setModeFilter] = useState<MistakeFilterCategory>('all');
  const [showAllMistakes, setShowAllMistakes] = useState(false);

  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);
  const drillStates = useLiveQuery(() => db.drill_states.toArray(), []);
  const reviewLogs = useLiveQuery(() => db.review_logs.toArray(), []);
  const bookmarks = useLiveQuery(() => db.bookmarks.orderBy('created_at').reverse().toArray(), []);
  const coreEntries = useLiveQuery(
    () => db.entries.filter((e) => e.wordbook_ids.length > 0).toArray(),
    []
  );
  const allEntries = useLiveQuery(() => db.entries.toArray(), []);
  const allSenses = useLiveQuery(() => db.senses.toArray(), []);
  const passages = useLiveQuery(() => db.passages.toArray(), []);
  const grammarDrills = useLiveQuery(() => db.grammar_drills.toArray(), []);
  const punctDrills = useLiveQuery(() => db.punctuation_drills.toArray(), []);
  const dictDrills = useLiveQuery(() => db.dictation_drills.toArray(), []);
  const transDrills = useLiveQuery(() => db.translation_drills.toArray(), []);
  const cultDrills = useLiveQuery(() => db.culture_drills.toArray(), []);
  const mistakeData = useLiveQuery(() => loadMistakeNotebookData(), []);

  const isHydrating =
    senseStates === undefined ||
    drillStates === undefined ||
    reviewLogs === undefined ||
    bookmarks === undefined ||
    coreEntries === undefined ||
    allSenses === undefined ||
    grammarDrills === undefined ||
    punctDrills === undefined ||
    dictDrills === undefined ||
    transDrills === undefined ||
    cultDrills === undefined ||
    mistakeData === undefined;

  const coreEntryIds = useMemo(
    () => new Set((coreEntries ?? []).map((e) => e.entry_id)),
    [coreEntries]
  );

  const coreSenses = useMemo(
    () => (allSenses ?? []).filter((s) => coreEntryIds.has(s.entry_id)),
    [allSenses, coreEntryIds]
  );

  const bookmarkMaps = useMemo(
    () => ({
      entryMap: new Map((allEntries ?? []).map((e) => [e.entry_id, e])),
      senseMap: new Map((allSenses ?? []).map((s) => [s.sense_id, s])),
      passageMap: new Map((passages ?? []).map((p) => [p.passage_id, p])),
      grammarMap: new Map((grammarDrills ?? []).map((d) => [d.drill_id, d])),
      punctMap: new Map((punctDrills ?? []).map((d) => [d.drill_id, d])),
      dictMap: new Map((dictDrills ?? []).map((d) => [d.drill_id, d])),
      transMap: new Map((transDrills ?? []).map((d) => [d.drill_id, d])),
      cultMap: new Map((cultDrills ?? []).map((d) => [d.drill_id, d])),
    }),
    [allEntries, allSenses, passages, grammarDrills, punctDrills, dictDrills, transDrills, cultDrills]
  );

  const stats = useMemo(() => {
    const coreSenseIds = new Set(coreSenses.map((s) => s.sense_id));
    const masteredSenses = (senseStates ?? []).filter(
      (s) => coreSenseIds.has(s.sense_id) && isMastered(s.state, s.stability)
    ).length;

    const drillStateMap = new Map((drillStates ?? []).map((d) => [d.drill_id, d]));
    const countMasteredDrills = (ids: string[]) =>
      ids.filter((id) => {
        const st = drillStateMap.get(id);
        return Boolean(st && isMastered(st.state, st.stability));
      }).length;

    const grammarTotal = grammarDrills?.length ?? 0;
    const grammarMastered = countMasteredDrills((grammarDrills ?? []).map((d) => d.drill_id));
    const punctTotal = punctDrills?.length ?? 0;
    const punctMastered = countMasteredDrills((punctDrills ?? []).map((d) => d.drill_id));
    const dictTotal = dictDrills?.length ?? 0;
    const dictMastered = countMasteredDrills((dictDrills ?? []).map((d) => d.drill_id));
    const transTotal = transDrills?.length ?? 0;
    const transMastered = countMasteredDrills((transDrills ?? []).map((d) => d.drill_id));
    const cultTotal = cultDrills?.length ?? 0;
    const cultMastered = countMasteredDrills((cultDrills ?? []).map((d) => d.drill_id));

    const logs = reviewLogs ?? [];
    // study_learn logs count for streak & badges, but must NOT distort quiz accuracy %
    const quizLogs = logs.filter((l) => l.exercise_mode !== 'study_learn');
    const correctCount = quizLogs.filter((l) => l.is_correct).length;
    const accuracy = quizLogs.length > 0 ? Math.round((correctCount / quizLogs.length) * 100) : 0;

    // Unified Asia/Shanghai (UTC+8) 7-day activity count
    const activity = computeShanghai7DayActivity(logs.map((l) => l.reviewed_at));
    const maxCount = Math.max(1, ...activity.days.map((d) => d.count));

    return {
      masteredSenses,
      coreTotalSenses: coreSenses.length,
      grammarMastered,
      grammarTotal,
      punctMastered,
      punctTotal,
      dictMastered,
      dictTotal,
      transMastered,
      transTotal,
      cultMastered,
      cultTotal,
      totalLogs: countQuizReviews(logs),
      accuracy,
      days: activity.days,
      maxCount,
    };
  }, [coreSenses, senseStates, drillStates, reviewLogs, grammarDrills, punctDrills, dictDrills, transDrills, cultDrills]);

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
    <AppShell wideDesktop>
      <header className="px-4 pt-4 pb-3 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <h1 className="text-lg font-bold font-reading">统计</h1>
        <span className="text-xs text-[var(--sd-text-muted)]">北京时间统计</span>
      </header>

      <main className="px-4 py-4 space-y-5">
        {isHydrating ? (
          <div className="space-y-4 animate-pulse">
            <div className="grid grid-cols-3 gap-2.5">
              <div className="h-20 bg-[var(--sd-surface-variant)] rounded-xl" />
              <div className="h-20 bg-[var(--sd-surface-variant)] rounded-xl" />
              <div className="h-20 bg-[var(--sd-surface-variant)] rounded-xl" />
            </div>
            <div className="h-44 bg-[var(--sd-surface-variant)] rounded-xl" />
            <div className="h-36 bg-[var(--sd-surface-variant)] rounded-xl" />
          </div>
        ) : (
        <>
        {/* Metric Cards */}
        <section className="grid grid-cols-3 gap-2.5">
          <div
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 sm:p-3.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-1 text-[11px] sm:text-xs text-[var(--sd-text-muted)] whitespace-nowrap">
              <CheckCircle2 className="w-3.5 h-3.5 text-[var(--sd-success)] shrink-0" />
              <span>已掌握义项</span>
            </div>
            <div className="text-xl sm:text-2xl font-bold tabular-nums mt-1 text-[var(--sd-success)]">
              {stats.masteredSenses}
              <span className="text-xs font-normal text-[var(--sd-text-muted)]">
                /{stats.coreTotalSenses}
              </span>
            </div>
          </div>

          <div
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 sm:p-3.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-1 text-[11px] sm:text-xs text-[var(--sd-text-muted)] whitespace-nowrap">
              <TrendingUp className="w-3.5 h-3.5 text-[var(--sd-primary)] shrink-0" />
              <span>综合正确率</span>
            </div>
            <div className="text-xl sm:text-2xl font-bold tabular-nums mt-1 text-[var(--sd-primary)]">
              {stats.accuracy}%
            </div>
          </div>

          <div
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 sm:p-3.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-1 text-[11px] sm:text-xs text-[var(--sd-text-muted)] whitespace-nowrap">
              <Clock className="w-3.5 h-3.5 text-[var(--sd-secondary)] shrink-0" />
              <span>总复习次数</span>
            </div>
            <div className="text-xl sm:text-2xl font-bold tabular-nums mt-1">{stats.totalLogs}</div>
          </div>
        </section>

        {/* Seven-Mode Mastery Breakdown */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
          aria-label="各题型掌握度分布"
        >
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-sm font-semibold">题型掌握进度</h2>
            <span className="text-[11px] text-[var(--sd-text-muted)]">仅统计考纲词库与已安装专项</span>
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
            {[
              {
                label: '语境选义与同字辨析',
                done: stats.masteredSenses,
                total: stats.coreTotalSenses,
                barCls: 'bg-[var(--sd-success)]',
              },
              {
                label: getExerciseModeLabel('grammar_drill'),
                done: stats.grammarMastered,
                total: stats.grammarTotal,
                barCls: 'bg-[var(--sd-secondary)]',
              },
              {
                label: getExerciseModeLabel('punctuation_drill'),
                done: stats.punctMastered,
                total: stats.punctTotal,
                barCls: 'bg-[var(--sd-primary)]',
              },
              {
                label: getExerciseModeLabel('dictation_drill'),
                done: stats.dictMastered,
                total: stats.dictTotal,
                barCls: 'bg-[var(--sd-accent-seal)]',
              },
              {
                label: getExerciseModeLabel('translation_drill'),
                done: stats.transMastered,
                total: stats.transTotal,
                barCls: 'bg-[var(--sd-primary)]',
              },
              {
                label: getExerciseModeLabel('culture_drill'),
                done: stats.cultMastered,
                total: stats.cultTotal,
                barCls: 'bg-[var(--sd-secondary)]',
              },
            ].map((item) => {
              const rawPct = item.total > 0 ? (item.done / item.total) * 100 : 0;
              const itemPct = item.total > 0 ? Math.round(rawPct) : 0;
              const pctLabel =
                rawPct > 0 && rawPct < 1 ? '<1%' : `${itemPct}%`;
              return (
                <div
                  key={item.label}
                  className="p-2.5 rounded-lg bg-[var(--sd-surface-variant)]/55 border border-[var(--sd-divider)] space-y-1.5"
                >
                  <div className="text-[11px] text-[var(--sd-text-secondary)] truncate">
                    {item.label}
                  </div>
                  <div className="flex items-baseline justify-between tabular-nums">
                    <span className="text-sm font-bold text-[var(--sd-text-primary)]">
                      {item.total > 0 ? (
                        <>
                          {item.done}
                          <span className="text-[11px] font-normal text-[var(--sd-text-muted)]">
                            /{item.total}
                          </span>
                        </>
                      ) : (
                        <span className="text-xs font-normal text-[var(--sd-text-muted)]">未下载</span>
                      )}
                    </span>
                    {item.total > 0 && (
                      <span className="text-[11px] font-medium text-[var(--sd-text-muted)]">
                        {pctLabel}
                      </span>
                    )}
                  </div>
                  <div className="w-full h-1.5 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                    <div
                      className={`h-full rounded-full transition-all ${item.barCls}`}
                      style={{ width: `${itemPct}%` }}
                    />
                  </div>
                </div>
              );
            })}
          </div>
        </section>

        {/* 14 Offline Ancient-Seal Learning Badges */}
        <BadgesWallSection />

        {/* 7-day Bar Chart */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <h2 className="text-sm font-semibold">近 7 日刷题量（北京时间）</h2>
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
                {mistakeData?.diagnosis.resolvedCount ?? 0} 题（提示答对仅记「困难」，需「良好 / 简单」才消除）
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
                className={`px-3 py-1 text-xs rounded-md font-medium border ${
                  mistakeTab === 'active'
                    ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-error)] font-semibold shadow-sm'
                    : 'border-transparent text-[var(--sd-text-secondary)]'
                }`}
              >
                未消除（{mistakeData?.diagnosis.activeCount ?? 0}）
              </button>
              <button
                type="button"
                onClick={() => setMistakeTab('resolved')}
                className={`px-3 py-1 text-xs rounded-md font-medium border ${
                  mistakeTab === 'resolved'
                    ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-success)] font-semibold shadow-sm'
                    : 'border-transparent text-[var(--sd-text-secondary)]'
                }`}
              >
                已攻克（{mistakeData?.diagnosis.resolvedCount ?? 0}）
              </button>
            </div>

            <div className="flex gap-1 flex-wrap">
              {(
                [
                  { key: 'all', label: '全部' },
                  { key: 'vocab', label: '字词' },
                  { key: 'grammar', label: '虚词与句式' },
                  { key: 'punctuation', label: '断句' },
                  { key: 'dictation', label: '默写' },
                  { key: 'translation', label: '翻译' },
                  { key: 'culture', label: '常识' },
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
            <div className="space-y-2">
              <div className="space-y-2 max-h-[380px] overflow-y-auto pr-0.5">
                {(showAllMistakes ? filteredMistakes : filteredMistakes.slice(0, 40)).map((item) => (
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
                          错 {item.wrongCount} 次 · 遗忘次数 {item.lapses}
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
              {filteredMistakes.length > 40 && (
                <button
                  type="button"
                  onClick={() => setShowAllMistakes((v) => !v)}
                  className="w-full py-2 text-xs font-semibold text-[var(--sd-primary)] border border-[var(--sd-border)] rounded-lg bg-[var(--sd-surface-variant)]/40 hover:border-[var(--sd-primary)] tabular-nums"
                >
                  {showAllMistakes
                    ? '收起超长列表（仅显示前 40 条）'
                    : `展开全部错题（当前显示 40 / 共 ${filteredMistakes.length} 条）`}
                </button>
              )}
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
              {bookmarks.slice(0, 5).map((bm) => {
                const display = formatBookmarkDisplay(bm, bookmarkMaps);
                return (
                  <div
                    key={`${bm.target_type}:${bm.target_id}`}
                    className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 flex items-center justify-between gap-3"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <div className="min-w-0 space-y-0.5">
                      <div className="flex items-center gap-1.5 min-w-0">
                        <span className="px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded shrink-0">
                          {display.badge}
                        </span>
                        <span className="text-sm font-medium truncate">{display.title}</span>
                      </div>
                      <div className="text-xs text-[var(--sd-text-muted)] truncate">
                        {display.subtitle ? `${display.subtitle} · ` : ''}
                        收藏于 {new Date(bm.created_at).toLocaleDateString('zh-CN')}
                      </div>
                    </div>
                    {display.href && (
                      <Link
                        to={display.href}
                        className="text-xs font-semibold text-[var(--sd-primary)] hover:underline shrink-0"
                      >
                        查看
                      </Link>
                    )}
                  </div>
                );
              })}
              {bookmarks.length > 5 && (
                <Link
                  to="/bookmarks"
                  className="block w-full py-2 text-center text-xs font-semibold text-[var(--sd-primary)] bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-lg hover:border-[var(--sd-primary)]"
                >
                  查看全部 {bookmarks.length} 条收藏 →
                </Link>
              )}
            </div>
          ) : (
            <div className="text-xs text-[var(--sd-text-muted)] py-4 text-center bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-lg">
              暂无收藏记录，刷题或阅读课文时点击右上角书签即可加入疑难本。
            </div>
          )}
        </section>
        </>
        )}
      </main>
    </AppShell>
  );
}
