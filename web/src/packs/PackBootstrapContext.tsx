import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { db, ensureDefaultSettings } from '@/db/schema';
import type { PackRegistry, RegistryPackItem } from '@/types/contracts';
import {
  EXTRA_EXAM_PACK_ID,
  fetchPackRegistry,
  installOrUpdatePack,
  rebuildLexiconIndex,
  uninstallPack,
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
  refreshRegistry: () => Promise<void>;
}

const PackBootstrapContext = createContext<PackBootstrapContextValue | null>(null);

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
      await ensureDefaultSettings(db);
      const reg = await fetchPackRegistry();
      setRegistry(reg);

      const coreItem = reg.packs.find((p) => p.pack_id === 'core-exam-v1');
      if (!coreItem) {
        throw new Error('registry.json 缺少 core-exam-v1 核心包定义');
      }

      const installedCore = await db.installed_packs.get('core-exam-v1');
      const entriesCount = await db.entries.count();
      if (!installedCore || installedCore.version !== coreItem.version || entriesCount === 0) {
        await installOrUpdatePack(db, coreItem, reg.base_url, (p) => setProgress(p));
      } else {
        const indexCount = await db.lexicon_index.count();
        if (indexCount !== entriesCount) {
          await rebuildLexiconIndex(db);
        }
      }

      // v1.2 Pre-bundled extra-exam-v1 (punctuation_drills + dictation_drills) with graceful dev degradation
      const extraExamItem = reg.packs.find((p) => p.pack_id === EXTRA_EXAM_PACK_ID);
      if (extraExamItem) {
        try {
          const [installedExam, punctCount, dictCount] = await Promise.all([
            db.installed_packs.get(EXTRA_EXAM_PACK_ID),
            db.punctuation_drills.count(),
            db.dictation_drills.count(),
          ]);
          if (
            !installedExam ||
            installedExam.version !== extraExamItem.version ||
            punctCount === 0 ||
            dictCount === 0
          ) {
            await installOrUpdatePack(db, extraExamItem, reg.base_url, (p) => setProgress(p));
          }
        } catch (examErr) {
          console.warn('[SinoDrill] extra-exam-v1 bundled bootstrap skipped:', examErr);
        }
      }

      setProgress(null);
      setReady(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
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

  const refreshRegistry = useCallback(async () => {
    const reg = await fetchPackRegistry();
    setRegistry(reg);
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
