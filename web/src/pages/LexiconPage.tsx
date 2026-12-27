import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  Bookmark,
  CheckCircle2,
  ChevronRight,
  CloudDownload,
  Clock,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { SealGlyph } from '@/components/SealGlyph';
import { isMastered } from '@/core/fsrs';
import {
  getLexiconScopeCounts,
  searchLexicon,
  type LexiconCategoryFilter,
  type LexiconScope,
  type LexiconScopeCounts,
} from '@/db/queries';
import { db } from '@/db/schema';
import { EXTRA_DICT_PACK_ID } from '@/packs/packManager';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import type { LexiconIndexRecord } from '@/types/contracts';

const RECENT_SEARCH_KEY = 'sinodrill-lexicon-recent-v1';
const PAGE_SIZE = 60;

function loadRecentSearches(): string[] {
  try {
    const raw = window.localStorage.getItem(RECENT_SEARCH_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed)
      ? parsed.filter((x): x is string => typeof x === 'string' && x.trim().length > 0).slice(0, 8)
      : [];
  } catch {
    return [];
  }
}

function saveRecentSearches(items: string[]): void {
  try {
    window.localStorage.setItem(RECENT_SEARCH_KEY, JSON.stringify(items.slice(0, 8)));
  } catch {
    // ignore storage errors
  }
}

export function LexiconPage() {
  const { registry, progress, installPack, removePack } = usePackBootstrap();
  const [searchParams, setSearchParams] = useSearchParams();

  const initialQ = searchParams.get('q') ?? '';
  const initialScopeParam = searchParams.get('scope');
  const initialScope: LexiconScope =
    initialScopeParam === 'core' ||
    initialScopeParam === 'textbook' ||
    initialScopeParam === 'shuowen'
      ? initialScopeParam
      : 'all';
  const initialCategoryParam = searchParams.get('category');
  const initialCategory: LexiconCategoryFilter =
    initialCategoryParam === 'shici' ||
    initialCategoryParam === 'xuci' ||
    initialCategoryParam === 'compound'
      ? initialCategoryParam
      : 'all';
  const initialLimit = Math.max(PAGE_SIZE, Number(searchParams.get('limit')) || PAGE_SIZE);

  const [inputQuery, setInputQuery] = useState(initialQ);
  const [debouncedQuery, setDebouncedQuery] = useState(initialQ);
  const [scope, setScope] = useState<LexiconScope>(initialScope);
  const [categoryFilter, setCategoryFilter] = useState<LexiconCategoryFilter>(initialCategory);
  const [limit, setLimit] = useState(initialLimit);
  const [recentSearches, setRecentSearches] = useState<string[]>(() => loadRecentSearches());
  const [confirmUninstallExtra, setConfirmUninstallExtra] = useState(false);

  useEffect(() => {
    if (!confirmUninstallExtra) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setConfirmUninstallExtra(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [confirmUninstallExtra]);
  const [dictError, setDictError] = useState<string | null>(null);
  const [dictBusy, setDictBusy] = useState(false);

  const [results, setResults] = useState<LexiconIndexRecord[]>([]);
  const [totalMatched, setTotalMatched] = useState(0);
  const [counts, setCounts] = useState<LexiconScopeCounts>({
    total: 0,
    core: 0,
    textbook: 0,
    shuowen: 0,
  });

  const installedPacks = useLiveQuery(() => db.installed_packs.toArray(), []);
  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);
  const senses = useLiveQuery(() => db.senses.where('pack_id').equals('core-exam-v1').toArray(), []);
  const lexiconTotalCount = useLiveQuery(() => db.lexicon_index.count(), []);
  const bookmarksCount = useLiveQuery(() => db.bookmarks.count(), []);

  const isExtraInstalled = useMemo(
    () => (installedPacks ?? []).some((p) => p.pack_id === EXTRA_DICT_PACK_ID),
    [installedPacks]
  );

  const extraDictPack = useMemo(
    () => (registry?.packs ?? []).find((p) => p.pack_id === EXTRA_DICT_PACK_ID),
    [registry]
  );

  // Build mastered count per core entry_id (extra dict entries have 0 FSRS study state)
  const coreMasteredByEntry = useMemo(() => {
    const stateMap = new Map((senseStates ?? []).map((s) => [s.sense_id, s]));
    const map = new Map<string, number>();
    for (const s of senses ?? []) {
      const st = stateMap.get(s.sense_id);
      if (st && isMastered(st.state, st.stability)) {
        map.set(s.entry_id, (map.get(s.entry_id) ?? 0) + 1);
      }
    }
    return map;
  }, [senses, senseStates]);

  // Debounce search input (instant reset when cleared)
  useEffect(() => {
    if (!inputQuery.trim()) {
      setDebouncedQuery('');
      setLimit(PAGE_SIZE);
      return;
    }
    const timer = window.setTimeout(() => {
      setDebouncedQuery(inputQuery);
      setLimit(PAGE_SIZE);
    }, 180);
    return () => window.clearTimeout(timer);
  }, [inputQuery]);

  // Sync URL query params for back-navigation state preservation
  useEffect(() => {
    const next = new URLSearchParams();
    if (debouncedQuery.trim()) next.set('q', debouncedQuery.trim());
    if (scope !== 'all') next.set('scope', scope);
    if (categoryFilter !== 'all') next.set('category', categoryFilter);
    if (limit > PAGE_SIZE) next.set('limit', String(limit));
    setSearchParams(next, { replace: true });
  }, [debouncedQuery, scope, categoryFilter, limit, setSearchParams]);

  // Execute search on index change, query, scope, category, or limit
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      const res = await searchLexicon({
        query: debouncedQuery,
        scope,
        category: categoryFilter,
        limit,
        offset: 0,
      });
      if (!cancelled) {
        setResults(res.items);
        setTotalMatched(res.totalMatched);
        setCounts(res.counts);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [debouncedQuery, scope, categoryFilter, limit, lexiconTotalCount]);

  // Refresh scope counts whenever pack state updates
  useEffect(() => {
    void getLexiconScopeCounts().then(setCounts);
  }, [lexiconTotalCount, isExtraInstalled]);

  const recordSearch = useCallback((term: string) => {
    const clean = term.trim();
    if (!clean) return;
    setRecentSearches((prev) => {
      const next = [clean, ...prev.filter((x) => x !== clean)].slice(0, 8);
      saveRecentSearches(next);
      return next;
    });
  }, []);

  const handleInstallExtra = async () => {
    if (!extraDictPack) return;
    setDictBusy(true);
    setDictError(null);
    try {
      await installPack(extraDictPack);
    } catch (err) {
      setDictError(err instanceof Error ? err.message : String(err));
    } finally {
      setDictBusy(false);
    }
  };

  const handleUninstallExtra = async () => {
    setConfirmUninstallExtra(false);
    setDictBusy(true);
    setDictError(null);
    try {
      await removePack(EXTRA_DICT_PACK_ID);
    } catch (err) {
      setDictError(err instanceof Error ? err.message : String(err));
    } finally {
      setDictBusy(false);
    }
  };

  const extraSizeMb = extraDictPack
    ? (extraDictPack.total_size_bytes / (1024 * 1024)).toFixed(2)
    : '13.93';

  return (
    <AppShell wideDesktop>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 pt-4 pb-3 space-y-2.5 border-b border-[var(--sd-divider)]">
        <div className="flex items-center justify-between gap-2">
          <h1 className="text-base sm:text-lg font-bold font-reading whitespace-nowrap">
            {isExtraInstalled ? '说文全库 · 字源词典' : '说文小篆 · 字源词典'}
          </h1>
          <div className="flex items-center gap-1.5 shrink-0">
            <Link
              to="/bookmarks"
              className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded-full inline-flex items-center gap-1 whitespace-nowrap"
            >
              <Bookmark className="w-3 h-3 shrink-0" />
              <span>
                <span className="hidden sm:inline">生词</span>收藏夹（{bookmarksCount ?? 0}）
              </span>
            </Link>
            <span
              className="px-2.5 py-1 text-xs font-medium bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] tabular-nums whitespace-nowrap"
              style={{ borderRadius: 'var(--sd-radius-pill)' }}
            >
              {debouncedQuery.trim()
                ? `命中 ${totalMatched} 条`
                : `共 ${counts.total || lexiconTotalCount || 0} 词`}
            </span>
          </div>
        </div>

        {/* Fast Search Input (type="text" avoids native browser double clear icons) */}
        <div className="relative">
          <Search className="w-4 h-4 text-[var(--sd-text-muted)] absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={inputQuery}
            onChange={(e) => setInputQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                recordSearch(inputQuery);
              }
            }}
            placeholder="搜字头 / 无声调拼音(yue, lv) / 部首 / 释义"
            className="w-full min-h-[44px] pl-9 pr-9 text-sm bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-text-primary)] placeholder:text-[var(--sd-text-muted)] focus:outline-none focus:border-[var(--sd-primary)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          />
          {inputQuery && (
            <button
              type="button"
              onClick={() => setInputQuery('')}
              aria-label="清空搜索"
              className="w-8 h-8 flex items-center justify-center absolute right-1.5 top-1/2 -translate-y-1/2 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
            >
              <X className="w-4 h-4" />
            </button>
          )}
        </div>

        {/* Scope Pills */}
        <div className="flex gap-1.5 overflow-x-auto lg:flex-wrap lg:overflow-visible pb-0.5">
          {(isExtraInstalled
            ? [
                { key: 'all', label: `全部(${counts.total})` },
                { key: 'core', label: `考纲核心(${counts.core})` },
                { key: 'textbook', label: `教材关联(${counts.textbook})` },
                { key: 'shuowen', label: `说文扩展(${counts.shuowen})` },
              ]
            : [
                { key: 'all', label: `考纲全库(${counts.total})` },
                { key: 'textbook', label: `含教材注解(${counts.textbook})` },
                { key: 'shuowen', label: '说文全库(未下载)' },
              ]
          ).map((tab) => {
            const active = scope === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => {
                  setScope(tab.key as LexiconScope);
                  setLimit(PAGE_SIZE);
                }}
                className={`px-3 py-1.5 text-xs font-medium border shrink-0 transition-all tabular-nums ${
                  active
                    ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/45'
                    : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-pill)' }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Category Filter Pills */}
        <div className="flex gap-2">
          {[
            { key: 'all', label: '全词性' },
            { key: 'shici', label: '实词' },
            { key: 'xuci', label: '虚词' },
            { key: 'compound', label: '复音词' },
          ].map((tab) => {
            const active = categoryFilter === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => {
                  setCategoryFilter(tab.key as LexiconCategoryFilter);
                  setLimit(PAGE_SIZE);
                }}
                className={`px-3 py-1 text-xs font-medium border transition-all ${
                  active
                    ? 'bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] border-[var(--sd-secondary)]/45'
                    : 'bg-[var(--sd-surface-variant)]/70 text-[var(--sd-text-secondary)] border-transparent'
                }`}
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>
      </header>

      <main className="px-4 py-3 space-y-3">
        {/* Extra Shuowen Dictionary Pack Banner */}
        {!debouncedQuery.trim() && extraDictPack && (
          <section
            className={`border p-3.5 flex items-center justify-between gap-3 ${
              isExtraInstalled
                ? 'bg-[var(--sd-success-bg)]/55 border-[var(--sd-success)]/35'
                : 'bg-[var(--sd-primary-container)]/35 border-[var(--sd-primary)]/35'
            }`}
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-start gap-2.5 min-w-0">
              {isExtraInstalled ? (
                <CheckCircle2 className="w-5 h-5 text-[var(--sd-success)] shrink-0 mt-0.5" />
              ) : (
                <CloudDownload className="w-5 h-5 text-[var(--sd-primary)] shrink-0 mt-0.5" />
              )}
              <div className="min-w-0 space-y-0.5">
                <div className="text-sm font-semibold">
                  {isExtraInstalled
                    ? `已启用《说文》全库（共 ${counts.total} 词条）`
                    : `《说文》全库与教材扩展词典（${
                        extraDictPack.counts_preview?.entries
                          ? `+${extraDictPack.counts_preview.entries.toLocaleString('en-US')} 词条`
                          : '+万余词条'
                      }）`}
                </div>
                <p className="text-xs text-[var(--sd-text-secondary)]">
                  {isExtraInstalled
                    ? '含万字《说文》原文/段注与 11 册课下注释聚合，严格隔离，不混入每日刷题队列。'
                    : `按需下载（${extraSizeMb} MB），支持全库查词与课文点字即查，不进入每日刷题队列。`}
                </p>
                {dictError && (
                  <p className="text-xs text-[var(--sd-error)]">{dictError}</p>
                )}
              </div>
            </div>

            {isExtraInstalled ? (
              <button
                type="button"
                disabled={dictBusy}
                onClick={() => setConfirmUninstallExtra(true)}
                aria-label="卸载《说文》全库扩展词典"
                title="卸载扩展词典（保留核心词库与个人进度）"
                className="w-9 h-9 flex items-center justify-center border border-[var(--sd-border)] bg-[var(--sd-surface)] text-[var(--sd-text-muted)] hover:text-[var(--sd-error)] hover:border-[var(--sd-error)] rounded shrink-0"
              >
                <Trash2 className="w-4 h-4" />
              </button>
            ) : dictBusy && progress?.packId === EXTRA_DICT_PACK_ID ? (
              <span className="text-xs font-semibold text-[var(--sd-primary)] tabular-nums shrink-0">
                {progress.phase === 'committing'
                  ? '写入索引…'
                  : `${progress.completedShards}/${progress.totalShards}`}
              </span>
            ) : (
              <button
                type="button"
                disabled={dictBusy}
                onClick={() => void handleInstallExtra()}
                className="px-3.5 py-2 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold shrink-0 hover:opacity-95 disabled:opacity-50"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                下载全库
              </button>
            )}
          </section>
        )}

        {/* Recent Search Chips */}
        {!debouncedQuery.trim() && recentSearches.length > 0 && (
          <section className="space-y-1.5">
            <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)]">
              <span className="inline-flex items-center gap-1">
                <Clock className="w-3.5 h-3.5" />
                最近查词
              </span>
              <button
                type="button"
                onClick={() => {
                  setRecentSearches([]);
                  saveRecentSearches([]);
                }}
                className="hover:text-[var(--sd-primary)]"
              >
                清空
              </button>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {recentSearches.map((term) => (
                <button
                  key={term}
                  type="button"
                  onClick={() => {
                    setInputQuery(term);
                    recordSearch(term);
                  }}
                  className="px-2.5 py-1 text-xs bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)]"
                  style={{ borderRadius: 'var(--sd-radius-pill)' }}
                >
                  {term}
                </button>
              ))}
            </div>
          </section>
        )}

        {/* Dictionary Entries List */}
        <section className="space-y-2.5">
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-2.5">
            {results.map((item) => {
            const mastered = item.source_tier === 0 ? coreMasteredByEntry.get(item.entry_id) ?? 0 : 0;
            const tierBadge =
              item.source_tier === 0
                ? {
                    text: `考纲 ${mastered}/${item.total_senses}`,
                    cls: 'bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)]',
                  }
                : item.has_textbook_align === 1
                  ? {
                      text: `教材 · ${item.total_senses}义`,
                      cls: 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)]',
                    }
                  : {
                      text: `说文 · ${item.total_senses}义`,
                      cls: 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)]',
                    };

            return (
              <Link
                key={item.entry_id}
                to={`/lexicon/${item.entry_id}`}
                onClick={() => {
                  if (debouncedQuery.trim()) recordSearch(debouncedQuery);
                }}
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
                style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
              >
                <SealGlyph
                  sealGlyphKey={item.seal_glyph_key}
                  tradForm={item.primary_trad_form || item.char}
                  size="sm"
                />
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span className="text-xl font-bold font-reading">{item.char}</span>
                    {item.trad_forms.length > 1 ? (
                      <span className="text-xs px-1.5 py-0.5 bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)] rounded">
                        繁：{item.trad_forms.join(' / ')}
                      </span>
                    ) : (
                      item.primary_trad_form &&
                      item.primary_trad_form !== item.char && (
                        <span className="text-xs text-[var(--sd-text-secondary)] font-reading">
                          繁：{item.primary_trad_form}
                        </span>
                      )
                    )}
                    {item.radical && (
                      <span className="text-[11px] text-[var(--sd-text-muted)]">
                        部首 {item.radical}
                      </span>
                    )}
                    <span className="text-xs text-[var(--sd-pinyin-text)] font-medium truncate">
                      {item.pinyin_display}
                    </span>
                  </div>
                  <p className="text-xs text-[var(--sd-text-muted)] truncate mt-0.5">
                    {item.preview_glosses.join('；') || '点击查看《说文解字》与义项详解'}
                  </p>
                </div>
                <div className="text-right shrink-0 flex items-center gap-1.5">
                  <span
                    className={`text-[11px] font-semibold px-2 py-0.5 tabular-nums ${tierBadge.cls}`}
                    style={{ borderRadius: 'var(--sd-radius-pill)' }}
                  >
                    {tierBadge.text}
                  </span>
                  <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)]" />
                </div>
              </Link>
            );
          })}
          </div>

          {results.length === 0 && (
            <div className="text-center py-12 text-sm text-[var(--sd-text-muted)]">
              未找到匹配的文言词条
              {!isExtraInstalled && extraDictPack && '（可安装上方《说文》全库扩展词典查询万字）'}
            </div>
          )}

          {results.length < totalMatched && (
            <button
              type="button"
              onClick={() => setLimit((prev) => prev + PAGE_SIZE)}
              className="w-full min-h-[44px] border border-[var(--sd-border)] bg-[var(--sd-surface)] text-xs font-semibold text-[var(--sd-primary)] hover:border-[var(--sd-primary)] tabular-nums"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              加载更多（当前显示 {results.length} / {totalMatched} 条）
            </button>
          )}
        </section>
      </main>

      {/* Uninstall Confirmation Modal */}
      {confirmUninstallExtra && (
        <div
          className="fixed inset-0 z-50 bg-[var(--sd-scrim)] flex items-center justify-center p-4"
          onClick={() => setConfirmUninstallExtra(false)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="确认卸载《说文》全库扩展词典"
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] max-w-sm w-full p-5 space-y-3"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <h2 className="text-base font-bold">卸载《说文》全库扩展词典？</h2>
            <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
              卸载后将释放约 {extraSizeMb} MB 本地存储空间；核心 274 考纲词库、您的学习进度和收藏记录均完全保留，随时可重新下载。
            </p>
            <div className="flex justify-end gap-2 pt-1">
              <button
                type="button"
                onClick={() => setConfirmUninstallExtra(false)}
                className="px-3.5 py-2 text-xs border border-[var(--sd-border)] rounded"
              >
                取消
              </button>
              <button
                type="button"
                onClick={() => void handleUninstallExtra()}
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
