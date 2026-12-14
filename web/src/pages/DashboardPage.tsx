import { useMemo } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowRight,
  BookMarked,
  CalendarClock,
  ChevronRight,
  Flame,
  GitFork,
  History,
  Layers,
  PenLine,
  Scissors,
  Settings,
  Sparkles,
  WifiOff,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { isMastered } from '@/core/fsrs';
import { computeExamCountdown } from '@/core/mistakesAndCountdown';
import { db } from '@/db/schema';
import {
  getWordbookSummaries,
  loadExamDrillQueue,
  loadMistakeNotebookData,
  loadSessionQueue,
} from '@/db/queries';

function readResumeStudySnapshot(): {
  cursor: number;
  total: number;
  href: string;
} | null {
  try {
    const raw = window.sessionStorage.getItem('sinodrill-study-session-v1');
    if (!raw) return null;
    const parsed = JSON.parse(raw) as {
      scopeKey?: string;
      cursor?: number;
      queue?: unknown[];
      savedAt?: number;
    };
    if (
      !parsed?.scopeKey ||
      typeof parsed.cursor !== 'number' ||
      !Array.isArray(parsed.queue) ||
      parsed.cursor <= 0 ||
      parsed.cursor >= parsed.queue.length ||
      !parsed.savedAt ||
      Date.now() - parsed.savedAt > 4 * 60 * 60 * 1000
    ) {
      return null;
    }
    const [modePart, wbPart, filterPart] = parsed.scopeKey.split('|');
    const sp = new URLSearchParams();
    if (modePart && modePart !== 'mixed') sp.set('mode', modePart);
    if (wbPart && wbPart !== '_active') sp.set('wordbook', wbPart);
    if (filterPart && filterPart !== 'all') sp.set('filter', filterPart);
    const qs = sp.toString();
    return {
      cursor: parsed.cursor,
      total: parsed.queue.length,
      href: qs ? `/study?${qs}` : '/study',
    };
  } catch {
    return null;
  }
}

export function DashboardPage() {
  const navigate = useNavigate();

  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const summaries = useLiveQuery(() => getWordbookSummaries(), []);
  const queueData = useLiveQuery(async () => {
    try {
      return await loadSessionQueue();
    } catch {
      return null;
    }
  }, [settings?.activeWordbookId, settings?.dailyNewLimit, settings?.dailyReviewLimit]);

  const installedPassagesCount = useLiveQuery(() => db.passages.count(), []);
  const coreEntriesCount = useLiveQuery(
    () => db.entries.filter((e) => e.wordbook_ids.length > 0).count(),
    []
  );
  const totalReviewLogs = useLiveQuery(() => db.review_logs.count(), []);
  const punctCount = useLiveQuery(() => db.punctuation_drills.count(), []);
  const dictCount = useLiveQuery(() => db.dictation_drills.count(), []);
  const drillStates = useLiveQuery(() => db.drill_states.toArray(), []);
  const punctQueue = useLiveQuery(
    () => loadExamDrillQueue({ mode: 'punctuation_drill' }),
    [punctCount, totalReviewLogs]
  );
  const dictQueue = useLiveQuery(
    () => loadExamDrillQueue({ mode: 'dictation_drill' }),
    [dictCount, totalReviewLogs]
  );
  const mistakeSummary = useLiveQuery(() => loadMistakeNotebookData(), []);
  const resumeSession = useMemo(() => readResumeStudySnapshot(), []);

  const examCountdown = useMemo(() => {
    const goal = settings?.examGoal;
    if (!goal?.enabled || !goal.targetDate) return null;
    return {
      goal,
      countdown: computeExamCountdown(goal.targetDate),
    };
  }, [settings?.examGoal]);

  const activeSummary = useMemo(() => {
    if (!summaries?.length) return undefined;
    return (
      summaries.find((s) => s.wordbook.wordbook_id === settings?.activeWordbookId) ??
      summaries[0]
    );
  }, [summaries, settings?.activeWordbookId]);

  const { punctMastered, dictMastered } = useMemo(() => {
    let pMastered = 0;
    let dMastered = 0;
    for (const st of drillStates ?? []) {
      if (!isMastered(st.state, st.stability)) continue;
      if (st.drill_id.startsWith('d_punct_')) pMastered += 1;
      else if (st.drill_id.startsWith('d_dict_')) dMastered += 1;
    }
    return { punctMastered: pMastered, dictMastered: dMastered };
  }, [drillStates]);

  const isDashboardLoading =
    settings === undefined || summaries === undefined || queueData === undefined;

  const pct =
    activeSummary && activeSummary.totalTargets > 0
      ? Math.round((activeSummary.masteredCount / activeSummary.totalTargets) * 100)
      : 0;

  const dueCount = (queueData?.stats.dueLearning ?? 0) + (queueData?.stats.dueReview ?? 0);
  const newCount = queueData?.stats.newRemaining ?? 0;
  const totalSessionCount = queueData?.stats.queue.length ?? 0;
  const punctDueToday = punctQueue?.stats.queue.length ?? 0;
  const dictDueToday = dictQueue?.stats.queue.length ?? 0;
  const hasGrammarInActive = (activeSummary?.wordbook.drill_ids.length ?? 0) > 0;

  return (
    <AppShell wideDesktop>
      {/* Top Bar */}
      <header className="px-4 pt-4 pb-2 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2.5 min-w-0">
          <div
            className="w-8 h-8 flex items-center justify-center bg-[var(--sd-primary)] text-[var(--sd-on-primary)] font-reading font-bold text-base shrink-0 lg:hidden"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            文
          </div>
          <div className="min-w-0">
            <h1 className="text-lg font-semibold tracking-tight leading-tight truncate">
              SinoDrill 文言精练
            </h1>
            <p className="text-[11px] sm:text-xs text-[var(--sd-text-muted)] whitespace-nowrap">
              初高中一体化 · FSRS-6 记忆
            </p>
          </div>
        </div>
        <div className="flex items-center gap-2 shrink-0">
          <span
            className="inline-flex items-center gap-1 px-2 py-1 text-xs font-medium bg-[var(--sd-success-bg)] text-[var(--sd-success)] border border-[var(--sd-success)]/20 whitespace-nowrap"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            <WifiOff className="w-3.5 h-3.5 shrink-0" />
            离线可用
          </span>
          <Link
            to="/settings"
            aria-label="设置与备份"
            className="lg:hidden w-10 h-10 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)] shrink-0"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <Settings className="w-4 h-4" />
          </Link>
        </div>
      </header>

      <main className="px-4 pt-2 space-y-4">
        {resumeSession && (
          <Link
            to={resumeSession.href}
            className="flex items-center justify-between gap-3 px-3.5 py-2.5 bg-[var(--sd-info-bg)] text-[var(--sd-info)] border border-[var(--sd-info)]/25 text-xs hover:opacity-90"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <span className="inline-flex items-center gap-1.5 font-semibold">
              <History className="w-4 h-4 shrink-0" />
              继续上次中断的练习（当前进度第 {resumeSession.cursor + 1} / {resumeSession.total} 题）
            </span>
            <ChevronRight className="w-4 h-4 shrink-0" />
          </Link>
        )}

        {/* Desktop 2-Column Workbench (>= 1024px) */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
          {/* Left Column: Active Wordbook Task + Core Wordbook Drills */}
          <div className="lg:col-span-7 space-y-4">
            {/* Active Wordbook Hero Card with loading skeleton */}
            {isDashboardLoading ? (
              <section
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 space-y-4 animate-pulse"
                style={{ borderRadius: 'var(--sd-radius-lg)' }}
                aria-label="正在加载当前词书"
              >
                <div className="h-4 bg-[var(--sd-surface-variant)] rounded w-1/3" />
                <div className="h-7 bg-[var(--sd-surface-variant)] rounded w-2/3" />
                <div className="h-2 bg-[var(--sd-surface-variant)] rounded-full w-full" />
                <div className="grid grid-cols-3 gap-2">
                  <div className="h-14 bg-[var(--sd-surface-variant)] rounded-lg" />
                  <div className="h-14 bg-[var(--sd-surface-variant)] rounded-lg" />
                  <div className="h-14 bg-[var(--sd-surface-variant)] rounded-lg" />
                </div>
                <div className="h-12 bg-[var(--sd-surface-variant)] rounded-lg" />
              </section>
            ) : (
              <section
                className="relative bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 overflow-hidden"
                style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
              >
                <div className="absolute left-0 top-4 bottom-4 w-1 bg-[var(--sd-primary)] rounded-r-full" />
                <div className="pl-2 space-y-4">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-medium text-[var(--sd-text-secondary)]">
                      当前学习词书
                    </span>
                    <Link
                      to="/packs"
                      className="text-xs font-medium text-[var(--sd-primary)] inline-flex items-center gap-0.5 hover:underline"
                    >
                      切换词书
                      <ChevronRight className="w-3.5 h-3.5" />
                    </Link>
                  </div>

                  <div>
                    <h2 className="text-xl font-bold font-reading tracking-tight text-[var(--sd-text-primary)]">
                      {activeSummary?.wordbook.title ?? '未选择词书'}
                    </h2>
                    <p className="text-xs text-[var(--sd-text-muted)] mt-1 line-clamp-2">
                      {activeSummary?.wordbook.description}
                    </p>
                  </div>

                  <div className="space-y-1.5">
                    <div className="flex items-baseline justify-between text-xs">
                      <span className="text-[var(--sd-text-secondary)]">
                        已掌握{' '}
                        <strong className="tabular-nums text-[var(--sd-text-primary)]">
                          {activeSummary?.masteredCount ?? 0}
                        </strong>{' '}
                        / <span className="tabular-nums">{activeSummary?.totalTargets ?? 0}</span> 义项
                      </span>
                      <span className="tabular-nums font-semibold text-[var(--sd-secondary)]">
                        {pct}%
                      </span>
                    </div>
                    <div className="w-full h-2 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                      <div
                        className="h-full bg-[var(--sd-secondary)] rounded-full transition-all duration-300"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>

                  <div className="grid grid-cols-3 gap-2 pt-1">
                    <div
                      className="bg-[var(--sd-surface-variant)]/70 p-2.5 text-center"
                      style={{ borderRadius: 'var(--sd-radius-md)' }}
                    >
                      <div className="text-lg font-bold tabular-nums text-[var(--sd-primary)]">
                        {dueCount}
                      </div>
                      <div className="text-[11px] text-[var(--sd-text-muted)]">今日待复习</div>
                    </div>
                    <div
                      className="bg-[var(--sd-surface-variant)]/70 p-2.5 text-center"
                      style={{ borderRadius: 'var(--sd-radius-md)' }}
                    >
                      <div className="text-lg font-bold tabular-nums text-[var(--sd-secondary)]">
                        {newCount}
                      </div>
                      <div className="text-[11px] text-[var(--sd-text-muted)]">今日新学配额</div>
                    </div>
                    <div
                      className="bg-[var(--sd-surface-variant)]/70 p-2.5 text-center"
                      style={{ borderRadius: 'var(--sd-radius-md)' }}
                    >
                      <div className="text-lg font-bold tabular-nums text-[var(--sd-text-primary)]">
                        {(queueData?.stats.todayNewDone ?? 0) + (queueData?.stats.todayReviewDone ?? 0)}
                      </div>
                      <div className="text-[11px] text-[var(--sd-text-muted)]">今日已完成</div>
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={() => navigate('/study')}
                    disabled={totalSessionCount === 0}
                    className="w-full min-h-[48px] px-4 py-3 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] font-semibold text-sm flex items-center justify-center gap-2 hover:opacity-95 active:scale-[0.99] transition-all disabled:opacity-50"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <Sparkles className="w-4 h-4" />
                    <span>
                      {totalSessionCount > 0
                        ? `开始今日混合刷题（${totalSessionCount} 题）`
                        : '今日复习配额已全部完成'}
                    </span>
                    <ArrowRight className="w-4 h-4" />
                  </button>
                </div>
              </section>
            )}

            {/* Section 1: Core Wordbook Practice Modes */}
            <section className="space-y-2.5">
              <div className="flex items-center justify-between px-0.5">
                <h3 className="text-sm font-semibold text-[var(--sd-text-secondary)]">
                  词书核心刷题
                </h3>
                <span className="text-[11px] text-[var(--sd-text-muted)]">
                  {activeSummary ? `围绕《${activeSummary.wordbook.title}》` : '按词书配额调度'}
                </span>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
                <button
                  type="button"
                  onClick={() => navigate('/study?mode=context_choice')}
                  className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all"
                  style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
                >
                  <div className="flex items-center justify-between mb-1.5">
                    <span className="text-xs font-semibold px-2 py-0.5 bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] rounded">
                      题型一
                    </span>
                    <BookMarked className="w-4 h-4 text-[var(--sd-primary)]" />
                  </div>
                  <div className="font-semibold text-sm">语境四选一</div>
                  <div className="text-xs text-[var(--sd-text-muted)] mt-1">
                    同词异义陷阱 + 近3次例句防重复轮换
                  </div>
                </button>

                <button
                  type="button"
                  onClick={() => navigate('/study?mode=same_char_compare')}
                  className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all"
                  style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
                >
                  <div className="flex items-center justify-between mb-1.5">
                    <span className="text-xs font-semibold px-2 py-0.5 bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] rounded">
                      题型二
                    </span>
                    <Layers className="w-4 h-4 text-[var(--sd-secondary)]" />
                  </div>
                  <div className="font-semibold text-sm">同字异句辨析</div>
                  <div className="text-xs text-[var(--sd-text-muted)] mt-1">
                    动态合成「1 课内 + 1 课外」高考对照题
                  </div>
                </button>

                <button
                  type="button"
                  onClick={() => navigate('/study?mode=grammar_drill')}
                  className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all"
                  style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
                >
                  <div className="flex items-center justify-between mb-1.5">
                    <span className="text-xs font-semibold px-2 py-0.5 bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)] rounded">
                      题型三
                    </span>
                    <Flame className="w-4 h-4 text-[var(--sd-accent-seal)]" />
                  </div>
                  <div className="font-semibold text-sm">虚词与特殊句式</div>
                  <div className="text-xs text-[var(--sd-text-muted)] mt-1">
                    {hasGrammarInActive
                      ? '当前词书虚词、倒装判断被动与词类活用'
                      : '自动切至虚词与语法专项库出题'}
                  </div>
                </button>
              </div>
            </section>
          </div>

          {/* Right Column: Exam Countdown, Exam Drills, Mistakes, Quick Resources */}
          <div className="lg:col-span-5 space-y-4">
            {/* Compact Exam Countdown Badge (UTC+8) */}
            {examCountdown && (
              <Link
                to="/settings#exam-goal"
                className="flex items-center justify-between gap-3 px-3.5 py-2.5 bg-[var(--sd-primary-container)]/75 border border-[var(--sd-primary)]/25 text-xs hover:border-[var(--sd-primary)] transition-all"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="flex items-center gap-2 min-w-0">
                  <CalendarClock className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
                  <span className="font-semibold text-[var(--sd-primary)] truncate">
                    {examCountdown.goal.label || '考试目标'}
                  </span>
                  <span className="text-[var(--sd-text-muted)] hidden sm:inline">
                    ({examCountdown.goal.targetDate} 北京时间)
                  </span>
                </div>
                <span className="font-bold tabular-nums text-[var(--sd-accent-seal)] shrink-0">
                  {examCountdown.countdown.status === 'upcoming'
                    ? `倒计时 ${examCountdown.countdown.daysRemaining} 天`
                    : examCountdown.countdown.statusLabel}
                </span>
              </Link>
            )}

            {/* Section 2: Zhongkao & Gaokao Specialized Exam Drills (Independent Quota) */}
            <section className="space-y-2.5">
              <div className="flex items-center justify-between px-0.5">
                <h3 className="text-sm font-semibold text-[var(--sd-text-secondary)]">
                  中高考专项突破
                </h3>
                <span className="text-[11px] text-[var(--sd-text-muted)]">独立每日配额</span>
              </div>
              <div className="grid grid-cols-2 lg:grid-cols-1 gap-2.5">
                <button
                  type="button"
                  onClick={() => navigate('/study?mode=punctuation_drill')}
                  className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all space-y-1.5"
                  style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-semibold text-[var(--sd-primary)]">
                      题型四 · 自由插 / &amp; A–H 涂卡
                    </span>
                    <Scissors className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
                  </div>
                  <div className="font-semibold text-sm">文言断句专项</div>
                  <div className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                    今日待练 <strong className="text-[var(--sd-primary)]">{punctDueToday}</strong> 题 · 已掌握 {punctMastered}/{punctCount ?? 0}
                  </div>
                </button>

                <button
                  type="button"
                  onClick={() => navigate('/study?mode=dictation_drill')}
                  className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all space-y-1.5"
                  style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-semibold text-[var(--sd-secondary)]">
                      题型五 · 易错挖空 &amp; 全句盲写
                    </span>
                    <PenLine className="w-4 h-4 text-[var(--sd-secondary)] shrink-0" />
                  </div>
                  <div className="font-semibold text-sm">名句情景默写</div>
                  <div className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                    今日待练 <strong className="text-[var(--sd-secondary)]">{dictDueToday}</strong> 题 · 已掌握 {dictMastered}/{dictCount ?? 0}
                  </div>
                </button>
              </div>
            </section>

            {(mistakeSummary?.diagnosis.activeCount ?? 0) > 0 && (
              <Link
                to="/stats#mistakes"
                className="flex items-center justify-between gap-2 px-4 py-2.5 bg-[var(--sd-error-bg)]/55 border border-[var(--sd-error)]/30 text-xs hover:border-[var(--sd-error)]"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <span className="font-medium text-[var(--sd-error)]">
                  统一错题本中有 {mistakeSummary?.diagnosis.activeCount} 道待消除错题
                </span>
                <span className="font-semibold text-[var(--sd-primary)] inline-flex items-center gap-0.5 shrink-0">
                  错因诊断与重练
                  <ChevronRight className="w-3.5 h-3.5" />
                </span>
              </Link>
            )}

            {/* Quick Links: Etymology & Textbook Reader */}
            <section className="grid grid-cols-2 gap-2.5">
              <Link
                to="/lexicon"
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div
                  className="w-9 h-9 shrink-0 flex items-center justify-center bg-[var(--sd-primary-container)] text-[var(--sd-primary)]"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  <GitFork className="w-4 h-4" />
                </div>
                <div className="min-w-0">
                  <div className="text-sm font-semibold truncate">说文小篆字源库</div>
                  <div className="text-xs text-[var(--sd-text-muted)] truncate tabular-nums">
                    {coreEntriesCount ?? 0} 考纲核心词
                  </div>
                </div>
              </Link>

              <Link
                to="/passages"
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div
                  className="w-9 h-9 shrink-0 flex items-center justify-center bg-[var(--sd-secondary-container)] text-[var(--sd-secondary)]"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  <BookMarked className="w-4 h-4" />
                </div>
                <div className="min-w-0">
                  <div className="text-sm font-semibold truncate">统编版课文精读</div>
                  <div className="text-xs text-[var(--sd-text-muted)] truncate tabular-nums">
                    已装 {installedPassagesCount ?? 0} 篇
                  </div>
                </div>
              </Link>
            </section>
          </div>
        </div>

        {(totalReviewLogs ?? 0) > 0 && (
          <div className="text-center text-xs text-[var(--sd-text-muted)] py-1">
            累计已记录 <span className="tabular-nums font-semibold">{totalReviewLogs}</span> 次记忆复习日志
          </div>
        )}
      </main>
    </AppShell>
  );
}
