import type { SinoDrillDB } from '@/db/schema';
import type {
  Entry,
  GrammarDrill,
  InstalledShard,
  PackManifest,
  PackRegistry,
  Passage,
  RegistryPackItem,
  SealGlyph,
  Sense,
  Sentence,
  Wordbook,
} from '@/types/contracts';

async function fetchJson<T>(url: string): Promise<T> {
  const response = await fetch(url);
  if (!response.ok) {
    throw new Error(`下载失败 (${response.status}): ${url}`);
  }
  return (await response.json()) as T;
}

async function mapConcurrent<T, R>(
  items: T[],
  concurrency: number,
  worker: (item: T, index: number) => Promise<R>
): Promise<R[]> {
  const results = new Array<R>(items.length);
  let nextIdx = 0;
  const runWorker = async () => {
    while (nextIdx < items.length) {
      const idx = nextIdx;
      nextIdx += 1;
      results[idx] = await worker(items[idx], idx);
    }
  };
  const workers = Array.from({ length: Math.min(concurrency, items.length) }, () => runWorker());
  await Promise.all(workers);
  return results;
}

export function getDefaultPackBaseUrl(
  env: { VITE_PACK_BASE_URL?: string; BASE_URL?: string } = import.meta.env
): string {
  const configured = env.VITE_PACK_BASE_URL?.trim();
  if (configured) {
    return configured.replace(/\/+$/, '');
  }
  const appBase = env.BASE_URL || '/';
  const normalizedAppBase = appBase.endsWith('/') ? appBase : `${appBase}/`;
  return `${normalizedAppBase}packs`;
}

export function resolvePackUrl(baseUrl: string | undefined, relativeOrAbsolute: string): string {
  if (/^https?:\/\//i.test(relativeOrAbsolute)) {
    return relativeOrAbsolute;
  }
  const cleanRel = relativeOrAbsolute.replace(/^\/+/, '');
  const effectiveBase = baseUrl ? baseUrl.replace(/\/+$/, '') : getDefaultPackBaseUrl();
  return `${effectiveBase}/${cleanRel}`;
}

export async function fetchPackRegistry(baseUrl?: string): Promise<PackRegistry> {
  const primaryUrl = resolvePackUrl(baseUrl, 'registry.json');
  const res = await fetch(primaryUrl);
  if (!res.ok) {
    throw new Error(`无法加载数据包索引 registry.json (${res.status}): ${primaryUrl}`);
  }
  return (await res.json()) as PackRegistry;
}

export interface InstallProgress {
  packId: string;
  phase: 'manifest' | 'downloading' | 'committing';
  completedShards: number;
  totalShards: number;
  currentFile?: string;
}

export async function installOrUpdatePack(
  database: SinoDrillDB,
  registryItem: RegistryPackItem,
  baseUrl?: string,
  onProgress?: (p: InstallProgress) => void
): Promise<PackManifest> {
  const manifestUrl = resolvePackUrl(baseUrl, registryItem.manifest_url);
  onProgress?.({
    packId: registryItem.pack_id,
    phase: 'manifest',
    completedShards: 0,
    totalShards: 1,
    currentFile: 'manifest.json',
  });

  const manifest = await fetchJson<PackManifest>(manifestUrl);

  // Check dependencies
  if (manifest.dependencies.length > 0) {
    const installed = await database.installed_packs.toArray();
    const installedSet = new Set(installed.map((p) => p.pack_id));
    for (const dep of manifest.dependencies) {
      if (!installedSet.has(dep)) {
        throw new Error(`请先安装前置依赖包：${dep}`);
      }
    }
  }

  // Diff shards against locally installed shard hashes
  const existingShards = await database.installed_shards
    .where('pack_id')
    .equals(manifest.pack_id)
    .toArray();
  const existingHashMap = new Map(existingShards.map((s) => [s.file, s.sha256]));

  const changedShards = manifest.shards.filter(
    (s) => existingHashMap.get(s.file)?.toLowerCase() !== s.sha256.toLowerCase()
  );

  if (changedShards.length === 0) {
    await database.installed_packs.put({
      pack_id: manifest.pack_id,
      version: manifest.version,
      installed_at: new Date().toISOString(),
    });
    return manifest;
  }

  const packDirPrefix = registryItem.manifest_url.replace(/\/manifest\.json$/i, '');
  let completedCount = 0;
  const downloadedPayloads = await mapConcurrent(changedShards, 6, async (shard) => {
    const shardUrl = resolvePackUrl(baseUrl, `${packDirPrefix}/${shard.file}`);
    const parsed = await fetchJson<unknown>(shardUrl);
    completedCount += 1;
    onProgress?.({
      packId: manifest.pack_id,
      phase: 'downloading',
      completedShards: completedCount,
      totalShards: changedShards.length,
      currentFile: shard.file,
    });
    return { shard, parsed };
  });

  onProgress?.({
    packId: manifest.pack_id,
    phase: 'committing',
    completedShards: changedShards.length,
    totalShards: changedShards.length,
  });

  // Commit atomically in one rw transaction; never touch user state tables
  await database.transaction(
    'rw',
    [
      database.wordbooks,
      database.entries,
      database.senses,
      database.sentences,
      database.grammar_drills,
      database.passages,
      database.seal_glyphs,
      database.installed_packs,
      database.installed_shards,
    ],
    async () => {
      const packId = manifest.pack_id;

      // Clear previous shards' content if this is a full/updated import for changed kinds
      const kindsChanged = new Set(downloadedPayloads.map((p) => p.shard.kind));
      if (kindsChanged.has('wordbooks')) {
        await database.wordbooks.where('pack_id').equals(packId).delete();
      }
      if (kindsChanged.has('entries') && changedShards.length === manifest.shards.length) {
        await database.entries.where('pack_id').equals(packId).delete();
        await database.senses.where('pack_id').equals(packId).delete();
      }
      if (kindsChanged.has('sentences') && changedShards.length === manifest.shards.length) {
        await database.sentences.where('pack_id').equals(packId).delete();
      }
      if (kindsChanged.has('grammar_drills')) {
        await database.grammar_drills.where('pack_id').equals(packId).delete();
      }
      if (kindsChanged.has('passages')) {
        await database.passages.where('pack_id').equals(packId).delete();
      }
      if (kindsChanged.has('glyphs_seal')) {
        await database.seal_glyphs.where('pack_id').equals(packId).delete();
      }

      for (const { shard, parsed } of downloadedPayloads) {
        if (shard.kind === 'wordbooks') {
          const data = parsed as { wordbooks: Array<Omit<Wordbook, 'pack_id'>> };
          await database.wordbooks.bulkPut(
            data.wordbooks.map((w) => ({ ...w, pack_id: packId }))
          );
        } else if (shard.kind === 'entries') {
          const data = parsed as { entries: Array<Omit<Entry, 'pack_id'>> };
          const entriesToPut: Entry[] = [];
          const sensesToPut: Sense[] = [];
          for (const e of data.entries) {
            entriesToPut.push({ ...e, pack_id: packId });
            for (const s of e.senses) {
              sensesToPut.push({
                ...s,
                entry_id: e.entry_id,
                pack_id: packId,
              });
            }
          }
          await database.entries.bulkPut(entriesToPut);
          await database.senses.bulkPut(sensesToPut);
        } else if (shard.kind === 'sentences') {
          const data = parsed as { sentences: Array<Omit<Sentence, 'pack_id'>> };
          await database.sentences.bulkPut(
            data.sentences.map((s) => ({ ...s, pack_id: packId }))
          );
        } else if (shard.kind === 'grammar_drills') {
          const data = parsed as { drills: Array<Omit<GrammarDrill, 'pack_id'>> };
          await database.grammar_drills.bulkPut(
            data.drills.map((d) => ({ ...d, pack_id: packId }))
          );
        } else if (shard.kind === 'passages') {
          const data = parsed as { passages: Array<Omit<Passage, 'pack_id'>> };
          await database.passages.bulkPut(
            data.passages.map((p) => ({ ...p, pack_id: packId }))
          );
        } else if (shard.kind === 'glyphs_seal') {
          const data = parsed as {
            glyphs: Record<string, Omit<SealGlyph, 'glyph_key' | 'pack_id'>>;
          };
          const rows: SealGlyph[] = Object.entries(data.glyphs).map(([glyph_key, g]) => ({
            glyph_key,
            pack_id: packId,
            char: g.char,
            trad_form: g.trad_form,
            path_d: g.path_d,
            unicode_seal: g.unicode_seal,
          }));
          await database.seal_glyphs.bulkPut(rows);
        }
      }

      const shardRecords: InstalledShard[] = manifest.shards.map((s) => ({
        pack_id: packId,
        file: s.file,
        sha256: s.sha256,
      }));
      await database.installed_shards.where('pack_id').equals(packId).delete();
      await database.installed_shards.bulkPut(shardRecords);
      await database.installed_packs.put({
        pack_id: packId,
        version: manifest.version,
        installed_at: new Date().toISOString(),
      });
    }
  );

  return manifest;
}

export async function uninstallPack(database: SinoDrillDB, packId: string): Promise<void> {
  if (packId === 'core-exam-v1') {
    throw new Error('核心离线包 core-exam-v1 不可卸载');
  }

  await database.transaction(
    'rw',
    [
      database.wordbooks,
      database.entries,
      database.senses,
      database.sentences,
      database.grammar_drills,
      database.passages,
      database.seal_glyphs,
      database.installed_packs,
      database.installed_shards,
    ],
    async () => {
      await Promise.all([
        database.wordbooks.where('pack_id').equals(packId).delete(),
        database.entries.where('pack_id').equals(packId).delete(),
        database.senses.where('pack_id').equals(packId).delete(),
        database.sentences.where('pack_id').equals(packId).delete(),
        database.grammar_drills.where('pack_id').equals(packId).delete(),
        database.passages.where('pack_id').equals(packId).delete(),
        database.seal_glyphs.where('pack_id').equals(packId).delete(),
        database.installed_shards.where('pack_id').equals(packId).delete(),
        database.installed_packs.delete(packId),
      ]);
    }
  );
}
