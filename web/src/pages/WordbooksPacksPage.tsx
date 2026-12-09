import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { Check, Download, Library, Trash2, WifiOff } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { ThemeSwitcherCard } from '@/components/ThemeSwitcherCard';
import { getWordbookSummaries } from '@/db/queries';
import { db } from '@/db/schema';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';

export function WordbooksPacksPage() {
  const navigate = useNavigate();
  const { registry, installPack, removePack, progress } = usePackBootstrap();
  const [stageFilter, setStageFilter] = useState<'junior' | 'senior' | 'grammar_special'>('senior');
  const [busyPackId, setBusyPackId] = useState<string | null>(null);
  const [packError, setPackError] = useState<string | null>(null);

  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const summaries = useLiveQuery(() => getWordbookSummaries(), []);
  const installedPacks = useLiveQuery(() => db.installed_packs.toArray(), []);

  const installedMap = useMemo(
    () => new Map((installedPacks ?? []).map((p) => [p.pack_id, p])),
    [installedPacks]
  );

  const filteredWordbooks = useMemo(() => {
    return (summaries ?? []).filter((s) => {
      if (stageFilter === 'grammar_special') return s.wordbook.kind === 'grammar_special';
      if (stageFilter === 'junior') return s.wordbook.stage === 'junior';
      return s.wordbook.stage === 'senior';
    });
  }, [summaries, stageFilter]);

  const textbookPacks = useMemo(() => {
    const order = [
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
    return (registry?.packs ?? [])
      .filter((p) => p.pack_type === 'textbook')
      .sort(
        (a, b) =>
          order.indexOf(a.textbook_volume ?? '') - order.indexOf(b.textbook_volume ?? '')
      );
  }, [registry]);

  const handleSelectWordbook = async (wordbookId: string) => {
    await db.settings.update('user', { activeWordbookId: wordbookId });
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

  return (
    <AppShell>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 h-14 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <div className="flex items-center gap-2">
          <Library className="w-5 h-5 text-[var(--sd-primary)]" />
          <h1 className="text-lg font-bold font-reading">词书与教材分册</h1>
        </div>
        <span
          className="inline-flex items-center gap-1 px-2.5 py-1 text-xs font-medium bg-[var(--sd-success-bg)] text-[var(--sd-success)]"
          style={{ borderRadius: 'var(--sd-radius-sm)' }}
        >
          <WifiOff className="w-3.5 h-3.5" />
          离线包就绪
        </span>
      </header>

      <main className="px-4 py-4 space-y-5">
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
              const active = stageFilter === tab.key;
              return (
                <button
                  key={tab.key}
                  type="button"
                  onClick={() => setStageFilter(tab.key as typeof stageFilter)}
                  className={`py-2 px-3 text-sm font-medium transition-all ${
                    active
                      ? 'bg-[var(--sd-surface)] text-[var(--sd-primary)] border border-[var(--sd-border)]'
                      : 'text-[var(--sd-text-secondary)]'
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

        {/* Wordbooks List */}
        <section className="space-y-3">
          {filteredWordbooks.map(({ wordbook, totalTargets, masteredCount, dueCount }) => {
            const isActive = settings?.activeWordbookId === wordbook.wordbook_id;
            const pct = totalTargets > 0 ? Math.round((masteredCount / totalTargets) * 100) : 0;

            return (
              <div
                key={wordbook.wordbook_id}
                className={`relative bg-[var(--sd-surface)] border p-4 overflow-hidden transition-all ${
                  isActive ? 'border-[var(--sd-primary)]' : 'border-[var(--sd-border)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-sm)' }}
              >
                {isActive && (
                  <div className="absolute left-0 top-4 bottom-4 w-1 bg-[var(--sd-primary)] rounded-r-full" />
                )}
                <div className={isActive ? 'pl-2 space-y-3' : 'space-y-3'}>
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs px-2 py-0.5 bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded">
                      {wordbook.kind === 'exam_core'
                        ? '核心考纲 · 已内置'
                        : wordbook.kind === 'grammar_special'
                          ? '语法专项 · 已内置'
                          : '统编版教材词书'}
                    </span>
                    {isActive ? (
                      <span className="text-xs font-semibold text-[var(--sd-primary)]">
                        当前学习中
                      </span>
                    ) : (
                      <button
                        type="button"
                        onClick={() => void handleSelectWordbook(wordbook.wordbook_id)}
                        className="text-xs font-semibold text-[var(--sd-primary)] hover:underline"
                      >
                        设为当前词书
                      </button>
                    )}
                  </div>

                  <div>
                    <h2 className="text-lg font-bold font-reading">{wordbook.title}</h2>
                    <p className="text-xs text-[var(--sd-text-muted)] mt-0.5">
                      {wordbook.description}
                    </p>
                  </div>

                  <div className="space-y-1.5">
                    <div className="flex justify-between text-xs">
                      <span className="text-[var(--sd-text-secondary)]">
                        已掌握{' '}
                        <strong className="tabular-nums text-[var(--sd-text-primary)]">
                          {masteredCount}
                        </strong>{' '}
                        / <span className="tabular-nums">{totalTargets}</span>
                      </span>
                      <span className="tabular-nums font-semibold text-[var(--sd-secondary)]">
                        {pct}%
                      </span>
                    </div>
                    <div className="w-full h-2 bg-[var(--sd-surface-variant)] rounded-full overflow-hidden">
                      <div
                        className="h-full bg-[var(--sd-secondary)] rounded-full transition-all"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>

                  <div className="flex items-center justify-between gap-2 pt-1">
                    <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                      FSRS 今日待复习 {dueCount} 项
                    </span>
                    <button
                      type="button"
                      onClick={async () => {
                        await handleSelectWordbook(wordbook.wordbook_id);
                        navigate(`/study?wordbook=${wordbook.wordbook_id}`);
                      }}
                      className="min-h-[40px] px-4 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold hover:opacity-95"
                      style={{ borderRadius: 'var(--sd-radius-md)' }}
                    >
                      开始刷题
                    </button>
                  </div>
                </div>
              </div>
            );
          })}
        </section>

        {/* 11 TongBian Textbook Packs */}
        <section className="space-y-3">
          <div className="flex items-baseline justify-between">
            <h2 className="text-base font-bold font-reading">统编版教材分册扩展包</h2>
            <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
              共 {textbookPacks.length} 册 · 按需离线下载
            </span>
          </div>

          {packError && (
            <div className="p-3 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
              {packError}
            </div>
          )}

          <div className="space-y-2.5">
            {textbookPacks.map((pack) => {
              const installed = installedMap.get(pack.pack_id);
              const isBusy = busyPackId === pack.pack_id;

              return (
                <div
                  key={pack.pack_id}
                  className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center justify-between gap-3"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <div className="min-w-0">
                    <div className="text-sm font-semibold truncate">{pack.title}</div>
                    <div className="text-xs text-[var(--sd-text-muted)] truncate mt-0.5">
                      {pack.counts_preview?.passages ?? 0} 篇课文 ·{' '}
                      <span className="tabular-nums">{formatSize(pack.total_size_bytes)}</span>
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
                        onClick={() => void handleUninstall(pack.pack_id)}
                        title="卸载分册内容（保留个人学习进度）"
                        aria-label={`卸载 ${pack.title}`}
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
                      {isBusy && progress
                        ? `${progress.completedShards}/${progress.totalShards}`
                        : `下载 ${formatSize(pack.total_size_bytes)}`}
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        </section>

        <ThemeSwitcherCard />
      </main>
    </AppShell>
  );
}
