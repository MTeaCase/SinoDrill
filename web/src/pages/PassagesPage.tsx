import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { Bookmark, BookOpen, ChevronRight, Download, History, Search, X } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { getTextbookFullLabel, getTextbookShortLabel } from '@/core/labels';
import { getLastPassageId } from '@/core/readerPrefs';
import { db } from '@/db/schema';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';

const JUNIOR_VOLUMES = ['g7a', 'g7b', 'g8a', 'g8b', 'g9a', 'g9b'] as const;
const SENIOR_VOLUMES = ['hs_req1', 'hs_req2', 'hs_opt1', 'hs_opt2', 'hs_opt3'] as const;

export function PassagesPage({ embedded = false }: { embedded?: boolean } = {}) {
  const [searchParams, setSearchParams] = useSearchParams();
  const { registry, installPack, progress } = usePackBootstrap();
  const stageParam = searchParams.get('stage');
  const stageTab: 'all' | 'junior' | 'senior' =
    stageParam === 'junior' || stageParam === 'senior' ? stageParam : 'all';
  const volumeFilter = searchParams.get('vol') ?? 'all';
  const searchQuery = searchParams.get('q') ?? '';
  const updateFilterParams = (patch: { stage?: string; vol?: string; q?: string }) => {
    const next = new URLSearchParams(searchParams);
    if (patch.stage !== undefined) {
      if (patch.stage === 'all') next.delete('stage');
      else next.set('stage', patch.stage);
    }
    if (patch.vol !== undefined) {
      if (patch.vol === 'all') next.delete('vol');
      else next.set('vol', patch.vol);
    }
    if (patch.q !== undefined) {
      if (!patch.q) next.delete('q');
      else next.set('q', patch.q);
    }
    setSearchParams(next, { replace: true });
  };
  const setStageTab = (val: 'all' | 'junior' | 'senior') => updateFilterParams({ stage: val });
  const setVolumeFilter = (val: string) => updateFilterParams({ vol: val });
  const setSearchQuery = (val: string) => updateFilterParams({ q: val });
  const [busyPackId, setBusyPackId] = useState<string | null>(null);
  const [installError, setInstallError] = useState<string | null>(null);
  const [lastPassageId] = useState<string | null>(() => getLastPassageId());

  const passages = useLiveQuery(() => db.passages.toArray(), []);
  const installedPacks = useLiveQuery(() => db.installed_packs.toArray(), []);
  const bookmarksCount = useLiveQuery(() => db.bookmarks.count(), []);

  const installedSet = useMemo(
    () => new Set((installedPacks ?? []).map((p) => p.pack_id)),
    [installedPacks]
  );

  const textbookPacks = useMemo(
    () => (registry?.packs ?? []).filter((p) => p.pack_type === 'textbook'),
    [registry]
  );

  const volumeChips = useMemo(() => {
    const chips: Array<{ key: string; label: string }> = [{ key: 'all', label: '全部册次' }];
    if (stageTab !== 'senior') {
      for (const v of JUNIOR_VOLUMES) {
        chips.push({ key: v, label: getTextbookShortLabel(v) });
      }
    }
    if (stageTab !== 'junior') {
      for (const v of SENIOR_VOLUMES) {
        chips.push({ key: v, label: getTextbookShortLabel(v) });
      }
    }
    return chips;
  }, [stageTab]);

  useEffect(() => {
    if (volumeFilter !== 'all' && !volumeChips.some((c) => c.key === volumeFilter)) {
      setVolumeFilter('all');
    }
  }, [volumeChips, volumeFilter]);

  const lastReadPassage = useMemo(() => {
    if (!lastPassageId || !passages?.length) return null;
    return passages.find((p) => p.passage_id === lastPassageId) ?? null;
  }, [lastPassageId, passages]);

  const filteredPassages = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return (passages ?? []).filter((p) => {
      if (stageTab !== 'all' && p.stage !== stageTab) return false;
      if (volumeFilter !== 'all' && p.textbook_volume !== volumeFilter) return false;
      if (!q) return true;
      return (
        p.title.toLowerCase().includes(q) ||
        p.author.toLowerCase().includes(q) ||
        p.dynasty.toLowerCase().includes(q) ||
        (p.unit_title?.toLowerCase().includes(q) ?? false)
      );
    });
  }, [passages, stageTab, volumeFilter, searchQuery]);

  const missingTextbookPacks = useMemo(() => {
    return textbookPacks.filter((p) => {
      if (installedSet.has(p.pack_id)) return false;
      if (stageTab === 'junior') return p.textbook_volume?.startsWith('g');
      if (stageTab === 'senior') return p.textbook_volume?.startsWith('hs_');
      return true;
    });
  }, [textbookPacks, installedSet, stageTab]);

  const handleInstall = async (packId: string) => {
    const item = textbookPacks.find((p) => p.pack_id === packId);
    if (!item) return;
    setBusyPackId(packId);
    setInstallError(null);
    try {
      await installPack(item);
    } catch (err) {
      setInstallError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyPackId(null);
    }
  };

  const content = (
    <>
      <header className={`${embedded ? 'px-4 sm:px-6 pt-3 pb-3 space-y-2.5 border-b border-[var(--sd-divider)]' : 'sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 pt-4 pb-3 space-y-2.5 border-b border-[var(--sd-divider)]'}`}>
        {!embedded && (
          <div className="flex items-center justify-between gap-2">
            <h1 className="text-base sm:text-lg font-bold font-reading whitespace-nowrap">
              课文精读
            </h1>
            <div className="flex items-center gap-2 shrink-0">
              <Link
                to="/bookmarks"
                className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded-full inline-flex items-center gap-1 whitespace-nowrap"
              >
                <Bookmark className="w-3 h-3" />
                收藏夹（{bookmarksCount ?? 0}）
              </Link>
              <span className="text-xs text-[var(--sd-text-muted)] tabular-nums hidden sm:inline whitespace-nowrap">
                已安装 {passages?.length ?? 0} 篇
              </span>
            </div>
          </div>
        )}

        {/* Passage Search */}
        <div className="relative">
          <Search className="w-4 h-4 text-[var(--sd-text-muted)] absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="搜篇名、作者或朝代（如：苏轼）"
            className="w-full min-h-[42px] pl-9 pr-9 text-sm bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-text-primary)] placeholder:text-[var(--sd-text-muted)] focus:outline-none focus:border-[var(--sd-primary)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          />
          {searchQuery && (
            <button
              type="button"
              onClick={() => setSearchQuery('')}
              aria-label="清空课文搜索"
              className="w-8 h-8 flex items-center justify-center absolute right-1.5 top-1/2 -translate-y-1/2 text-[var(--sd-text-muted)]"
            >
              <X className="w-4 h-4" />
            </button>
          )}
        </div>

        {/* Stage Tabs */}
        <div className="flex gap-2">
          {[
            { key: 'all', label: '全部学段' },
            { key: 'junior', label: '初中七—九年级' },
            { key: 'senior', label: '高中必修/选必' },
          ].map((tab) => {
            const active = stageTab === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => setStageTab(tab.key as typeof stageTab)}
                className={`px-3 py-1.5 text-xs font-medium border ${
                  active
                    ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40'
                    : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-pill)' }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Volume Filter Chips (wraps cleanly on desktop, scrollable on mobile) */}
        <div className="flex gap-1.5 overflow-x-auto lg:flex-wrap lg:overflow-visible pb-0.5">
          {volumeChips.map((chip) => {
            const active = volumeFilter === chip.key;
            return (
              <button
                key={chip.key}
                type="button"
                onClick={() => setVolumeFilter(chip.key)}
                className={`px-2.5 py-1 text-[11px] font-medium shrink-0 border transition-all ${
                  active
                    ? 'bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] border-[var(--sd-secondary)]/45'
                    : 'bg-[var(--sd-surface-variant)]/70 text-[var(--sd-text-secondary)] border-transparent'
                }`}
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                {chip.label}
              </button>
            );
          })}
        </div>
      </header>

      <main className="px-4 py-3 space-y-4">
        {installError && (
          <div className="p-3 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
            {installError}
          </div>
        )}

        {/* Continue Last Reading Banner */}
        {lastReadPassage && !searchQuery.trim() && (
          <Link
            to={`/passages/${lastReadPassage.passage_id}`}
            className="bg-[var(--sd-primary-container)]/45 border border-[var(--sd-primary)]/45 p-3.5 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <History className="w-5 h-5 text-[var(--sd-primary)] shrink-0" />
            <div className="flex-1 min-w-0">
              <div className="text-[11px] font-semibold text-[var(--sd-primary)]">上次阅读 · 点击继续精读</div>
              <div className="text-sm font-bold font-reading truncate">
                《{lastReadPassage.title}》 · {lastReadPassage.author} ·{' '}
                {getTextbookShortLabel(lastReadPassage.textbook_volume)}
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
          </Link>
        )}

        {/* Installed Passages List */}
        {filteredPassages.length > 0 ? (
          <section className="grid grid-cols-1 lg:grid-cols-2 gap-2.5">
            {filteredPassages.map((p) => {
              const annCount = p.paragraphs.reduce((acc, para) => acc + para.annotations.length, 0);
              return (
                <Link
                  key={p.passage_id}
                  to={`/passages/${p.passage_id}`}
                  className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center justify-between gap-3 hover:border-[var(--sd-primary)] transition-all"
                  style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-reading font-semibold text-base truncate">{p.title}</span>
                      <span className="text-[11px] px-1.5 py-0.5 bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded shrink-0">
                        {getTextbookShortLabel(p.textbook_volume)}
                      </span>
                    </div>
                    <div className="text-xs text-[var(--sd-text-muted)] mt-0.5 truncate">
                      {p.dynasty} · {p.author}
                      {p.unit_title ? ` · ${p.unit_title}` : ''} · {p.paragraphs.length} 段 · {annCount} 注
                    </div>
                  </div>
                  <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)] shrink-0" />
                </Link>
              );
            })}
          </section>
        ) : (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 text-center space-y-2"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
          >
            <BookOpen className="w-8 h-8 mx-auto text-[var(--sd-text-muted)]" />
            <div className="text-sm font-semibold">
              {searchQuery.trim()
                ? `未找到匹配「${searchQuery.trim()}」的篇目`
                : '尚未安装对应学段 / 册次的课文分册包'}
            </div>
            <p className="text-xs text-[var(--sd-text-muted)]">
              可按需下载下方统编版分册包（离线存储于本地，不占用初始首屏体积）。
            </p>
          </section>
        )}

        {/* Quick Install Missing Textbook Volumes */}
        {missingTextbookPacks.length > 0 && (
          <section className="space-y-2.5 pt-2">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-[var(--sd-text-secondary)]">
                待下载统编版分册（{missingTextbookPacks.length} 册）
              </h2>
              <Link to="/packs" className="text-xs text-[var(--sd-primary)] hover:underline">
                前往词书书架
              </Link>
            </div>
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-2">
              {missingTextbookPacks.map((pack) => {
                const isBusy = busyPackId === pack.pack_id;
                const kb = Math.round(pack.total_size_bytes / 1024);
                const label = pack.textbook_volume
                  ? getTextbookFullLabel(pack.textbook_volume)
                  : pack.title;
                return (
                  <div
                    key={pack.pack_id}
                    className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 flex items-center justify-between gap-3"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <div className="min-w-0">
                      <div className="text-sm font-medium truncate">{label}</div>
                      <div className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                        {pack.counts_preview?.passages ?? 0} 篇课文 · {kb} KB
                      </div>
                    </div>
                    <button
                      type="button"
                      disabled={Boolean(busyPackId)}
                      onClick={() => void handleInstall(pack.pack_id)}
                      className="shrink-0 min-h-[38px] px-3 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold inline-flex items-center gap-1 disabled:opacity-50"
                      style={{ borderRadius: 'var(--sd-radius-sm)' }}
                    >
                      <Download className="w-3.5 h-3.5" />
                      {isBusy && progress
                        ? `${progress.completedShards}/${progress.totalShards}`
                        : '下载'}
                    </button>
                  </div>
                );
              })}
            </div>
          </section>
        )}
      </main>
    </>
  );

  if (embedded) return content;
  return <AppShell wideDesktop>{content}</AppShell>;
}
