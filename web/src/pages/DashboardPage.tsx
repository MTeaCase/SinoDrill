import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowRight,
  BookOpen,
  CalendarClock,
  Check,
  ChevronRight,
  Download,
  Flame,
  History,
  Landmark,
  Languages,
  Layers,
  Library,
  PenLine,
  Scissors,
  SlidersHorizontal,
  WifiOff,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { ExamScopePopover } from '@/components/ExamScopePopover';
import { QuotaModal } from '@/components/QuotaModal';
import { formatExamScopeLabel } from '@/core/examScope';
import { computeExamCountdown } from '@/core/mistakesAndCountdown';
import { db, ensureDefaultSettings } from '@/db/schema';
import {
  countYesterdayLearnedDueItems,
  getWordbookSummaries,
  loadAllExamModeStats,
  loadMistakeNotebookData,
  loadSessionQueue,
} from '@/db/queries';
import { EXTRA_EXAM_PACK_ID, EXTRA_EXAM_V2_PACK_ID } from '@/packs/packManager';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import type { ExamScopePref, MixedSessionModule } from '@/types/contracts';

type PracticeTab = 'comprehensive' | 'special';
type ExamModeKey = 'punctuation_drill' | 'dictation_drill' | 'translation_drill' | 'culture_drill';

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

const MIXED_MODULE_OPTIONS: Array<{ id: MixedSessionModule; label: string; needsV2?: boolean }> = [
  { id: 'vocab_core', label: '词书核心' },
  { id: 'punctuation_drill', label: '断句' },
  { id: 'dictation_drill', label: '默写' },
  { id: 'translation_drill', label: '翻译', needsV2: true },
  { id: 'culture_drill', label: '常识', needsV2: true },
];

export function DashboardPage() {
  const navigate = useNavigate();
  const { registry, installPack } = usePackBootstrap();
  const [practiceTab, setPracticeTab] = useState<PracticeTab>('comprehensive');
  const [quotaOpen, setQuotaOpen] = useState(false);
  const [scopeEditingMode, setScopeEditingMode] = useState<ExamModeKey | null>(null);
  const [downloadingV2, setDownloadingV2] = useState(false);
  const [v2Error, setV2Error] = useState<string | null>(null);

  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const summaries = useLiveQuery(() => getWordbookSummaries(), []);
  const queueData = useLiveQuery(async () => {
    try {
      return await loadSessionQueue();
    } catch {
      return null;
    }
  }, [settings?.activeWordbookId, settings?.dailyNewLimit, settings?.dailyReviewLimit]);

  const totalReviewLogs = useLiveQuery(() => db.review_logs.count(), []);
  const yesterdayDueCount = useLiveQuery(
    () => countYesterdayLearnedDueItems(),
    [totalReviewLogs]
  );
  const mistakeSummary = useLiveQuery(() => loadMistakeNotebookData(), [totalReviewLogs]);

  const activeSummary = useMemo(() => {
    if (!summaries?.length) return undefined;
    return (
      summaries.find((s) => s.wordbook.wordbook_id === settings?.activeWordbookId) ??
      summaries[0]
    );
  }, [summaries, settings?.activeWordbookId]);

  const activeStage = activeSummary?.wordbook.stage ?? 'senior';

  const examStats = useLiveQuery(
    () => loadAllExamModeStats(activeStage, settings?.examScopes as Record<string, ExamScopePref | undefined>),
    [activeStage, settings?.examScopes, totalReviewLogs]
  );

  const resumeSession = useMemo(() => readResumeStudySnapshot(), []);

  const examCountdown = useMemo(() => {
    const goal = settings?.examGoal;
    if (!goal?.enabled || !goal.targetDate) return null;
    return {
      goal,
      countdown: computeExamCountdown(goal.targetDate),
    };
  }, [settings?.examGoal]);

  const mixedModules: MixedSessionModule[] = settings?.mixedSessionModules ?? ['vocab_core'];
  const dailyMixedPerMode = settings?.dailyMixedExamPerMode ?? 3;
  const v2Installed = examStats?.extraExamV2Installed ?? false;
  const v1Installed =
    Boolean(examStats?.punctuation_drill.installed) ||
    Boolean(examStats?.dictation_drill.installed);
  const v1RegistryItem = registry?.packs.find((p) => p.pack_id === EXTRA_EXAM_PACK_ID);
  const v2RegistryItem = registry?.packs.find((p) => p.pack_id === EXTRA_EXAM_V2_PACK_ID);

  const handleSaveQuota = async (values: {
    dailyNewLimit: number;
    dailyReviewLimit: number;
    dailyMixedExamPerMode: number;
  }) => {
    const cur = await ensureDefaultSettings(db);
    await db.settings.put({ ...cur, ...values });
  };

  const handleToggleMixedModule = async (mod: MixedSessionModule) => {
    const isV2Mod = mod === 'translation_drill' || mod === 'culture_drill';
    const isV1Mod = mod === 'punctuation_drill' || mod === 'dictation_drill';
    if (isV2Mod && !v2Installed) {
      const ok = await handleInstallV2();
      if (!ok) return;
    } else if (isV1Mod && !v1Installed) {
      const ok = await handleInstallV1();
      if (!ok) return;
    }
    const cur = await ensureDefaultSettings(db);
    const prev = cur.mixedSessionModules ?? ['vocab_core'];
    let next: MixedSessionModule[];
    if (prev.includes(mod)) {
      if (isV2Mod && !v2Installed) return;
      if (isV1Mod && !v1Installed) return;
      if (prev.length === 1) return; // Always keep at least 1 module selected
      next = prev.filter((m) => m !== mod);
    } else {
      next = [...prev, mod];
    }
    await db.settings.put({ ...cur, mixedSessionModules: next });
  };

  const handleUpdateScope = async (mode: ExamModeKey, pref: ExamScopePref) => {
    const cur = await ensureDefaultSettings(db);
    await db.settings.put({
      ...cur,
      examScopes: {
        ...(cur.examScopes ?? {}),
        [mode]: pref,
      },
    });
  };

  const handleInstallV2 = async (): Promise<boolean> => {
    if (!v2RegistryItem || downloadingV2) return false;
    setDownloadingV2(true);
    setV2Error(null);
    try {
      await installPack(v2RegistryItem);
      return true;
    } catch (err) {
      setV2Error(err instanceof Error ? err.message : String(err));
      return false;
    } finally {
      setDownloadingV2(false);
    }
  };

  const handleInstallV1 = async (): Promise<boolean> => {
    if (!v1RegistryItem || downloadingV2) return false;
    setDownloadingV2(true);
    setV2Error(null);
    try {
      await installPack(v1RegistryItem);
      return true;
    } catch (err) {
      setV2Error(err instanceof Error ? err.message : String(err));
      return false;
    } finally {
      setDownloadingV2(false);
    }
  };

  const isLoading = settings === undefined || summaries === undefined || queueData === undefined;

  const progressRatio = activeSummary?.totalTargets
    ? Math.min(100, Math.round((activeSummary.masteredCount / activeSummary.totalTargets) * 100))
    : 0;

  const activeScopePref: ExamScopePref = scopeEditingMode
    ? settings?.examScopes?.[scopeEditingMode] ?? { stage: 'auto', scope: 'all' }
    : { stage: 'auto', scope: 'all' };

  return (
    <AppShell wideDesktop>
      <main className="px-4 sm:px-6 pt-5 pb-6 space-y-5">
        {/* Top Header */}
        <header className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h1 className="text-xl sm:text-2xl font-bold font-reading tracking-tight">
              练习
            </h1>
            <p className="text-xs text-[var(--sd-text-muted)] mt-0.5 truncate">
              按日巩固复习，稳步掌握考纲核心
            </p>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <span
              className="hidden sm:inline-flex items-center gap-1 px-2 py-1 text-[11px] bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border border-[var(--sd-divider)] whitespace-nowrap"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <WifiOff className="w-3 h-3" />
              离线可用
            </span>
            <Link
              to="/packs"
              className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-text-secondary)] hover:border-[var(--sd-primary)] hover:text-[var(--sd-primary)] whitespace-nowrap"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <Library className="w-3.5 h-3.5" />
              <span>切换词书 / 专项书架</span>
            </Link>
          </div>
        </header>

        {/* Top Segmented Toggle: 综合模式 | 专项练习 */}
        <div
          className="grid grid-cols-2 p-1 bg-[var(--sd-surface-variant)] border border-[var(--sd-divider)]"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
          role="tablist"
          aria-label="练习模式切换"
        >
          {(
            [
              { id: 'comprehensive', label: '综合模式' },
              { id: 'special', label: '专项练习' },
            ] as const
          ).map((tab) => {
            const active = practiceTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setPracticeTab(tab.id)}
                className={`py-2 text-sm transition-all ${
                  active
                    ? 'bg-[var(--sd-surface-elevated)] border border-[var(--sd-border)] text-[var(--sd-text-primary)] font-semibold'
                    : 'border border-transparent text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Countdown Banner */}
        {examCountdown && (
          <Link
            to="/me"
            className="flex items-center justify-between px-3.5 py-2.5 bg-[var(--sd-primary-container)]/50 border border-[var(--sd-primary)]/30 text-xs"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-2 min-w-0">
              <CalendarClock className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
              <span className="font-semibold text-[var(--sd-text-primary)] truncate">
                距离{examCountdown.goal.label.trim() || '考试目标'}
              </span>
            </div>
            <span className="font-bold text-[var(--sd-primary)] tabular-nums shrink-0">
              {examCountdown.countdown.status === 'upcoming'
                ? `还有 ${examCountdown.countdown.daysRemaining} 天`
                : examCountdown.countdown.statusLabel}
            </span>
          </Link>
        )}

        {/* Resume Unfinished Session Banner */}
        {resumeSession && (
          <button
            type="button"
            onClick={() => navigate(resumeSession.href)}
            className="w-full flex items-center justify-between px-4 py-3 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)] text-left"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-2.5 min-w-0">
              <History className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
              <div className="text-xs sm:text-sm font-medium truncate">
                继续上次中断的练习（已完成 {resumeSession.cursor}/{resumeSession.total} 题）
              </div>
            </div>
            <ArrowRight className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
          </button>
        )}

        {v2Error && (
          <div
            className="px-3.5 py-2.5 text-xs bg-[var(--sd-error)]/10 border border-[var(--sd-error)]/40 text-[var(--sd-error)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            下载失败：{v2Error}
          </div>
        )}

        {isLoading ? (
          <div className="space-y-3 animate-pulse">
            <div
              className="h-44 bg-[var(--sd-surface-variant)]"
              style={{ borderRadius: 'var(--sd-radius-lg)' }}
            />
            <div
              className="h-24 bg-[var(--sd-surface-variant)]"
              style={{ borderRadius: 'var(--sd-radius-lg)' }}
            />
          </div>
        ) : practiceTab === 'comprehensive' ? (
          <div className="space-y-4">
            {/* Yesterday Learned Highlight Banner */}
            {(yesterdayDueCount ?? 0) > 0 && (
              <button
                type="button"
                onClick={() =>
                  navigate(
                    mixedModules.includes('vocab_core')
                      ? '/study?mode=comprehensive'
                      : '/study?mode=mixed'
                  )
                }
                className="w-full flex items-center justify-between px-4 py-3 bg-[var(--sd-accent-seal)]/10 border border-[var(--sd-accent-seal)]/35 text-left"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="flex items-center gap-2.5 min-w-0">
                  <Flame className="w-4 h-4 text-[var(--sd-accent-seal)] shrink-0" />
                  <span className="text-sm font-semibold text-[var(--sd-text-primary)]">
                    昨天新学了 {yesterdayDueCount} 个内容，今天来巩固一下
                  </span>
                </div>
                <ChevronRight className="w-4 h-4 text-[var(--sd-accent-seal)] shrink-0" />
              </button>
            )}

            {/* Active Wordbook Hero Card */}
            <section
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 space-y-4"
              style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-card)' }}
            >
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <div className="text-xs text-[var(--sd-text-muted)]">当前词书</div>
                  <h2 className="text-lg font-bold font-reading mt-0.5 truncate">
                    {activeSummary?.wordbook.title ?? '暂未选择词书'}
                  </h2>
                </div>
                <button
                  type="button"
                  onClick={() => setQuotaOpen(true)}
                  className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-medium bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)] hover:border-[var(--sd-primary)] hover:text-[var(--sd-primary)] shrink-0"
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  <SlidersHorizontal className="w-3.5 h-3.5" />
                  调配额
                </button>
              </div>

              {/* 3 Stat Tiles */}
              <div className="grid grid-cols-3 gap-2.5">
                <div
                  className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)]"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <div className="text-[11px] text-[var(--sd-text-muted)]">待复习</div>
                  <div className="text-xl font-bold tabular-nums text-[var(--sd-primary)] mt-0.5">
                    {(queueData?.stats.dueLearning ?? 0) + (queueData?.stats.dueReview ?? 0)}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => setQuotaOpen(true)}
                  className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)] hover:border-[var(--sd-primary)] text-left transition-colors"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <div className="text-[11px] text-[var(--sd-text-muted)]">今日新学配额</div>
                  <div className="text-xl font-bold tabular-nums mt-0.5 flex items-baseline gap-1.5 flex-wrap">
                    <span>{queueData?.stats.newRemaining ?? 0}</span>
                    <span className="text-[10px] font-normal text-[var(--sd-text-muted)] whitespace-nowrap">
                      上限 {settings?.dailyNewLimit ?? 15} · 可调
                    </span>
                  </div>
                </button>
                <div
                  className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)]"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <div className="text-[11px] text-[var(--sd-text-muted)]">已掌握</div>
                  <div className="text-xl font-bold tabular-nums text-[var(--sd-secondary)] mt-0.5">
                    {activeSummary?.masteredCount ?? 0}
                    <span className="text-xs font-normal text-[var(--sd-text-muted)]">
                      /{activeSummary?.totalTargets ?? 0}
                    </span>
                  </div>
                </div>
              </div>

              {/* Progress Bar */}
              <div className="space-y-1">
                <div className="flex justify-between text-[11px] text-[var(--sd-text-muted)]">
                  <span>词书掌握进度</span>
                  <span className="tabular-nums">{progressRatio}%</span>
                </div>
                <div
                  className="h-2 bg-[var(--sd-surface-variant)] overflow-hidden"
                  style={{ borderRadius: '999px' }}
                >
                  <div
                    className="h-full bg-[var(--sd-primary)] transition-all"
                    style={{ width: `${progressRatio}%`, borderRadius: '999px' }}
                  />
                </div>
              </div>

              {/* Mixed Session Module Checkboxes */}
              <div className="space-y-2 pt-1 border-t border-[var(--sd-divider)]">
                <div className="flex items-center justify-between text-xs">
                  <span className="font-medium text-[var(--sd-text-secondary)]">
                    本轮综合包含内容
                  </span>
                  <span className="text-[11px] text-[var(--sd-text-muted)]">
                    大题每项穿插 {dailyMixedPerMode} 题
                  </span>
                </div>
                <div className="flex flex-wrap gap-2">
                  {MIXED_MODULE_OPTIONS.map((opt) => {
                    const checked = mixedModules.includes(opt.id);
                    const needsDownload = Boolean(
                      (opt.needsV2 && !v2Installed) ||
                        ((opt.id === 'punctuation_drill' || opt.id === 'dictation_drill') &&
                          !v1Installed)
                    );
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => void handleToggleMixedModule(opt.id)}
                        disabled={needsDownload && downloadingV2}
                        className={`inline-flex items-center gap-1.5 px-3 py-1.5 text-xs transition-colors ${
                          checked && !needsDownload
                            ? 'bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] border border-[var(--sd-primary)]/40 font-semibold'
                            : 'bg-[var(--sd-surface-variant)]/50 text-[var(--sd-text-secondary)] border border-[var(--sd-divider)] hover:border-[var(--sd-border)]'
                        }`}
                        style={{ borderRadius: 'var(--sd-radius-md)' }}
                      >
                        {needsDownload ? (
                          <Download className="w-3 h-3" />
                        ) : checked ? (
                          <Check className="w-3 h-3" />
                        ) : null}
                        <span>{opt.label}</span>
                        {needsDownload && (
                          <span className="text-[10px] opacity-80">
                            {downloadingV2 ? '下载中…' : '待下载'}
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              </div>

              <button
                type="button"
                onClick={() => navigate('/study?mode=comprehensive')}
                className="w-full py-3 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold inline-flex items-center justify-center gap-2 hover:opacity-95"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <span>开始今天的练习</span>
                <ArrowRight className="w-4 h-4" />
              </button>
            </section>

            {/* Quick Mistake Retest Strip */}
            {(mistakeSummary?.diagnosis.activeCount ?? 0) > 0 && (
              <Link
                to="/study?mode=mistakes"
                className="flex items-center justify-between px-4 py-3 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)]"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="text-sm font-medium">
                  错题本有{' '}
                  <span className="font-bold text-[var(--sd-error)] tabular-nums">
                    {mistakeSummary?.diagnosis.activeCount}
                  </span>{' '}
                  道待重练错题
                </div>
                <span className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--sd-primary)]">
                  去重练
                  <ChevronRight className="w-3.5 h-3.5" />
                </span>
              </Link>
            )}
          </div>
        ) : (
          /* Special Practice Tab: Clean 2-Column Grid */
          <div className="space-y-5">
            {/* Upper 3: Wordbook single modes */}
            <section className="space-y-2.5">
              <div className="text-xs font-semibold text-[var(--sd-text-muted)]">
                词书单题型（3 项）
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                {[
                  {
                    mode: 'context_choice',
                    title: '语境选义',
                    desc: '结合例句选出正确释义，自动更换课内外例句',
                    icon: BookOpen,
                  },
                  {
                    mode: 'same_char_compare',
                    title: '同字辨析',
                    desc: '对比两句中的同一个字，辨别意思是否相同',
                    icon: Layers,
                  },
                  {
                    mode: 'grammar_drill',
                    title: '虚词与句式',
                    desc: '虚词用法、词类活用与常见特殊句式练习',
                    icon: SlidersHorizontal,
                  },
                ].map(({ mode, title, desc, icon: Icon }) => (
                  <button
                    key={mode}
                    type="button"
                    onClick={() => navigate(`/study?mode=${mode}`)}
                    className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)] text-left flex flex-col gap-2 transition-colors"
                    style={{ borderRadius: 'var(--sd-radius-lg)' }}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <div
                          className="w-8 h-8 flex items-center justify-center bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)]"
                          style={{ borderRadius: 'var(--sd-radius-sm)' }}
                        >
                          <Icon className="w-4 h-4" />
                        </div>
                        <span className="font-bold text-sm">{title}</span>
                      </div>
                      <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)]" />
                    </div>
                    <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">{desc}</p>
                  </button>
                ))}
              </div>
            </section>

            {/* Lower 4: Exam Special Modes */}
            <section className="space-y-2.5">
              <div className="text-xs font-semibold text-[var(--sd-text-muted)]">
                中高考专项（4 项）
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                {(
                  [
                    {
                      mode: 'punctuation_drill',
                      title: '文言断句',
                      desc: '点击字缝断句，或切换新高考涂卡题型',
                      icon: Scissors,
                      stat: examStats?.punctuation_drill,
                      needsV2: false,
                    },
                    {
                      mode: 'dictation_drill',
                      title: '名句默写',
                      desc: '易错字选填与整句默写双练习方式',
                      icon: PenLine,
                      stat: examStats?.dictation_drill,
                      needsV2: false,
                    },
                    {
                      mode: 'translation_drill',
                      title: '句子翻译',
                      desc: '采分点选译与整句自译核对',
                      icon: Languages,
                      stat: examStats?.translation_drill,
                      needsV2: true,
                    },
                    {
                      mode: 'culture_drill',
                      title: '文化常识',
                      desc: '官职、礼俗、科举、历法等六大专题',
                      icon: Landmark,
                      stat: examStats?.culture_drill,
                      needsV2: true,
                    },
                  ] as const
                ).map(({ mode, title, desc, icon: Icon, stat, needsV2 }) => {
                  const notInstalled = needsV2 ? !v2Installed : !v1Installed;
                  const targetPackItem = needsV2 ? v2RegistryItem : v1RegistryItem;
                  const onInstallTarget = needsV2 ? handleInstallV2 : handleInstallV1;
                  const scopeLabel = formatExamScopeLabel(
                    settings?.examScopes?.[mode],
                    activeStage
                  );
                  return (
                    <div
                      key={mode}
                      className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] flex flex-col gap-3"
                      style={{ borderRadius: 'var(--sd-radius-lg)' }}
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div className="flex items-center gap-2 min-w-0">
                          <div
                            className="w-8 h-8 flex items-center justify-center bg-[var(--sd-secondary)]/15 text-[var(--sd-secondary)] shrink-0"
                            style={{ borderRadius: 'var(--sd-radius-sm)' }}
                          >
                            <Icon className="w-4 h-4" />
                          </div>
                          <div className="min-w-0">
                            <div className="font-bold text-sm truncate">{title}</div>
                            <div className="text-[11px] text-[var(--sd-text-muted)] tabular-nums">
                              {notInstalled
                                ? '待下载扩展包'
                                : `待复习 ${stat?.dueToday ?? 0} · 已掌握 ${stat?.mastered ?? 0}/${stat?.total ?? 0}`}
                            </div>
                          </div>
                        </div>
                        {!notInstalled && (
                          <button
                            type="button"
                            onClick={() => setScopeEditingMode(mode)}
                            className="px-2 py-1 text-[11px] bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-divider)] text-[var(--sd-text-secondary)] hover:border-[var(--sd-primary)] whitespace-nowrap shrink-0"
                            style={{ borderRadius: 'var(--sd-radius-sm)' }}
                          >
                            {scopeLabel} ▾
                          </button>
                        )}
                      </div>

                      <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
                        {desc}
                      </p>

                      {notInstalled ? (
                        <button
                          type="button"
                          onClick={() => void onInstallTarget()}
                          disabled={downloadingV2 || !targetPackItem}
                          className="mt-auto w-full py-2 bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] border border-[var(--sd-primary)]/30 text-xs font-semibold inline-flex items-center justify-center gap-1.5"
                          style={{ borderRadius: 'var(--sd-radius-md)' }}
                        >
                          <Download className="w-3.5 h-3.5" />
                          <span>
                            {downloadingV2
                              ? '正在下载扩展包…'
                              : targetPackItem
                                ? `下载专项包（${(targetPackItem.total_size_bytes / 1024).toFixed(0)} KB）`
                                : '暂未找到扩展包'}
                          </span>
                        </button>
                      ) : (
                        <button
                          type="button"
                          onClick={() => navigate(`/study?mode=${mode}`)}
                          className="mt-auto w-full py-2 bg-[var(--sd-surface-variant)]/70 hover:bg-[var(--sd-primary)] hover:text-[var(--sd-on-primary)] text-xs font-semibold transition-colors"
                          style={{ borderRadius: 'var(--sd-radius-md)' }}
                        >
                          开始练习
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>
            </section>
          </div>
        )}
      </main>

      <QuotaModal
        open={quotaOpen}
        dailyNewLimit={settings?.dailyNewLimit ?? 15}
        dailyReviewLimit={settings?.dailyReviewLimit ?? 80}
        dailyMixedExamPerMode={dailyMixedPerMode}
        onSave={(vals) => void handleSaveQuota(vals)}
        onClose={() => setQuotaOpen(false)}
      />

      <ExamScopePopover
        open={Boolean(scopeEditingMode)}
        mode={scopeEditingMode ?? 'punctuation_drill'}
        value={activeScopePref}
        activeWordbookStage={activeStage}
        onChange={(next) => {
          if (scopeEditingMode) void handleUpdateScope(scopeEditingMode, next);
        }}
        onClose={() => setScopeEditingMode(null)}
      />
    </AppShell>
  );
}
