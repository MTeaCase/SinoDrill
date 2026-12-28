import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  Bookmark,
  CalendarClock,
  ChevronRight,
  Cloud,
  CloudDownload,
  CloudUpload,
  Copy,
  Download,
  ExternalLink,
  Eye,
  EyeOff,
  KeyRound,
  Library,
  RefreshCw,
  ShieldCheck,
  Smartphone,
  Upload,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Switch } from '@/components/Switch';
import { ThemeSwitcherCard } from '@/components/ThemeSwitcherCard';
import {
  ANDROID_RELEASE_PAGE_FALLBACK,
  fetchLatestAndroidRelease,
  type AndroidVersionManifest,
} from '@/core/androidRelease';
import { exportBackup, importBackup, type BackupImportMode } from '@/core/backup';
import {
  DEFAULT_SYNC_MAX_BYTES,
  generateSyncKey,
  getSyncApiBaseUrl,
  isValidSyncKey,
  loadSyncMeta,
  pullFromCloud,
  pushToCloud,
  saveSyncKey,
  syncWithCloud,
} from '@/core/cloudSync';
import { computeExamCountdown } from '@/core/mistakesAndCountdown';
import { db, updateUserSettings } from '@/db/schema';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import type { ExamGoal, ExamType, UserSettings } from '@/types/contracts';

export function SettingsPage() {
  const { registry, installPack } = usePackBootstrap();
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const bookmarksCount = useLiveQuery(() => db.bookmarks.count(), []);
  const installedPacksCount = useLiveQuery(() => db.installed_packs.count(), []);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const [importMode, setImportMode] = useState<BackupImportMode>('smart_merge');
  const [overwriteSettings, setOverwriteSettings] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [missingPackIds, setMissingPackIds] = useState<string[]>([]);
  const [newLimitDraft, setNewLimitDraft] = useState<string>('');
  const [reviewLimitDraft, setReviewLimitDraft] = useState<string>('');

  useEffect(() => {
    if (settings) {
      setNewLimitDraft(String(settings.dailyNewLimit));
      setReviewLimitDraft(String(settings.dailyReviewLimit));
    }
  }, [settings?.dailyNewLimit, settings?.dailyReviewLimit]);

  // Cloud Sync state
  const initialSyncMeta = loadSyncMeta();
  const [syncKey, setSyncKey] = useState<string>(initialSyncMeta.syncKey);
  const [showSyncKey, setShowSyncKey] = useState(false);
  const [syncEtag, setSyncEtag] = useState<string | null>(initialSyncMeta.etag);
  const [syncUpdatedAt, setSyncUpdatedAt] = useState<string | null>(initialSyncMeta.updatedAt);
  const [syncBackend, setSyncBackend] = useState<string | null>(null);
  const [syncBusy, setSyncBusy] = useState(false);
  const [syncStatus, setSyncStatus] = useState<string | null>(null);
  const [syncError, setSyncError] = useState<string | null>(null);
  const [backupSizeBytes, setBackupSizeBytes] = useState<number | null>(null);
  const syncApiBaseUrl = getSyncApiBaseUrl();
  const syncKeyValid = isValidSyncKey(syncKey);

  const senseCount = useLiveQuery(() => db.sense_states.count(), []) ?? 0;
  const drillCount = useLiveQuery(() => db.drill_states.count(), []) ?? 0;
  const logCount = useLiveQuery(() => db.review_logs.count(), []) ?? 0;

  useEffect(() => {
    let cancelled = false;
    void exportBackup(db)
      .then((payload) => {
        if (cancelled) return;
        const size = new TextEncoder().encode(JSON.stringify(payload)).byteLength;
        setBackupSizeBytes(size);
      })
      .catch(() => {
        if (!cancelled) setBackupSizeBytes(null);
      });
    return () => {
      cancelled = true;
    };
  }, [senseCount, drillCount, logCount, bookmarksCount, installedPacksCount, syncUpdatedAt, statusMessage]);

  const formatBackupSize = (bytes: number): string => {
    if (bytes < 1024) return '不足 1 KB';
    if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  };
  const isBackupOverLimit = backupSizeBytes !== null && backupSizeBytes > DEFAULT_SYNC_MAX_BYTES;
  const isBackupNearLimit =
    backupSizeBytes !== null &&
    !isBackupOverLimit &&
    backupSizeBytes >= DEFAULT_SYNC_MAX_BYTES * 0.8;

  // Android release manifest state (fetched dynamically from app-version.json)
  const [androidRelease, setAndroidRelease] = useState<AndroidVersionManifest | null>(null);
  const [androidReleaseLoading, setAndroidReleaseLoading] = useState(false);
  const [androidReleaseError, setAndroidReleaseError] = useState<string | null>(null);

  const loadAndroidRelease = async () => {
    setAndroidReleaseLoading(true);
    setAndroidReleaseError(null);
    try {
      const manifest = await fetchLatestAndroidRelease();
      setAndroidRelease(manifest);
    } catch (err) {
      setAndroidReleaseError(err instanceof Error ? err.message : String(err));
    } finally {
      setAndroidReleaseLoading(false);
    }
  };

  useEffect(() => {
    void loadAndroidRelease();
  }, []);

  const updateSetting = async (patch: Partial<UserSettings>) => {
    await updateUserSettings(patch);
  };

  const applyExamPreset = async (examType: ExamType) => {
    const todayCst = computeExamCountdown('2099-01-01').todayCst;
    const year = Number(todayCst.slice(0, 4));
    const md = examType === 'zhongkao' ? '06-15' : '06-07';
    const candidateThisYear = `${year}-${md}`;
    const targetDate = candidateThisYear >= todayCst ? candidateThisYear : `${year + 1}-${md}`;
    const targetYear = targetDate.slice(0, 4);
    const label =
      examType === 'zhongkao'
        ? `${targetYear} 中考`
        : examType === 'gaokao'
          ? `${targetYear} 高考`
          : settings?.examGoal?.label || `${targetYear} 考试目标`;
    const nextGoal: ExamGoal = {
      enabled: true,
      examType,
      label,
      targetDate: examType === 'custom' && settings?.examGoal?.targetDate ? settings.examGoal.targetDate : targetDate,
    };
    await updateSetting({ examGoal: nextGoal });
  };

  const handleSyncKeyChange = (val: string) => {
    setSyncKey(val);
    saveSyncKey(val);
    const refreshed = loadSyncMeta();
    setSyncEtag(refreshed.etag);
    setSyncUpdatedAt(refreshed.updatedAt);
  };

  const handleGenerateKey = () => {
    const next = generateSyncKey(32);
    handleSyncKeyChange(next);
    setSyncError(null);
    setSyncStatus('已生成新的 32 位跨端同步口令，请妥善保存并在另一端粘贴使用。');
  };

  const handleCopyKey = async () => {
    if (!syncKey.trim()) return;
    try {
      await navigator.clipboard.writeText(syncKey.trim());
      setSyncStatus('已复制跨端同步口令到剪贴板');
    } catch {
      setSyncError('无法访问剪贴板，请手动全选复制');
    }
  };

  const handleCloudSync = async () => {
    setSyncBusy(true);
    setSyncError(null);
    setSyncStatus(null);
    try {
      const res = await syncWithCloud(db, {
        syncKey,
        overwriteSettings,
      });
      setSyncEtag(res.etag);
      setSyncUpdatedAt(res.updatedAt);
      setSyncBackend(res.backend);
      if (res.summary?.missingPackIds.length) {
        setMissingPackIds(res.summary.missingPackIds);
      }
      const actionLabels: Record<typeof res.action, string> = {
        up_to_date: '云端与本地已是最新一致状态（无需重复上传）',
        pulled_only: '已从云端拉取并合并最新学习进度',
        pushed_initial: '云端暂无记录，已将本机进度首次上传至云端',
        pushed_local_changes: '云端无新变更，已将本机新增进度推送至云端',
        merged_and_pushed: '已完成双向合并并将最新进度回传云端',
      };
      setSyncStatus(actionLabels[res.action]);
    } catch (err) {
      setSyncError(err instanceof Error ? err.message : String(err));
    } finally {
      setSyncBusy(false);
    }
  };

  const handleCloudPullOnly = async () => {
    setSyncBusy(true);
    setSyncError(null);
    setSyncStatus(null);
    try {
      const res = await pullFromCloud(db, {
        syncKey,
        overwriteSettings,
      });
      if (res.status === 'not_modified') {
        setSyncEtag(res.etag);
        setSyncUpdatedAt(res.updatedAt);
        setSyncBackend(res.backend);
        setSyncStatus('云端数据未发生变化，当前已是最新');
      } else if (res.status === 'not_found') {
        setSyncStatus('该同步口令在云端暂无备份记录，请先点击上传或双向同步');
      } else {
        setSyncEtag(res.etag);
        setSyncUpdatedAt(res.updatedAt);
        setSyncBackend(res.backend);
        if (res.summary.missingPackIds.length) {
          setMissingPackIds(res.summary.missingPackIds);
        }
        setSyncStatus(
          `拉取合并成功：义项 ${res.summary.senseStatesCount} 条，专项题 ${res.summary.drillStatesCount} 条，日志 ${res.summary.reviewLogsCount} 条。`
        );
      }
    } catch (err) {
      setSyncError(err instanceof Error ? err.message : String(err));
    } finally {
      setSyncBusy(false);
    }
  };

  const handleCloudPushOnly = async () => {
    setSyncBusy(true);
    setSyncError(null);
    setSyncStatus(null);
    try {
      const res = await pushToCloud(db, { syncKey, forceOverwrite: true });
      setSyncEtag(res.etag);
      setSyncUpdatedAt(res.updatedAt);
      setSyncBackend(res.backend);
      setSyncStatus(
        `已以本机进度强制覆盖云端（${Math.max(1, Math.round(res.sizeBytes / 1024))} KB）`
      );
    } catch (err) {
      setSyncError(err instanceof Error ? err.message : String(err));
    } finally {
      setSyncBusy(false);
    }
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
        }）：义项状态 ${summary.senseStatesCount} 条，专项题状态 ${summary.drillStatesCount} 条，日志 ${summary.reviewLogsCount} 条。`
      );
    } catch (err) {
      if (err instanceof SyntaxError) {
        setErrorMessage('备份文件格式不正确，请确认选择的是有效的备份文件。');
      } else {
        setErrorMessage(err instanceof Error ? err.message : '导入失败，请稍后重试。');
      }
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
    <AppShell>
      <header className="px-4 sm:px-6 pt-5 pb-3 border-b border-[var(--sd-divider)]">
        <h1 className="text-xl sm:text-2xl font-bold font-reading tracking-tight">我的</h1>
        <p className="text-xs text-[var(--sd-text-muted)] mt-0.5">
          词书管理、学习偏好、备份同步与隐私说明
        </p>
      </header>

      <main className="px-4 sm:px-6 py-4 space-y-5 max-w-[760px]">
        {/* Quick Entry Grid: Packs & Bookmarks & Privacy */}
        <section className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
          <Link
            to="/packs"
            className="p-3.5 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)] flex items-center justify-between gap-2"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-2.5 min-w-0">
              <Library className="w-4 h-4 text-[var(--sd-primary)] shrink-0" />
              <div className="min-w-0">
                <div className="text-sm font-semibold truncate">词书与离线包</div>
                <div className="text-[11px] text-[var(--sd-text-muted)]">
                  已下载 {installedPacksCount ?? 0} 个资源包
                </div>
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)] shrink-0" />
          </Link>

          <Link
            to="/bookmarks"
            className="p-3.5 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)] flex items-center justify-between gap-2"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-2.5 min-w-0">
              <Bookmark className="w-4 h-4 text-[var(--sd-accent-seal)] shrink-0" />
              <div className="min-w-0">
                <div className="text-sm font-semibold truncate">生词收藏夹</div>
                <div className="text-[11px] text-[var(--sd-text-muted)]">
                  共 {bookmarksCount ?? 0} 条收藏
                </div>
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)] shrink-0" />
          </Link>

          <Link
            to="/privacy"
            className="p-3.5 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)] flex items-center justify-between gap-2"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <div className="flex items-center gap-2.5 min-w-0">
              <ShieldCheck className="w-4 h-4 text-[var(--sd-secondary)] shrink-0" />
              <div className="min-w-0">
                <div className="text-sm font-semibold truncate">隐私与许可</div>
                <div className="text-[11px] text-[var(--sd-text-muted)]">离线优先 · GPL-3.0</div>
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)] shrink-0" />
          </Link>
        </section>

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
                <div className="text-xs text-[var(--sd-text-muted)]">默认 15 义项（设 0 为仅复习日）</div>
              </div>
              <input
                type="number"
                min={0}
                max={200}
                value={newLimitDraft}
                onChange={(e) => {
                  setNewLimitDraft(e.target.value);
                  const n = Number(e.target.value);
                  if (Number.isFinite(n) && n >= 0 && n <= 200) {
                    void updateSetting({ dailyNewLimit: Math.round(n) });
                  }
                }}
                onBlur={() => {
                  const n = Number(newLimitDraft);
                  const clamped =
                    Number.isFinite(n) && n >= 0 ? Math.max(0, Math.min(200, Math.round(n))) : 15;
                  setNewLimitDraft(String(clamped));
                  void updateSetting({ dailyNewLimit: clamped });
                }}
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
                value={reviewLimitDraft}
                onChange={(e) => {
                  setReviewLimitDraft(e.target.value);
                  const n = Number(e.target.value);
                  if (Number.isFinite(n) && n >= 1 && n <= 500) {
                    void updateSetting({ dailyReviewLimit: Math.round(n) });
                  }
                }}
                onBlur={() => {
                  const n = Number(reviewLimitDraft);
                  const clamped =
                    Number.isFinite(n) && n >= 1 ? Math.max(1, Math.min(500, Math.round(n))) : 80;
                  setReviewLimitDraft(String(clamped));
                  void updateSetting({ dailyReviewLimit: clamped });
                }}
                className="w-20 px-2.5 py-1.5 text-sm text-right tabular-nums bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded"
              />
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-sm">
                <span>原句朗读语速</span>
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
                <div className="text-sm">答题后显示四档难度微调条</div>
                <div className="text-xs text-[var(--sd-text-muted)]">
                  默认关闭，作答后自动计入复习计划；开启后可手动调整重来、困难、良好、简单
                </div>
              </div>
              <Switch
                checked={Boolean(settings.showFsrsRatingBar)}
                ariaLabel="答题后显示四档难度微调条"
                onCheckedChange={(checked) => void updateSetting({ showFsrsRatingBar: checked })}
              />
            </label>

            <label className="flex items-center justify-between gap-3 cursor-pointer">
              <div>
                <div className="text-sm">复习日期随机微调</div>
                <div className="text-xs text-[var(--sd-text-muted)]">
                  把同天到期的复习分散到相近日期，避免单日扎堆
                </div>
              </div>
              <Switch
                checked={settings.enableFuzz}
                ariaLabel="复习日期随机微调"
                onCheckedChange={(checked) => void updateSetting({ enableFuzz: checked })}
              />
            </label>
          </section>
        )}

        {/* Exam Countdown Config (v1.2) */}
        {settings && (
          <section
            id="exam-goal"
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3.5"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            aria-label="中高考倒计时配置"
          >
            <div className="flex items-start justify-between gap-2">
              <div>
                <h2 className="text-sm font-semibold flex items-center gap-1.5">
                  <CalendarClock className="w-4 h-4 text-[var(--sd-primary)]" />
                  中高考倒计时（首页展示）
                </h2>
                <p className="text-xs text-[var(--sd-text-muted)] mt-1">
                  按北京时间计算，支持导出与跨端同步。
                </p>
              </div>
              <Switch
                checked={Boolean(settings.examGoal?.enabled)}
                ariaLabel="启用中高考倒计时"
                onCheckedChange={(checked) => {
                  if (checked) {
                    if (settings.examGoal?.targetDate) {
                      void updateSetting({
                        examGoal: { ...settings.examGoal, enabled: true },
                      });
                    } else {
                      void applyExamPreset('gaokao');
                    }
                  } else if (settings.examGoal) {
                    void updateSetting({
                      examGoal: { ...settings.examGoal, enabled: false },
                    });
                  }
                }}
              />
            </div>

            <div className="grid grid-cols-3 gap-2">
              {(
                [
                  { type: 'gaokao', label: '高考预设 (6/7)' },
                  { type: 'zhongkao', label: '中考预设 (6/15)' },
                  { type: 'custom', label: '自定义日期' },
                ] as const
              ).map((preset) => {
                const active = settings.examGoal?.enabled && settings.examGoal.examType === preset.type;
                return (
                  <button
                    key={preset.type}
                    type="button"
                    onClick={() => void applyExamPreset(preset.type)}
                    className={`py-2 px-2 text-xs border rounded-lg font-medium transition-all ${
                      active
                        ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)] font-semibold'
                        : 'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                    }`}
                  >
                    {preset.label}
                  </button>
                );
              })}
            </div>

            {settings.examGoal?.enabled && (
              <div className="space-y-3 pt-1 border-t border-[var(--sd-divider)]">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  <div>
                    <label
                      htmlFor="exam-goal-label"
                      className="text-xs text-[var(--sd-text-secondary)] block mb-1"
                    >
                      目标名称
                    </label>
                    <input
                      id="exam-goal-label"
                      type="text"
                      value={settings.examGoal.label}
                      onChange={(e) =>
                        void updateSetting({
                          examGoal: { ...settings.examGoal!, label: e.target.value },
                        })
                      }
                      placeholder="如：2027 高考"
                      className="w-full px-3 py-2 text-xs bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded"
                    />
                  </div>
                  <div>
                    <label
                      htmlFor="exam-goal-date"
                      className="text-xs text-[var(--sd-text-secondary)] block mb-1"
                    >
                      目标日期（YYYY-MM-DD）
                    </label>
                    <input
                      id="exam-goal-date"
                      type="date"
                      value={settings.examGoal.targetDate}
                      onChange={(e) =>
                        e.target.value &&
                        void updateSetting({
                          examGoal: { ...settings.examGoal!, targetDate: e.target.value },
                        })
                      }
                      className="w-full px-3 py-2 text-xs font-mono-tabular bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded"
                    />
                  </div>
                </div>

                {settings.examGoal.targetDate && (() => {
                  const res = computeExamCountdown(settings.examGoal.targetDate);
                  const displayLabel = settings.examGoal.label.trim() || '考试目标';
                  return (
                    <div className="px-3 py-2 text-xs bg-[var(--sd-primary-container)]/60 text-[var(--sd-primary)] rounded-lg flex items-center justify-between">
                      <span>预览（北京时间 {res.todayCst}）</span>
                      <strong className="tabular-nums">
                        {res.status === 'upcoming'
                          ? `距 ${displayLabel} 还有 ${res.daysRemaining} 天`
                          : `${displayLabel} · ${res.statusLabel}`}
                      </strong>
                    </div>
                  );
                })()}
              </div>
            )}
          </section>
        )}

        {/* Cloud Sync */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3.5"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
          aria-label="跨端云同步"
        >
          <div className="flex items-start justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold flex items-center gap-1.5">
                <Cloud className="w-4 h-4 text-[var(--sd-primary)]" />
                跨端云同步（免登录口令）
              </h2>
              <details className="mt-1">
                <summary className="text-[11px] text-[var(--sd-text-muted)] cursor-pointer select-none">
                  高级连接信息
                </summary>
                <p className="text-[11px] text-[var(--sd-text-muted)] mt-1 break-all">
                  同步地址：{syncApiBaseUrl}
                </p>
              </details>
            </div>
            {syncBackend && (
              <span className="text-[11px] px-2 py-0.5 rounded bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] shrink-0">
                已连接
              </span>
            )}
          </div>

          <div className="space-y-2">
            <label htmlFor="sync-key-input" className="text-xs font-medium text-[var(--sd-text-secondary)] block">
              跨端同步口令（用于 Web 与手机端互传进度，可点击生成或复制）
            </label>
            <div className="flex gap-2">
              <div className="flex-1 min-w-0 relative flex items-center">
                <input
                  id="sync-key-input"
                  type={showSyncKey ? 'text' : 'password'}
                  value={syncKey}
                  onChange={(e) => handleSyncKeyChange(e.target.value)}
                  placeholder="粘贴已有口令或点击右侧生成…"
                  spellCheck={false}
                  autoComplete="off"
                  className="w-full min-w-0 pl-3 pr-9 py-2 text-xs font-mono-tabular bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] rounded focus:outline-none focus:border-[var(--sd-primary)]"
                />
                <button
                  type="button"
                  onClick={() => setShowSyncKey((v) => !v)}
                  aria-label={showSyncKey ? '隐藏口令' : '显示口令'}
                  className="absolute right-2 p-1 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
                >
                  {showSyncKey ? <EyeOff className="w-3.5 h-3.5" /> : <Eye className="w-3.5 h-3.5" />}
                </button>
              </div>
              <button
                type="button"
                onClick={handleGenerateKey}
                title="生成 32 位跨端同步口令"
                className="px-3 py-2 text-xs font-medium border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] hover:border-[var(--sd-primary)] rounded inline-flex items-center gap-1 shrink-0"
              >
                <KeyRound className="w-3.5 h-3.5" />
                生成
              </button>
              <button
                type="button"
                onClick={() => void handleCopyKey()}
                disabled={!syncKey.trim()}
                title="复制口令"
                className="px-3 py-2 text-xs font-medium border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] hover:border-[var(--sd-primary)] rounded inline-flex items-center gap-1 shrink-0 disabled:opacity-40"
              >
                <Copy className="w-3.5 h-3.5" />
                复制
              </button>
            </div>
            {syncKey.trim().length > 0 && !syncKeyValid && (
              <p className="text-[11px] text-[var(--sd-error)]">
                口令长度需在 24–128 位之间，且仅包含字母、数字、下划线（_）与连字符（-）。
              </p>
            )}
          </div>

          <div className="space-y-2">
            <button
              type="button"
              disabled={syncBusy || !syncKeyValid}
              onClick={() => void handleCloudSync()}
              className="w-full min-h-[44px] px-4 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold inline-flex items-center justify-center gap-2 disabled:opacity-50"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              <RefreshCw className={`w-4 h-4 ${syncBusy ? 'animate-spin' : ''}`} />
              立即双向云同步（自动合并冲突）
            </button>

            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                disabled={syncBusy || !syncKeyValid}
                onClick={() => void handleCloudPullOnly()}
                className="min-h-[40px] px-3 border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-xs font-medium inline-flex items-center justify-center gap-1.5 disabled:opacity-50"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <CloudDownload className="w-3.5 h-3.5" />
                仅拉取并合并
              </button>
              <button
                type="button"
                disabled={syncBusy || !syncKeyValid}
                onClick={() => void handleCloudPushOnly()}
                className="min-h-[40px] px-3 border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-xs font-medium inline-flex items-center justify-center gap-1.5 disabled:opacity-50"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <CloudUpload className="w-3.5 h-3.5" />
                强制覆盖云端
              </button>
            </div>

            <div className="text-[11px] leading-relaxed text-[var(--sd-text-muted)] space-y-1 pt-0.5">
              <p>
                智能合并保留双端新增内容；若在另一台设备仍保留旧收藏，合并后可能重新出现。自动双向同步会校验版本并自动合并冲突，仅在确认要替换云端时使用「强制覆盖云端」。
              </p>
              {backupSizeBytes !== null && (
                <p className="tabular-nums">
                  当前备份估算体积：约 {formatBackupSize(backupSizeBytes)} / 2 MB 上限
                </p>
              )}
            </div>

            {isBackupOverLimit && (
              <div className="p-2.5 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
                当前备份已超过 2 MB 云同步上限，请改用下方「导出进度备份」离线保存。
              </div>
            )}
            {isBackupNearLimit && (
              <div className="p-2.5 text-xs bg-[var(--sd-warning-bg)] text-[var(--sd-warning)] rounded-lg">
                当前备份已接近 2 MB 云同步上限，建议同时使用下方「导出进度备份」离线留存。
              </div>
            )}
          </div>

          {syncUpdatedAt && (
            <div className="text-[11px] text-[var(--sd-text-muted)] flex flex-wrap items-center justify-between gap-2 pt-1 border-t border-[var(--sd-divider)]">
              <span>
                最近同步：{new Date(syncUpdatedAt).toLocaleString('zh-CN')}
              </span>
              {syncEtag && <span>已记录本地版本</span>}
            </div>
          )}

          {syncStatus && (
            <div className="p-3 text-xs bg-[var(--sd-success-bg)] text-[var(--sd-success)] rounded-lg">
              {syncStatus}
            </div>
          )}

          {syncError && (
            <div className="p-3 text-xs bg-[var(--sd-error-bg)] text-[var(--sd-error)] rounded-lg">
              {syncError}
            </div>
          )}
        </section>

        {/* Cross-Platform File Backup */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-4"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <div>
            <h2 className="text-sm font-semibold">跨端进度备份文件</h2>
            <p className="text-xs text-[var(--sd-text-muted)] mt-1">
              导出离线备份文件，可在网页端与手机端之间无损互导；尚未安装的教材分册进度也会安全保留。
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
                备份包含尚未下载的资源包（
                {missingPackIds
                  .map((id) => registry?.packs.find((p) => p.pack_id === id)?.title ?? '未安装分册')
                  .join('、')}
                ），对应进度已安全保存。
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

        {/* Android Client Download */}
        <section
          id="android-app"
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
          aria-label="Android 客户端下载"
        >
          <div className="flex items-start justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold flex items-center gap-1.5">
                <Smartphone className="w-4 h-4 text-[var(--sd-primary)]" />
                Android 客户端下载（与 Web 云同步互通）
              </h2>
              <p className="text-xs text-[var(--sd-text-muted)] mt-1">
                同口令与 Web 双向同步，覆盖安装保留本地记录
              </p>
            </div>
            <button
              type="button"
              onClick={() => void loadAndroidRelease()}
              disabled={androidReleaseLoading}
              aria-label="刷新 Android 最新版本"
              className="px-2.5 py-1 text-xs border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] rounded inline-flex items-center gap-1 shrink-0 disabled:opacity-50"
            >
              <RefreshCw className={`w-3 h-3 ${androidReleaseLoading ? 'animate-spin' : ''}`} />
              {androidRelease ? `v${androidRelease.latest_version_name}` : '检查版本'}
            </button>
          </div>

          {androidRelease ? (
            <div className="space-y-3">
              <div className="flex flex-wrap items-center gap-2 text-xs text-[var(--sd-text-secondary)]">
                <span className="px-2 py-0.5 rounded bg-[var(--sd-primary-container)] text-[var(--sd-primary)] font-semibold">
                  最新版本 v{androidRelease.latest_version_name}（{androidRelease.latest_version_code}）
                </span>
                {androidRelease.apk_size_bytes > 0 && (
                  <span className="tabular-nums text-[var(--sd-text-muted)]">
                    {(androidRelease.apk_size_bytes / (1024 * 1024)).toFixed(2)} MB
                  </span>
                )}
              </div>

              {androidRelease.changelog && androidRelease.changelog.length > 0 && (
                <ul className="text-xs text-[var(--sd-text-secondary)] space-y-1 list-disc list-inside bg-[var(--sd-surface-variant)]/50 p-2.5 rounded">
                  {androidRelease.changelog.map((item, idx) => (
                    <li key={idx}>{item}</li>
                  ))}
                </ul>
              )}

              <div className="flex flex-wrap gap-2">
                <a
                  href={androidRelease.apk_url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex-1 min-w-[160px] min-h-[42px] px-4 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold inline-flex items-center justify-center gap-1.5"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <Download className="w-4 h-4" />
                  下载 APK 主链
                </a>
                {androidRelease.fallback_urls?.[0] && (
                  <a
                    href={androidRelease.fallback_urls[0]}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="flex-1 min-w-[160px] min-h-[42px] px-4 border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-xs font-semibold inline-flex items-center justify-center gap-1.5"
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    <Download className="w-4 h-4" />
                    CDN 备用直链
                  </a>
                )}
                <a
                  href={androidRelease.release_page_url ?? ANDROID_RELEASE_PAGE_FALLBACK}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="min-h-[42px] px-3 border border-[var(--sd-border)] text-xs text-[var(--sd-text-secondary)] inline-flex items-center justify-center gap-1"
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <ExternalLink className="w-3.5 h-3.5" />
                  发布页
                </a>
              </div>
            </div>
          ) : (
            <div className="space-y-2">
              {androidReleaseError && (
                <p className="text-xs text-[var(--sd-text-muted)]">
                  暂未获取到最新版本信息，可直接前往下载页获取最新安装包。
                </p>
              )}
              <a
                href={ANDROID_RELEASE_PAGE_FALLBACK}
                target="_blank"
                rel="noopener noreferrer"
                className="w-full min-h-[42px] px-4 border border-[var(--sd-primary)] text-[var(--sd-primary)] text-xs font-semibold inline-flex items-center justify-center gap-1.5"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <ExternalLink className="w-4 h-4" />
                前往 Gitee Releases 下载 Android 安装包
              </a>
            </div>
          )}
        </section>
      </main>
    </AppShell>
  );
}
