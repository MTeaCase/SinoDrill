import { useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { ArrowLeft, Download, Upload } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { ThemeSwitcherCard } from '@/components/ThemeSwitcherCard';
import { exportBackup, importBackup, type BackupImportMode } from '@/core/backup';
import { db } from '@/db/schema';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';

export function SettingsPage() {
  const navigate = useNavigate();
  const { registry, installPack } = usePackBootstrap();
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const [importMode, setImportMode] = useState<BackupImportMode>('smart_merge');
  const [overwriteSettings, setOverwriteSettings] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [missingPackIds, setMissingPackIds] = useState<string[]>([]);

  const updateSetting = async (patch: Record<string, unknown>) => {
    await db.settings.update('user', patch);
  };

  const handleExport = async () => {
    setErrorMessage(null);
    try {
      const payload = await exportBackup(db);
      const blob = new Blob([JSON.stringify(payload, null, 2)], {
        type: 'application/json',
      });
      const url = URL.createObjectURL(blob);
      const now = new Date();
      const stamp = now.toISOString().replace(/[-:]/g, '').slice(0, 15);
      const a = document.createElement('a');
      a.href = url;
      a.download = `sinodrill-backup-v1-${stamp}.json`;
      a.click();
      URL.revokeObjectURL(url);
      setStatusMessage('已导出跨端兼容备份文件（sinodrill-backup-v1.json）');
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : String(err));
    }
  };

  const handleImportFile = async (file: File) => {
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const text = await file.text();
      const parsed = JSON.parse(text);
      const summary = await importBackup(db, parsed, {
        mode: importMode,
        overwriteSettings,
      });
      setMissingPackIds(summary.missingPackIds);
      setStatusMessage(
        `导入成功（${
          importMode === 'smart_merge' ? '智能合并' : '完全覆盖'
        }）：义项状态 ${summary.senseStatesCount} 条，语法题状态 ${summary.drillStatesCount} 条，日志 ${summary.reviewLogsCount} 条。`
      );
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : String(err));
    }
  };

  const handleDownloadMissingPacks = async () => {
    if (!registry) return;
    for (const packId of missingPackIds) {
      const item = registry.packs.find((p) => p.pack_id === packId);
      if (item) await installPack(item);
    }
    setMissingPackIds([]);
    setStatusMessage('缺失的教材分册包已全部下载，原有进度已自动激活！');
  };

  return (
    <AppShell hideBottomNav>
      <header className="px-4 py-3 flex items-center gap-3 border-b border-[var(--sd-divider)]">
        <button
          type="button"
          onClick={() => navigate(-1)}
          aria-label="返回"
          className="w-10 h-10 flex items-center justify-center"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>
        <h1 className="text-lg font-bold font-reading">设置与跨端数据备份</h1>
      </header>

      <main className="px-4 py-4 space-y-5">
        <ThemeSwitcherCard />

        {/* Study & TTS Settings */}
        {settings && (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-4"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
          >
            <h2 className="text-sm font-semibold">学习配额与朗读参数</h2>

            <div className="flex items-center justify-between gap-3">
              <div>
                <div className="text-sm">每日新学上限</div>
                <div className="text-xs text-[var(--sd-text-muted)]">默认 15 义项</div>
              </div>
              <input
                type="number"
                min={1}
                max={200}
                value={settings.dailyNewLimit}
                onChange={(e) =>
                  void updateSetting({ dailyNewLimit: Math.max(1, Math.min(200, Number(e.target.value) || 15)) })
                }
                className="w-20 px-2.5 py-1.5 text-sm text-right tabular-nums bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded"
              />
            </div>

            <div className="flex items-center justify-between gap-3">
              <div>
                <div className="text-sm">每日复习上限</div>
                <div className="text-xs text-[var(--sd-text-muted)]">默认 80 义项</div>
              </div>
              <input
                type="number"
                min={1}
                max={500}
                value={settings.dailyReviewLimit}
                onChange={(e) =>
                  void updateSetting({
                    dailyReviewLimit: Math.max(1, Math.min(500, Number(e.target.value) || 80)),
                  })
                }
                className="w-20 px-2.5 py-1.5 text-sm text-right tabular-nums bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded"
              />
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-sm">
                <span>系统 TTS 语速</span>
                <span className="tabular-nums font-semibold text-[var(--sd-primary)]">
                  {settings.ttsRate.toFixed(2)}x
                </span>
              </div>
              <input
                type="range"
                min={0.5}
                max={1.5}
                step={0.02}
                value={settings.ttsRate}
                onChange={(e) => void updateSetting({ ttsRate: Number(e.target.value) })}
                className="w-full accent-[var(--sd-primary)]"
              />
            </div>

            <label className="flex items-center justify-between gap-3 cursor-pointer">
              <div>
                <div className="text-sm">FSRS 复习间隔微调（Fuzz）</div>
                <div className="text-xs text-[var(--sd-text-muted)]">
                  开启后会在到期日附近轻微随机打散（默认关闭以保证双端绝对一致）
                </div>
              </div>
              <input
                type="checkbox"
                checked={settings.enableFuzz}
                onChange={(e) => void updateSetting({ enableFuzz: e.target.checked })}
                className="w-5 h-5 accent-[var(--sd-primary)]"
              />
            </label>
          </section>
        )}

        {/* Cross-Platform Backup */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-4"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <div>
            <h2 className="text-sm font-semibold">Web ↔ Android 跨端进度备份（v1）</h2>
            <p className="text-xs text-[var(--sd-text-muted)] mt-1">
              导出 sinodrill-backup-v1.json，可在 Web 端与 Android 端无损互导；尚未安装的教材分册进度也会作为孤立状态安全保留。
            </p>
          </div>

          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => void handleExport()}
              className="flex-1 min-h-[44px] px-4 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold inline-flex items-center justify-center gap-1.5"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <Download className="w-4 h-4" />
              导出进度备份
            </button>
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="flex-1 min-h-[44px] px-4 border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-sm font-semibold inline-flex items-center justify-center gap-1.5"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <Upload className="w-4 h-4" />
              导入备份文件
            </button>
            <input
              ref={fileInputRef}
              type="file"
              accept="application/json,.json"
              className="hidden"
              onChange={(e) => {
                const f = e.target.files?.[0];
                if (f) void handleImportFile(f);
                e.target.value = '';
              }}
            />
          </div>

          <div className="space-y-2 pt-1 border-t border-[var(--sd-divider)]">
            <div className="text-xs font-medium text-[var(--sd-text-secondary)]">导入合并策略</div>
            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                onClick={() => setImportMode('smart_merge')}
                className={`py-2 px-3 text-xs border rounded ${
                  importMode === 'smart_merge'
                    ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)] font-semibold'
                    : 'bg-[var(--sd-surface-variant)]/50 border-[var(--sd-border)]'
                }`}
              >
                智能合并（默认）
              </button>
              <button
                type="button"
                onClick={() => setImportMode('replace_all')}
                className={`py-2 px-3 text-xs border rounded ${
                  importMode === 'replace_all'
                    ? 'bg-[var(--sd-error-bg)] text-[var(--sd-error)] border-[var(--sd-error)] font-semibold'
                    : 'bg-[var(--sd-surface-variant)]/50 border-[var(--sd-border)]'
                }`}
              >
                完全覆盖本地
              </button>
            </div>
            <label className="flex items-center gap-2 text-xs text-[var(--sd-text-secondary)] cursor-pointer">
              <input
                type="checkbox"
                checked={overwriteSettings}
                onChange={(e) => setOverwriteSettings(e.target.checked)}
                className="accent-[var(--sd-primary)]"
              />
              同时覆盖本地主题、语速与学习配额设置
            </label>
          </div>

          {statusMessage && (
            <div className="p-3 text-xs bg-[var(--sd-success-bg)] text-[var(--sd-success)] rounded-lg">
              {statusMessage}
            </div>
          )}

          {errorMessage && (
            <div className="p-3 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
              {errorMessage}
            </div>
          )}

          {missingPackIds.length > 0 && (
            <div className="p-3 text-xs bg-[var(--sd-warning-bg)] text-[var(--sd-warning)] rounded-lg flex items-center justify-between gap-2">
              <span>
                备份包含尚未下载的分册（{missingPackIds.join(', ')}），对应进度已安全保存。
              </span>
              <button
                type="button"
                onClick={() => void handleDownloadMissingPacks()}
                className="px-2.5 py-1 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] rounded font-semibold shrink-0"
              >
                一键下载
              </button>
            </div>
          )}
        </section>
      </main>
    </AppShell>
  );
}
