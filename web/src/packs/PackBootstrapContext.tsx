import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { db, ensureDefaultSettings } from '@/db/schema';
import type { PackRegistry, RegistryPackItem } from '@/types/contracts';
import {
  EXTRA_EXAM_PACK_ID,
  fetchPackRegistry,
  installOrUpdatePack,
  rebuildLexiconIndex,
  uninstallPack,
  type InstallPackOptions,
  type InstallProgress,
} from './packManager';

interface PackBootstrapContextValue {
  ready: boolean;
  seeding: boolean;
  error: string | null;
  registry: PackRegistry | null;
  progress: InstallProgress | null;
  installPack: (item: RegistryPackItem) => Promise<void>;
  removePack: (packId: string) => Promise<void>;
  refreshRegistry: () => Promise<PackRegistry>;
}

const PackBootstrapContext = createContext<PackBootstrapContextValue | null>(null);

export async function runPackBootstrapFlow(deps: {
  database: typeof db;
  fetchRegistryFn: () => Promise<PackRegistry>;
  installPackFn: (
    item: RegistryPackItem,
    baseUrl?: string,
    onProgress?: (p: InstallProgress) => void,
    options?: InstallPackOptions
  ) => Promise<unknown>;
  rebuildIndexFn: () => Promise<number>;
  onReady: () => void;
  onRegistry: (reg: PackRegistry) => void;
  onProgress: (p: InstallProgress | null) => void;
}): Promise<{ startedOfflineFirst: boolean }> {
  await ensureDefaultSettings(deps.database);

  const [installedCore, entriesCount] = await Promise.all([
    deps.database.installed_packs.get('core-exam-v1'),
    deps.database.entries.count(),
  ]);
  const hasLocalCore = Boolean(installedCore && entriesCount > 0);

  if (hasLocalCore) {
    const indexCount = await deps.database.lexicon_index.count();
    if (indexCount !== entriesCount) {
      await deps.rebuildIndexFn();
    }
    // W-02: Offline-first — unblock app routes immediately when core pack is already installed locally
    deps.onProgress(null);
    deps.onReady();

    // Non-blocking background check for registry & updates (failures stay silent offline)
    void (async () => {
      try {
        const reg = await deps.fetchRegistryFn();
        deps.onRegistry(reg);

        const coreItem = reg.packs.find((p) => p.pack_id === 'core-exam-v1');
        if (coreItem) {
          const [wbCount, sentCount, grammarCount] = await Promise.all([
            deps.database.wordbooks.where('pack_id').equals('core-exam-v1').count(),
            deps.database.sentences.where('pack_id').equals('core-exam-v1').count(),
            deps.database.grammar_drills.where('pack_id').equals('core-exam-v1').count(),
          ]);
          const coreMissingTables = wbCount === 0 || sentCount === 0 || grammarCount === 0;
          if (installedCore!.version !== coreItem.version || coreMissingTables) {
            await deps.installPackFn(
              coreItem,
              reg.base_url,
              undefined,
              coreMissingTables ? { force: false } : undefined
            );
          }
        }

        const extraExamItem = reg.packs.find((p) => p.pack_id === EXTRA_EXAM_PACK_ID);
        if (extraExamItem) {
          const [installedExam, punctCount, dictCount] = await Promise.all([
            deps.database.installed_packs.get(EXTRA_EXAM_PACK_ID),
            deps.database.punctuation_drills.count(),
            deps.database.dictation_drills.count(),
          ]);
          const missingExamRows = punctCount === 0 || dictCount === 0;
          if (
            !installedExam ||
            installedExam.version !== extraExamItem.version ||
            missingExamRows
          ) {
            await deps.installPackFn(
              extraExamItem,
              reg.base_url,
              undefined,
              missingExamRows ? { force: true } : undefined
            );
          }
        }
      } catch (bgErr) {
        console.warn('[SinoDrill] 后台检查更新已跳过（离线或网络异常）:', bgErr);
      }
    })();

    return { startedOfflineFirst: true };
  }

  // First-time cold start with empty local DB: fetch registry and install core pack
  const reg = await deps.fetchRegistryFn();
  deps.onRegistry(reg);

  const coreItem = reg.packs.find((p) => p.pack_id === 'core-exam-v1');
  if (!coreItem) {
    throw new Error('资源目录缺少基础核心词库，请稍后重试');
  }

  await deps.installPackFn(coreItem, reg.base_url, (p) => deps.onProgress(p));

  // Best-effort bundled extra-exam-v1 bootstrap
  const extraExamItem = reg.packs.find((p) => p.pack_id === EXTRA_EXAM_PACK_ID);
  if (extraExamItem) {
    try {
      await deps.installPackFn(extraExamItem, reg.base_url, (p) => deps.onProgress(p));
    } catch (examErr) {
      console.warn('[SinoDrill] extra-exam-v1 bundled bootstrap skipped:', examErr);
    }
  }

  deps.onProgress(null);
  deps.onReady();
  return { startedOfflineFirst: false };
}

export function PackBootstrapProvider({ children }: { children: React.ReactNode }) {
  const [ready, setReady] = useState(false);
  const [seeding, setSeeding] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [registry, setRegistry] = useState<PackRegistry | null>(null);
  const [progress, setProgress] = useState<InstallProgress | null>(null);

  const bootstrap = useCallback(async () => {
    setSeeding(true);
    setError(null);
    try {
      await runPackBootstrapFlow({
        database: db,
        fetchRegistryFn: () => fetchPackRegistry(),
        installPackFn: (item, baseUrl, onProg, options) =>
          installOrUpdatePack(db, item, baseUrl, onProg, fetch, options),
        rebuildIndexFn: () => rebuildLexiconIndex(db),
        onReady: () => setReady(true),
        onRegistry: (reg) => setRegistry(reg),
        onProgress: (p) => setProgress(p),
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : '初始化基础词库失败，请检查网络后重试');
    } finally {
      setSeeding(false);
    }
  }, []);

  useEffect(() => {
    void bootstrap();
  }, [bootstrap]);

  const installPack = useCallback(
    async (item: RegistryPackItem) => {
      setError(null);
      try {
        await installOrUpdatePack(db, item, registry?.base_url, (p) => setProgress(p));
      } finally {
        setProgress(null);
      }
    },
    [registry?.base_url]
  );

  const removePack = useCallback(async (packId: string) => {
    setError(null);
    await uninstallPack(db, packId);
  }, []);

  const refreshRegistry = useCallback(async (): Promise<PackRegistry> => {
    const reg = await fetchPackRegistry();
    setRegistry(reg);
    return reg;
  }, []);

  return (
    <PackBootstrapContext.Provider
      value={{
        ready,
        seeding,
        error,
        registry,
        progress,
        installPack,
        removePack,
        refreshRegistry,
      }}
    >
      {children}
    </PackBootstrapContext.Provider>
  );
}

export function usePackBootstrap(): PackBootstrapContextValue {
  const ctx = useContext(PackBootstrapContext);
  if (!ctx) throw new Error('usePackBootstrap must be used inside PackBootstrapProvider');
  return ctx;
}
