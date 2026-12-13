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
  Layers,
  PenLine,
  Scissors,
  Settings,
  Sparkles,
  WifiOff,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { computeExamCountdown } from '@/core/mistakesAndCountdown';
import { db } from '@/db/schema';
import { getWordbookSummaries, loadMistakeNotebookData, loadSessionQueue } from '@/db/queries';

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
  const totalReviewLogs = useLiveQuery(() => db.review_logs.count(), []);
  const punctCount = useLiveQuery(() => db.punctuation_drills.count(), []);
  const dictCount = useLiveQuery(() => db.dictation_drills.count(), []);
  const mistakeSummary = useLiveQuery(() => loadMistakeNotebookData(), []);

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

  const pct = activeSummary && activeSummary.totalTargets > 0
    ? Math.round((activeSummary.masteredCount / activeSummary.totalTargets) * 100)
    : 0;

  const dueCount = (queueData?.stats.dueLearning ?? 0) + (queueData?.stats.dueReview ?? 0);
  const newCount = queueData?.stats.newRemaining ?? 0;
  const totalSessionCount = queueData?.stats.queue.length ?? 0;

  return (
    <AppShell>
      {/* Top Bar */}
      <header className="px-4 pt-4 pb-2 flex items-center justify-between">
        <div className="flex items-center gap-2.5">
          <div
            className="w-8 h-8 flex items-center justify-center bg-[var(--sd-primary)] text-[var(--sd-on-primary)] font-reading font-bold text-base"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            文
          </div>
          <div>
            <h1 className="text-lg font-semibold tracking-tight leading-tight">SinoDrill 文言精练</h1>
            <p className="text-xs text-[var(--sd-text-muted)]">统编版初高中一体化 · FSRS-6 记忆</p>
          </div>
        </div>
        <div className="flex items-center gap-2">
          <span
            className="inline-flex items-center gap-1 px-2 py-1 text-xs font-medium bg-[var(--sd-success-bg)] text-[var(--sd-success)] border border-[var(--sd-success)]/20"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            <WifiOff className="w-3.5 h-3.5" />
            离线可用
          </span>
          <Link
            to="/settings"
            aria-label="设置与备份"
            className="w-10 h-10 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <Settings className="w-4 h-4" />
          </Link>
        </div>
      </header>

      <main className="px-4 pt-2 space-y-4">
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
                ({examCountdown.goal.targetDate} UTC+8)
              </span>
            </div>
            <span className="font-bold tabular-nums text-[var(--sd-accent-seal)] shrink-0">
              {examCountdown.countdown.status === 'upcoming'
                ? `倒计时 ${examCountdown.countdown.daysRemaining} 天`
                : examCountdown.countdown.statusLabel}
            </span>
          </Link>
        )}

        {/* Active Wordbook Hero Card */}
        <section
          className="relative bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 overflow-hidden"
          style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
        >
          <div className="absolute left-0 top-4 bottom-4 w-1 bg-[var(--sd-primary)] rounded-r-full" />
          <div className="pl-2 space-y-4">
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-medium text-[var(--sd-text-secondary)]">当前学习词书</span>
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
                {activeSummary?.wordbook.title ?? '加载中…'}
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
                <span className="tabular-nums font-semibold text-[var(--sd-secondary)]">{pct}%</span>
              </div>
              <div className="w-full h-2 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                <div
                  className="h-full bg-[var(--sd-secondary)] rounded-full transition-all duration-300"
                  style={{ width: `${pct}%` }}
                />
              </div>
            </div>

            {/* Today Stats Row */}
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

        {/* Dedicated Practice Modes */}
        <section className="space-y-2.5">
          <h3 className="text-sm font-semibold text-[var(--sd-text-secondary)] px-0.5">
            三大核心专项训练
          </h3>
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
                动态合成「1 课内 + 1 课外」高考王牌对照题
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
                18虚词、倒装判断被动、词类活用与古今异义
              </div>
            </button>
          </div>
        </section>

        {/* v1.2 Exam Drills Quick Launch (Punctuation & Dictation) */}
        <section className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            onClick={() => navigate('/study?mode=punctuation_drill')}
            className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all"
            style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
          >
            <div className="flex items-center justify-between mb-1">
              <span className="text-xs font-semibold text-[var(--sd-primary)]">题型四</span>
              <Scissors className="w-4 h-4 text-[var(--sd-primary)]" />
            </div>
            <div className="font-semibold text-sm">文言断句专项</div>
            <div className="text-xs text-[var(--sd-text-muted)] mt-0.5 tabular-nums">
              自由插 / &amp; A–H 涂卡（{punctCount ?? 0} 题）
            </div>
          </button>

          <button
            type="button"
            onClick={() => navigate('/study?mode=dictation_drill')}
            className="text-left bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 hover:border-[var(--sd-primary)] transition-all"
            style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
          >
            <div className="flex items-center justify-between mb-1">
              <span className="text-xs font-semibold text-[var(--sd-secondary)]">题型五</span>
              <PenLine className="w-4 h-4 text-[var(--sd-secondary)]" />
            </div>
            <div className="font-semibold text-sm">名句情景默写</div>
            <div className="text-xs text-[var(--sd-text-muted)] mt-0.5 tabular-nums">
              易错挖空 &amp; 全句盲写（{dictCount ?? 0} 题）
            </div>
          </button>
        </section>

        {(mistakeSummary?.diagnosis.activeCount ?? 0) > 0 && (
          <Link
            to="/stats"
            className="flex items-center justify-between gap-2 px-4 py-2.5 bg-[var(--sd-error-bg)]/55 border border-[var(--sd-error)]/30 text-xs"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <span className="font-medium text-[var(--sd-error)]">
              统一错题本中有 {mistakeSummary?.diagnosis.activeCount} 道待消除错题
            </span>
            <span className="font-semibold text-[var(--sd-primary)] inline-flex items-center gap-0.5">
              错因诊断与重练
              <ChevronRight className="w-3.5 h-3.5" />
            </span>
          </Link>
        )}

        {/* Quick Links: Etymology & Textbook Reader */}
        <section className="grid grid-cols-2 gap-2.5">
          <Link
            to="/lexicon"
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div
              className="w-10 h-10 shrink-0 flex items-center justify-center bg-[var(--sd-primary-container)] text-[var(--sd-primary)]"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <GitFork className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <div className="text-sm font-semibold">说文小篆字源库</div>
              <div className="text-xs text-[var(--sd-text-muted)] truncate">
                274 实虚词 · 交互义项图
              </div>
            </div>
          </Link>

          <Link
            to="/passages"
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div
              className="w-10 h-10 shrink-0 flex items-center justify-center bg-[var(--sd-secondary-container)] text-[var(--sd-secondary)]"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <BookMarked className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <div className="text-sm font-semibold">统编版课文精读</div>
              <div className="text-xs text-[var(--sd-text-muted)] truncate">
                已安装 {installedPassagesCount ?? 0} 篇课文
              </div>
            </div>
          </Link>
        </section>

        {(totalReviewLogs ?? 0) > 0 && (
          <div className="text-center text-xs text-[var(--sd-text-muted)] py-1">
            累计已记录 <span className="tabular-nums font-semibold">{totalReviewLogs}</span> 次 FSRS-6 复习日志
          </div>
        )}
      </main>
    </AppShell>
  );
}
