import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { BookOpen, ChevronRight, Download } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { getTextbookShortLabel } from '@/core/labels';
import { db } from '@/db/schema';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';

export function PassagesPage() {
  const { registry, installPack, progress } = usePackBootstrap();
  const [stageTab, setStageTab] = useState<'all' | 'junior' | 'senior'>('all');
  const [busyPackId, setBusyPackId] = useState<string | null>(null);
  const [installError, setInstallError] = useState<string | null>(null);

  const passages = useLiveQuery(() => db.passages.toArray(), []);
  const installedPacks = useLiveQuery(() => db.installed_packs.toArray(), []);

  const installedSet = useMemo(
    () => new Set((installedPacks ?? []).map((p) => p.pack_id)),
    [installedPacks]
  );

  const textbookPacks = useMemo(
    () => (registry?.packs ?? []).filter((p) => p.pack_type === 'textbook'),
    [registry]
  );

  const filteredPassages = useMemo(() => {
    return (passages ?? []).filter((p) => {
      if (stageTab !== 'all' && p.stage !== stageTab) return false;
      return true;
    });
  }, [passages, stageTab]);

  const missingTextbookPacks = textbookPacks.filter((p) => !installedSet.has(p.pack_id));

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

  return (
    <AppShell>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 pt-4 pb-3 space-y-3 border-b border-[var(--sd-divider)]">
        <div className="flex items-center justify-between">
          <h1 className="text-lg font-bold font-reading">统编版初高中课文精读</h1>
          <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
            已安装 {passages?.length ?? 0} 篇（共 11 册 101 篇）
          </span>
        </div>

        <div className="flex gap-2">
          {[
            { key: 'all', label: '全部篇目' },
            { key: 'junior', label: '初中七—九年级' },
            { key: 'senior', label: '高中必修/选择性必修' },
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
      </header>

      <main className="px-4 py-3 space-y-4">
        {installError && (
          <div className="p-3 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
            {installError}
          </div>
        )}

        {/* Installed Passages List */}
        {filteredPassages.length > 0 ? (
          <section className="space-y-2">
            {filteredPassages.map((p) => (
              <Link
                key={p.passage_id}
                to={`/passages/${p.passage_id}`}
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center justify-between gap-3 hover:border-[var(--sd-primary)] transition-all"
                style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-reading font-semibold text-base truncate">{p.title}</span>
                    <span className="text-[11px] px-1.5 py-0.5 bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded">
                      {getTextbookShortLabel(p.textbook_volume)}
                    </span>
                  </div>
                  <div className="text-xs text-[var(--sd-text-muted)] mt-0.5">
                    {p.dynasty} · {p.author}
                    {p.unit_title ? ` · ${p.unit_title}` : ''} · {p.paragraphs.length} 段
                  </div>
                </div>
                <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)] shrink-0" />
              </Link>
            ))}
          </section>
        ) : (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-5 text-center space-y-2"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
          >
            <BookOpen className="w-8 h-8 mx-auto text-[var(--sd-text-muted)]" />
            <div className="text-sm font-semibold">尚未安装对应学段的课文分册包</div>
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
                前往分册管理
              </Link>
            </div>
            <div className="space-y-2">
              {missingTextbookPacks.map((pack) => {
                const isBusy = busyPackId === pack.pack_id;
                const kb = Math.round(pack.total_size_bytes / 1024);
                return (
                  <div
                    key={pack.pack_id}
                    className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3 flex items-center justify-between gap-3"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <div className="min-w-0">
                      <div className="text-sm font-medium truncate">{pack.title}</div>
                      <div className="text-xs text-[var(--sd-text-muted)]">
                        {pack.counts_preview?.passages ?? 0} 篇 · {kb} KB
                      </div>
                    </div>
                    <button
                      type="button"
                      disabled={Boolean(busyPackId)}
                      onClick={() => void handleInstall(pack.pack_id)}
                      className="shrink-0 min-h-[40px] px-3 border border-[var(--sd-primary)] text-[var(--sd-primary)] text-xs font-semibold inline-flex items-center gap-1 hover:bg-[var(--sd-primary-container)] disabled:opacity-50"
                      style={{ borderRadius: 'var(--sd-radius-sm)' }}
                    >
                      <Download className="w-3.5 h-3.5" />
                      {isBusy && progress ? `${progress.completedShards}/${progress.totalShards}` : '安装'}
                    </button>
                  </div>
                );
              })}
            </div>
          </section>
        )}
      </main>
    </AppShell>
  );
}
