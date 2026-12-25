import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  BookmarkCheck,
  Check,
  ChevronDown,
  ChevronUp,
  Download,
  Eye,
  Library,
  Play,
  Search,
  Trash2,
  WifiOff,
  X,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { isMastered } from '@/core/fsrs';
import { formatPackCountsSubtitle, getTextbookFullLabel } from '@/core/labels';
import {
  getWordbookPreviewEntries,
  getWordbookSummaries,
  type WordbookSummary,
} from '@/db/queries';
import { db, ensureDefaultSettings } from '@/db/schema';
import { EXTRA_DICT_PACK_ID } from '@/packs/packManager';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import type { LexiconIndexRecord, RegistryPackItem } from '@/types/contracts';

const VOLUME_ORDER = [
  'g7a',
  'g7b',
  'g8a',
  'g8b',
  'g9a',
  'g9b',
  'hs_req1',
  'hs_req2',
  'hs_opt1',
  'hs_opt2',
  'hs_opt3',
];

export function WordbooksPacksPage() {
  const navigate = useNavigate();
  const { registry, installPack, removePack, progress } = usePackBootstrap();
  const [stageFilter, setStageFilter] = useState<'junior' | 'senior' | 'grammar_special' | null>(
    null
  );
  const [busyPackId, setBusyPackId] = useState<string | null>(null);
  const [packError, setPackError] = useState<string | null>(null);
  const [packsExpanded, setPacksExpanded] = useState(true);

  // Wordbook preview modal state
  const [previewSummary, setPreviewSummary] = useState<WordbookSummary | null>(null);
  const [previewEntries, setPreviewEntries] = useState<LexiconIndexRecord[]>([]);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewQuery, setPreviewQuery] = useState('');
  const [previewMasteryFilter, setPreviewMasteryFilter] = useState<'all' | 'unmastered' | 'mastered'>('all');

  useEffect(() => {
    if (!previewSummary) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setPreviewSummary(null);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [previewSummary]);

  // Extra dict uninstall confirmation
  const [confirmUninstallPackId, setConfirmUninstallPackId] = useState<string | null>(null);

  useEffect(() => {
    if (!confirmUninstallPackId) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setConfirmUninstallPackId(null);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [confirmUninstallPackId]);

  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const summaries = useLiveQuery(() => getWordbookSummaries(), []);
  const installedPacks = useLiveQuery(() => db.installed_packs.toArray(), []);
  const coreSenses = useLiveQuery(() => db.senses.where('pack_id').equals('core-exam-v1').toArray(), []);
  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);

  const entryMasteredMap = useMemo(() => {
    const stateMap = new Map((senseStates ?? []).map((s) => [s.sense_id, s]));
    const counts = new Map<string, { mastered: number; total: number }>();
    for (const s of coreSenses ?? []) {
      const cur = counts.get(s.entry_id) ?? { mastered: 0, total: 0 };
      cur.total += 1;
      const st = stateMap.get(s.sense_id);
      if (st && isMastered(st.state, st.stability)) cur.mastered += 1;
      counts.set(s.entry_id, cur);
    }
    return counts;
  }, [coreSenses, senseStates]);

  const installedMap = useMemo(
    () => new Map((installedPacks ?? []).map((p) => [p.pack_id, p])),
    [installedPacks]
  );

  const activeSummary = useMemo(() => {
    if (!summaries?.length) return undefined;
    return (
      summaries.find((s) => s.wordbook.wordbook_id === settings?.activeWordbookId) ??
      summaries[0]
    );
  }, [summaries, settings?.activeWordbookId]);

  const effectiveStageFilter = useMemo(() => {
    if (stageFilter !== null) return stageFilter;
    if (!activeSummary) return 'senior';
    if (activeSummary.wordbook.kind === 'grammar_special') return 'grammar_special';
    return activeSummary.wordbook.stage === 'junior' ? 'junior' : 'senior';
  }, [stageFilter, activeSummary]);

  const filteredWordbooks = useMemo(() => {
    return (summaries ?? []).filter((s) => {
      if (effectiveStageFilter === 'grammar_special') return s.wordbook.kind === 'grammar_special';
      if (effectiveStageFilter === 'junior') return s.wordbook.stage === 'junior';
      return s.wordbook.stage === 'senior';
    });
  }, [summaries, effectiveStageFilter]);

  const filteredPreviewEntries = useMemo(() => {
    const q = previewQuery.trim().toLowerCase();
    return previewEntries.filter((row) => {
      const m = entryMasteredMap.get(row.entry_id);
      const isRowMastered = Boolean(m && m.total > 0 && m.mastered >= m.total);
      if (previewMasteryFilter === 'mastered' && !isRowMastered) return false;
      if (previewMasteryFilter === 'unmastered' && isRowMastered) return false;
      if (!q) return true;
      return (
        row.char.includes(q) ||
        row.trad_forms.some((t) => t.includes(q)) ||
        row.pinyin_norm_tokens.some((p) => p.includes(q)) ||
        row.pinyin_display.toLowerCase().includes(q) ||
        row.preview_glosses.some((g) => g.toLowerCase().includes(q))
      );
    });
  }, [previewEntries, previewQuery, previewMasteryFilter, entryMasteredMap]);

  const groupedPacks = useMemo(() => {
    const all = registry?.packs ?? [];
    const juniorTextbooks = all
      .filter((p) => p.pack_type === 'textbook' && p.textbook_volume?.startsWith('g'))
      .sort(
        (a, b) =>
          VOLUME_ORDER.indexOf(a.textbook_volume ?? '') -
          VOLUME_ORDER.indexOf(b.textbook_volume ?? '')
      );
    const seniorTextbooks = all
      .filter((p) => p.pack_type === 'textbook' && p.textbook_volume?.startsWith('hs_'))
      .sort(
        (a, b) =>
          VOLUME_ORDER.indexOf(a.textbook_volume ?? '') -
          VOLUME_ORDER.indexOf(b.textbook_volume ?? '')
      );
    const extraDicts = all.filter((p) => p.pack_type === 'extra');
    return { juniorTextbooks, seniorTextbooks, extraDicts };
  }, [registry]);

  const handleSelectWordbook = async (wordbookId: string) => {
    const cur = await ensureDefaultSettings(db);
    await db.settings.put({ ...cur, activeWordbookId: wordbookId });
  };

  const handleOpenPreview = async (summary: WordbookSummary) => {
    setPreviewSummary(summary);
    setPreviewQuery('');
    setPreviewMasteryFilter('all');
    setPreviewLoading(true);
    try {
      const rows = await getWordbookPreviewEntries(summary.wordbook.entry_ids);
      setPreviewEntries(rows);
    } finally {
      setPreviewLoading(false);
    }
  };

  const handleInstall = async (packId: string) => {
    const item = registry?.packs.find((p) => p.pack_id === packId);
    if (!item) return;
    setBusyPackId(packId);
    setPackError(null);
    try {
      await installPack(item);
    } catch (err) {
      setPackError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyPackId(null);
    }
  };

  const handleUninstall = async (packId: string) => {
    setConfirmUninstallPackId(null);
    setBusyPackId(packId);
    setPackError(null);
    try {
      await removePack(packId);
    } catch (err) {
      setPackError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyPackId(null);
    }
  };

  const formatSize = (bytes: number) => {
    if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
    return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  };

  const renderPackRow = (pack: RegistryPackItem) => {
    const installed = installedMap.get(pack.pack_id);
    const isBusy = busyPackId === pack.pack_id;
    const isExtraDict = pack.pack_id === EXTRA_DICT_PACK_ID;

    const titleText =
      pack.textbook_volume ? getTextbookFullLabel(pack.textbook_volume) : pack.title;
    const countsText = formatPackCountsSubtitle(pack.counts_preview);
    const subtitleParts = [countsText, formatSize(pack.total_size_bytes)].filter(Boolean);
    if (isExtraDict) {
      subtitleParts.push('不进入刷题队列');
    }
    const subtitleText = subtitleParts.join(' · ');

    return (
      <div
        key={pack.pack_id}
        className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center justify-between gap-3"
        style={{ borderRadius: 'var(--sd-radius-md)' }}
      >
        <div className="min-w-0">
          <div className="text-sm font-semibold truncate">{titleText}</div>
          <div className="text-xs text-[var(--sd-text-muted)] truncate mt-0.5 tabular-nums">
            {subtitleText}
          </div>
        </div>

        {installed ? (
          <div className="flex items-center gap-1.5 shrink-0">
            <span
              className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-medium bg-[var(--sd-success-bg)] text-[var(--sd-success)]"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Check className="w-3.5 h-3.5" />
              已安装
            </span>
            <button
              type="button"
              disabled={Boolean(busyPackId)}
              onClick={() => {
                if (isExtraDict) {
                  setConfirmUninstallPackId(pack.pack_id);
                } else {
                  void handleUninstall(pack.pack_id);
                }
              }}
              title="卸载内容（保留个人学习进度）"
              aria-label={`卸载 ${titleText}`}
              className="w-9 h-9 flex items-center justify-center border border-[var(--sd-border)] text-[var(--sd-text-muted)] hover:text-[var(--sd-error)] hover:border-[var(--sd-error)]"
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Trash2 className="w-4 h-4" />
            </button>
          </div>
        ) : (
          <button
            type="button"
            disabled={Boolean(busyPackId)}
            onClick={() => void handleInstall(pack.pack_id)}
            className="shrink-0 min-h-[38px] px-3 border border-[var(--sd-primary)] text-[var(--sd-primary)] text-xs font-semibold inline-flex items-center gap-1 hover:bg-[var(--sd-primary-container)] disabled:opacity-50 tabular-nums"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            <Download className="w-3.5 h-3.5" />
            {isBusy && progress && progress.packId === pack.pack_id
              ? progress.phase === 'committing'
                ? '写入中…'
                : `${progress.completedShards}/${progress.totalShards}`
              : `下载 ${formatSize(pack.total_size_bytes)}`}
          </button>
        )}
      </div>
    );
  };

  return (
    <AppShell wideDesktop>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 h-14 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <div className="flex items-center gap-2">
          <Library className="w-5 h-5 text-[var(--sd-primary)]" />
          <h1 className="text-lg font-bold font-reading">词书书架 · 分册管理</h1>
        </div>
        <span
          className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-medium bg-[var(--sd-success-bg)] text-[var(--sd-success)] tabular-nums"
          style={{ borderRadius: 'var(--sd-radius-pill)' }}
        >
          <WifiOff className="w-3.5 h-3.5" />
          已装 {installedPacks?.length ?? 0} 包
        </span>
      </header>

      <main className="px-4 py-4 space-y-5">
        {/* Pinned Active Wordbook Hero Card */}
        {activeSummary && (
          <section
            className="relative bg-[var(--sd-surface)] border border-[var(--sd-primary)]/50 p-4 overflow-hidden"
            style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
            aria-label="当前在学词书"
          >
            <div className="absolute left-0 top-3 bottom-3 w-1 bg-[var(--sd-primary)] rounded-r-full" />
            <div className="pl-2 space-y-3">
              <div className="flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1 text-xs font-bold text-[var(--sd-primary)]">
                  <BookmarkCheck className="w-4 h-4" />
                  当前在学
                </span>
                <span
                  className="px-2.5 py-0.5 text-xs font-semibold bg-[var(--sd-primary-container)] text-[var(--sd-primary)] tabular-nums"
                  style={{ borderRadius: 'var(--sd-radius-pill)' }}
                >
                  待复习 {activeSummary.dueCount} 项
                </span>
              </div>

              <div>
                <h2 className="text-lg font-bold font-reading">{activeSummary.wordbook.title}</h2>
                <p className="text-xs text-[var(--sd-text-muted)] mt-0.5 line-clamp-2">
                  {activeSummary.wordbook.description}
                </p>
              </div>

              {(() => {
                const pct =
                  activeSummary.totalTargets > 0
                    ? Math.round((activeSummary.masteredCount / activeSummary.totalTargets) * 100)
                    : 0;
                return (
                  <div className="space-y-1">
                    <div className="flex justify-between text-xs">
                      <span className="text-[var(--sd-text-secondary)]">
                        已掌握 <strong className="tabular-nums">{activeSummary.masteredCount}</strong> /{' '}
                        <span className="tabular-nums">{activeSummary.totalTargets}</span> 义项
                      </span>
                      <span className="tabular-nums font-semibold text-[var(--sd-secondary)]">{pct}%</span>
                    </div>
                    <div className="w-full h-2 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                      <div
                        className="h-full bg-[var(--sd-secondary)] rounded-full transition-all"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>
                );
              })()}

              <div className="flex gap-2.5 pt-0.5">
                {activeSummary.wordbook.entry_ids.length > 0 && (
                  <button
                    type="button"
                    onClick={() => void handleOpenPreview(activeSummary)}
                    className="px-3.5 min-h-[42px] border border-[var(--sd-border)] bg-[var(--sd-surface-variant)]/55 text-xs font-semibold inline-flex items-center gap-1.5 hover:border-[var(--sd-primary)]"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <Eye className="w-4 h-4" />
                    预览词表
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => navigate(`/study?wordbook=${activeSummary.wordbook.wordbook_id}`)}
                  className="flex-1 min-h-[42px] px-4 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:opacity-95"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <Play className="w-4 h-4" />
                  继续刷题
                </button>
              </div>
            </div>
          </section>
        )}

        {/* Stage Segmented Control */}
        <section aria-label="词书分类">
          <div
            className="grid grid-cols-3 p-1 bg-[var(--sd-surface-variant)] border border-[var(--sd-border)]"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
          >
            {[
              { key: 'junior', label: '初中中考' },
              { key: 'senior', label: '高中高考' },
              { key: 'grammar_special', label: '语法专项' },
            ].map((tab) => {
              const active = effectiveStageFilter === tab.key;
              return (
                <button
                  key={tab.key}
                  type="button"
                  onClick={() => setStageFilter(tab.key as 'junior' | 'senior' | 'grammar_special')}
                  className={`py-2 px-3 text-sm font-medium transition-all ${
                    active
                      ? 'bg-[var(--sd-surface-elevated)] text-[var(--sd-primary)] border border-[var(--sd-border)] font-semibold'
                      : 'text-[var(--sd-text-secondary)] border border-transparent'
                  }`}
                  style={{
                    borderRadius: 'var(--sd-radius-md)',
                    boxShadow: active ? 'var(--sd-shadow-sm)' : 'none',
                  }}
                >
                  {tab.label}
                </button>
              );
            })}
          </div>
        </section>

        {/* Bookshelf 2-Column Wordbook Cards */}
        <section className="grid grid-cols-1 sm:grid-cols-2 gap-3" aria-label="词书列表">
          {filteredWordbooks.map((summary) => {
            const { wordbook, totalTargets, masteredCount, dueCount } = summary;
            const isActive = settings?.activeWordbookId === wordbook.wordbook_id;
            const pct = totalTargets > 0 ? Math.round((masteredCount / totalTargets) * 100) : 0;

            return (
              <div
                key={wordbook.wordbook_id}
                className={`bg-[var(--sd-surface)] border p-3.5 flex flex-col justify-between gap-3 transition-all ${
                  isActive ? 'border-[var(--sd-primary)]' : 'border-[var(--sd-border)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
              >
                <div className="space-y-2">
                  <div className="flex items-center justify-between gap-2">
                    <span
                      className={`text-[11px] font-semibold px-2 py-0.5 rounded ${
                        isActive
                          ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)]'
                          : 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)]'
                      }`}
                    >
                      {wordbook.kind === 'grammar_special' ? '语法专项' : '核心词书'}
                    </span>
                    {wordbook.entry_ids.length > 0 && (
                      <button
                        type="button"
                        onClick={() => void handleOpenPreview(summary)}
                        className="text-[11px] font-medium px-2 py-0.5 bg-[var(--sd-surface-variant)] text-[var(--sd-primary)] rounded hover:opacity-85"
                      >
                        预览词表
                      </button>
                    )}
                  </div>

                  <div>
                    <h3 className="text-base font-bold font-reading leading-snug">
                      {wordbook.title}
                    </h3>
                    <p className="text-xs text-[var(--sd-text-muted)] line-clamp-2 mt-0.5">
                      {wordbook.description}
                    </p>
                  </div>
                </div>

                <div className="space-y-2.5">
                  <div className="space-y-1">
                    <div className="flex justify-between text-xs">
                      <span className="text-[var(--sd-text-muted)] tabular-nums">
                        {masteredCount} / {totalTargets} · 待复习 {dueCount}
                      </span>
                      <span className="tabular-nums font-semibold text-[var(--sd-secondary)]">
                        {pct}%
                      </span>
                    </div>
                    <div className="w-full h-1.5 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                      <div
                        className="h-full bg-[var(--sd-secondary)] rounded-full transition-all"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>

                  <div className="flex gap-2">
                    <button
                      type="button"
                      disabled={isActive}
                      onClick={() => void handleSelectWordbook(wordbook.wordbook_id)}
                      className={`flex-1 min-h-[36px] px-2 text-xs font-semibold border rounded ${
                        isActive
                          ? 'bg-[var(--sd-success-bg)] text-[var(--sd-success)] border-transparent'
                          : 'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-primary)] border-[var(--sd-border)] hover:border-[var(--sd-primary)]'
                      }`}
                    >
                      {isActive ? '当前在学 ✓' : '设为当前'}
                    </button>
                    <button
                      type="button"
                      onClick={async () => {
                        await handleSelectWordbook(wordbook.wordbook_id);
                        navigate(`/study?wordbook=${wordbook.wordbook_id}`);
                      }}
                      className="min-h-[36px] px-3.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold rounded hover:opacity-95"
                    >
                      开始刷题
                    </button>
                  </div>
                </div>
              </div>
            );
          })}
        </section>

        {/* Grouped Resource Packs Management (Junior 6 / Senior 5 / Extra Dict) */}
        <section className="space-y-3" aria-label="扩展包与教材分册管理">
          <button
            type="button"
            onClick={() => setPacksExpanded((v) => !v)}
            className="w-full bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] px-3.5 py-2.5 flex items-center justify-between text-left"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div>
              <div className="text-sm font-bold font-reading">扩展词典与统编教材分册</div>
              <div className="text-[11px] text-[var(--sd-text-muted)]">
                初中 {groupedPacks.juniorTextbooks.length} 册 · 高中 {groupedPacks.seniorTextbooks.length} 册 · 扩展词典 {groupedPacks.extraDicts.length} 项（卸载保留个人记录）
              </div>
            </div>
            {packsExpanded ? <ChevronUp className="w-4 h-4" /> : <ChevronDown className="w-4 h-4" />}
          </button>

          {packError && (
            <div className="p-3 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
              {packError}
            </div>
          )}

          {packsExpanded && (
            <div className="space-y-4">
              {groupedPacks.extraDicts.length > 0 && (
                <div className="space-y-2">
                  <h3 className="text-xs font-semibold text-[var(--sd-text-secondary)] px-0.5">
                    扩展词典（全库秒查 · 不入刷题队列）
                  </h3>
                  <div className="space-y-2">{groupedPacks.extraDicts.map(renderPackRow)}</div>
                </div>
              )}

              {groupedPacks.juniorTextbooks.length > 0 && (
                <div className="space-y-2">
                  <h3 className="text-xs font-semibold text-[var(--sd-text-secondary)] px-0.5">
                    初中统编版精读分册（{groupedPacks.juniorTextbooks.length} 册）
                  </h3>
                  <div className="space-y-2">{groupedPacks.juniorTextbooks.map(renderPackRow)}</div>
                </div>
              )}

              {groupedPacks.seniorTextbooks.length > 0 && (
                <div className="space-y-2">
                  <h3 className="text-xs font-semibold text-[var(--sd-text-secondary)] px-0.5">
                    高中统编版精读分册（{groupedPacks.seniorTextbooks.length} 册）
                  </h3>
                  <div className="space-y-2">{groupedPacks.seniorTextbooks.map(renderPackRow)}</div>
                </div>
              )}
            </div>
          )}
        </section>
      </main>

      {/* Wordbook Vocabulary Preview Modal */}
      {previewSummary && (
        <div
          className="fixed inset-0 z-50 bg-black/50 flex items-end sm:items-center justify-center sm:p-4"
          onClick={() => setPreviewSummary(null)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label={`${previewSummary.wordbook.title} 词表预览`}
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] w-full max-w-lg max-h-[82vh] flex flex-col"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="p-4 border-b border-[var(--sd-divider)] flex items-center justify-between gap-2">
              <div className="min-w-0">
                <h2 className="text-base font-bold font-reading truncate">
                  {previewSummary.wordbook.title} · 词表预览
                </h2>
                <p className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                  共 {previewSummary.wordbook.entry_ids.length} 核心词 · {previewSummary.totalTargets} 考纲义项
                </p>
              </div>
              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="button"
                  onClick={async () => {
                    const wbId = previewSummary.wordbook.wordbook_id;
                    setPreviewSummary(null);
                    await handleSelectWordbook(wbId);
                    navigate(`/study?wordbook=${wbId}`);
                  }}
                  className="px-3 py-1.5 text-xs font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)] rounded"
                >
                  开始刷题
                </button>
                <button
                  type="button"
                  onClick={() => setPreviewSummary(null)}
                  aria-label="关闭词表预览"
                  className="p-1.5 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>
            </div>

            <div className="px-4 py-2.5 border-b border-[var(--sd-divider)] space-y-2">
              <div className="relative">
                <Search className="w-3.5 h-3.5 text-[var(--sd-text-muted)] absolute left-2.5 top-1/2 -translate-y-1/2" />
                <input
                  type="text"
                  value={previewQuery}
                  onChange={(e) => setPreviewQuery(e.target.value)}
                  placeholder="搜索字头、拼音或释义…"
                  className="w-full pl-8 pr-8 py-1.5 text-xs bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded-md focus:outline-none focus:border-[var(--sd-primary)]"
                />
                {previewQuery && (
                  <button
                    type="button"
                    onClick={() => setPreviewQuery('')}
                    aria-label="清空预览搜索"
                    className="absolute right-2 top-1/2 -translate-y-1/2 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                )}
              </div>
              <div className="flex items-center justify-between gap-2">
                <div className="flex gap-1.5">
                  {(
                    [
                      { key: 'all', label: '全部' },
                      { key: 'unmastered', label: '未掌握' },
                      { key: 'mastered', label: '已掌握' },
                    ] as const
                  ).map((f) => (
                    <button
                      key={f.key}
                      type="button"
                      onClick={() => setPreviewMasteryFilter(f.key)}
                      className={`px-2.5 py-1 text-[11px] rounded-full border ${
                        previewMasteryFilter === f.key
                          ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40 font-semibold'
                          : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                      }`}
                    >
                      {f.label}
                    </button>
                  ))}
                </div>
                <span className="text-[11px] text-[var(--sd-text-muted)] tabular-nums">
                  显示 {filteredPreviewEntries.length} / {previewEntries.length} 词
                </span>
              </div>
            </div>

            <div className="flex-1 overflow-y-auto p-3 space-y-2">
              {previewLoading ? (
                <div className="py-10 text-center text-xs text-[var(--sd-text-muted)]">
                  正在读取词表…
                </div>
              ) : filteredPreviewEntries.length === 0 ? (
                <div className="py-10 text-center text-xs text-[var(--sd-text-muted)]">
                  未找到匹配的词条
                </div>
              ) : (
                filteredPreviewEntries.map((row) => {
                  const m = entryMasteredMap.get(row.entry_id);
                  return (
                    <Link
                      key={row.entry_id}
                      to={`/lexicon/${row.entry_id}`}
                      onClick={() => setPreviewSummary(null)}
                      className="flex items-center gap-3 p-2.5 bg-[var(--sd-surface-variant)]/50 border border-[var(--sd-divider)] rounded hover:border-[var(--sd-primary)]"
                    >
                      <span className="text-lg font-bold font-reading text-[var(--sd-primary)] w-7 text-center shrink-0">
                        {row.char}
                      </span>
                      <div className="flex-1 min-w-0">
                        <div className="text-xs text-[var(--sd-pinyin-text)] font-medium truncate">
                          {row.pinyin_display}
                        </div>
                        <div className="text-xs text-[var(--sd-text-secondary)] truncate">
                          {row.preview_glosses.join('；')}
                        </div>
                      </div>
                      <span className="text-[11px] text-[var(--sd-text-muted)] tabular-nums shrink-0">
                        {m && m.total > 0 ? `已掌握 ${m.mastered}/${m.total}` : `${row.total_senses} 义`}
                      </span>
                    </Link>
                  );
                })
              )}
            </div>
          </div>
        </div>
      )}

      {/* Uninstall Confirmation Modal for Extra Pack */}
      {confirmUninstallPackId && (
        <div
          className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4"
          onClick={() => setConfirmUninstallPackId(null)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="确认卸载扩展词典包"
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] max-w-sm w-full p-5 space-y-3"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <h2 className="text-base font-bold">卸载扩展词典包？</h2>
            <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
              卸载后将释放本地存储空间，核心 274 考纲词库、您的学习进度与收藏记录均完整保留，随时可重新下载。
            </p>
            <div className="flex justify-end gap-2 pt-1">
              <button
                type="button"
                onClick={() => setConfirmUninstallPackId(null)}
                className="px-3.5 py-2 text-xs border border-[var(--sd-border)] rounded"
              >
                取消
              </button>
              <button
                type="button"
                onClick={() => void handleUninstall(confirmUninstallPackId)}
                className="px-3.5 py-2 text-xs bg-[var(--sd-error)] text-[var(--sd-on-error)] rounded font-semibold"
              >
                确认卸载
              </button>
            </div>
          </div>
        </div>
      )}
    </AppShell>
  );
}
