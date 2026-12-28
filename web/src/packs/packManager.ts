import {
  buildSearchBlob,
  computeLexiconSourceTier,
  extractSourceWorksFromEntry,
  tokenizePinyin,
} from '@/core/pinyin';
import { normalizeDisplayCjk } from '@/core/unicode';
import { invalidateLexiconCache } from '@/db/lexiconCache';
import type { SinoDrillDB } from '@/db/schema';
import type {
  CultureDrill,
  DictationDrill,
  Entry,
  GrammarDrill,
  InstalledShard,
  LexiconIndexRecord,
  PackManifest,
  PackRegistry,
  Passage,
  PunctuationDrill,
  RegistryPackItem,
  SealGlyph,
  Sense,
  Sentence,
  ShardDescriptor,
  TranslationDrill,
  Wordbook,
} from '@/types/contracts';

export function getCurrentAppVersion(): string {
  return typeof __APP_VERSION__ === 'string' && __APP_VERSION__.trim()
    ? __APP_VERSION__.trim()
    : '1.3.8';
}

export function compareSemver(a: string, b: string): number {
  const parse = (v: string) => {
    const clean = v.trim().replace(/^v/i, '');
    const [core, pre = ''] = clean.split('-', 2);
    const nums = core.split('.').map((part) => {
      const n = Number.parseInt(part, 10);
      return Number.isFinite(n) ? n : 0;
    });
    return {
      major: nums[0] ?? 0,
      minor: nums[1] ?? 0,
      patch: nums[2] ?? 0,
      pre,
    };
  };
  const pa = parse(a);
  const pb = parse(b);
  if (pa.major !== pb.major) return pa.major > pb.major ? 1 : -1;
  if (pa.minor !== pb.minor) return pa.minor > pb.minor ? 1 : -1;
  if (pa.patch !== pb.patch) return pa.patch > pb.patch ? 1 : -1;
  if (!pa.pre && pb.pre) return 1;
  if (pa.pre && !pb.pre) return -1;
  if (pa.pre === pb.pre) return 0;
  return pa.pre.localeCompare(pb.pre);
}

function assertCompatibleAppVersion(
  minAppVersion: string | undefined,
  appVersion: string,
  packTitle: string
): void {
  const required = (minAppVersion ?? '').trim();
  if (!required) return;
  if (compareSemver(required, appVersion) > 0) {
    throw new Error(
      `资源包「${packTitle}」需要应用版本 v${required} 或更高，当前版本为 v${appVersion}，请先刷新更新应用后再安装。`
    );
  }
}

function inferShardKindFromFile(file: string): ShardDescriptor['kind'] | null {
  const lower = file.toLowerCase();
  if (lower.startsWith('wordbooks')) return 'wordbooks';
  if (lower.startsWith('entries')) return 'entries';
  if (lower.startsWith('sentences')) return 'sentences';
  if (lower.startsWith('grammar_drills')) return 'grammar_drills';
  if (lower.startsWith('passages')) return 'passages';
  if (lower.startsWith('glyphs_seal')) return 'glyphs_seal';
  if (lower.startsWith('punctuation_drills')) return 'punctuation_drills';
  if (lower.startsWith('dictation_drills')) return 'dictation_drills';
  if (lower.startsWith('translation_drills')) return 'translation_drills';
  if (lower.startsWith('culture_drills')) return 'culture_drills';
  return null;
}

function getExpectedCountForKind(
  manifest: PackManifest,
  kind: ShardDescriptor['kind'],
  shardsOfKind: ShardDescriptor[]
): number | null {
  const hasAnyItemCount = shardsOfKind.some((s) => typeof s.item_count === 'number');
  if (hasAnyItemCount) {
    return shardsOfKind.reduce((sum, s) => sum + (s.item_count ?? 0), 0);
  }
  const counts = manifest.counts;
  switch (kind) {
    case 'wordbooks':
      return counts.wordbooks;
    case 'entries':
      return counts.entries;
    case 'sentences':
      return counts.sentences;
    case 'grammar_drills':
      return counts.grammar_drills;
    case 'passages':
      return counts.passages;
    case 'glyphs_seal':
      return counts.seal_glyphs;
    case 'punctuation_drills':
      return counts.punctuation_drills ?? null;
    case 'dictation_drills':
      return counts.dictation_drills ?? null;
    case 'translation_drills':
      return counts.translation_drills ?? null;
    case 'culture_drills':
      return counts.culture_drills ?? null;
    default:
      return null;
  }
}

async function countRowsForKind(
  database: SinoDrillDB,
  packId: string,
  kind: ShardDescriptor['kind']
): Promise<number | null> {
  switch (kind) {
    case 'wordbooks':
      return database.wordbooks.where('pack_id').equals(packId).count();
    case 'entries':
      return database.entries.where('pack_id').equals(packId).count();
    case 'sentences':
      return database.sentences.where('pack_id').equals(packId).count();
    case 'grammar_drills':
      return database.grammar_drills.where('pack_id').equals(packId).count();
    case 'passages':
      return database.passages.where('pack_id').equals(packId).count();
    case 'glyphs_seal':
      return database.seal_glyphs.where('pack_id').equals(packId).count();
    case 'punctuation_drills':
      return database.punctuation_drills.where('pack_id').equals(packId).count();
    case 'dictation_drills':
      return database.dictation_drills.where('pack_id').equals(packId).count();
    case 'translation_drills':
      return database.translation_drills.where('pack_id').equals(packId).count();
    case 'culture_drills':
      return database.culture_drills.where('pack_id').equals(packId).count();
    default:
      return null;
  }
}

async function clearRowsForKind(
  database: SinoDrillDB,
  packId: string,
  kind: ShardDescriptor['kind']
): Promise<void> {
  switch (kind) {
    case 'wordbooks':
      await database.wordbooks.where('pack_id').equals(packId).delete();
      return;
    case 'entries':
      await database.entries.where('pack_id').equals(packId).delete();
      await database.senses.where('pack_id').equals(packId).delete();
      await database.lexicon_index.where('pack_id').equals(packId).delete();
      return;
    case 'sentences':
      await database.sentences.where('pack_id').equals(packId).delete();
      return;
    case 'grammar_drills':
      await database.grammar_drills.where('pack_id').equals(packId).delete();
      return;
    case 'passages':
      await database.passages.where('pack_id').equals(packId).delete();
      return;
    case 'glyphs_seal':
      await database.seal_glyphs.where('pack_id').equals(packId).delete();
      return;
    case 'punctuation_drills':
      await database.punctuation_drills.where('pack_id').equals(packId).delete();
      return;
    case 'dictation_drills':
      await database.dictation_drills.where('pack_id').equals(packId).delete();
      return;
    case 'translation_drills':
      await database.translation_drills.where('pack_id').equals(packId).delete();
      return;
    case 'culture_drills':
      await database.culture_drills.where('pack_id').equals(packId).delete();
      return;
    default:
      return;
  }
}

async function rebuildLexiconIndexForPack(database: SinoDrillDB, packId: string): Promise<void> {
  const [entries, sentences] = await Promise.all([
    database.entries.where('pack_id').equals(packId).toArray(),
    database.sentences.where('pack_id').equals(packId).toArray(),
  ]);
  const worksByEntryId = new Map<string, Set<string>>();
  for (const sent of sentences) {
    if (!sent.source?.work) continue;
    let set = worksByEntryId.get(sent.entry_id);
    if (!set) {
      set = new Set<string>();
      worksByEntryId.set(sent.entry_id, set);
    }
    set.add(sent.source.work);
  }
  await database.lexicon_index.where('pack_id').equals(packId).delete();
  if (entries.length === 0) return;
  const rows = entries.map((e) =>
    buildLexiconIndexRecord(e, e.pack_id, Array.from(worksByEntryId.get(e.entry_id) ?? []))
  );
  const CHUNK = 1000;
  for (let i = 0; i < rows.length; i += CHUNK) {
    await database.lexicon_index.bulkPut(rows.slice(i, i + CHUNK));
  }
}

export const EXTRA_DICT_PACK_ID = 'extra-shuowen-dict-v1';
export const EXTRA_EXAM_PACK_ID = 'extra-exam-v1';
export const EXTRA_EXAM_V2_PACK_ID = 'extra-exam-v2';
export const DEFAULT_PACK_CDN_BASE_URL = 'https://sinodrill-cdn.mteacase.dpdns.org/packs';
const LARGE_PACK_BYTES_THRESHOLD = 8 * 1024 * 1024;
export const SHA256_HEX_RE = /^[0-9a-f]{64}$/i;

export const ALLOWED_PACK_HOSTS = new Set([
  'sinodrill-cdn.mteacase.dpdns.org',
  'sinodrill-edge.mteacase.dpdns.org',
  'gitee.com',
  'github.com',
  'raw.githubusercontent.com',
]);

/**
 * Validates that a pack URL is either a same-origin relative path or an HTTPS URL
 * on the official SinoDrill allowlist (blocks `http://` downgrade, `javascript:`, unknown hosts).
 */
export function isAllowedPackUrl(rawUrl: string): boolean {
  const trimmed = rawUrl.trim();
  if (!trimmed) return false;
  if (/^\/\//.test(trimmed)) return false;
  if (/^[a-z][a-z0-9+.-]*:/i.test(trimmed)) {
    try {
      const parsed = new URL(trimmed);
      if (parsed.protocol !== 'https:') return false;
      const currentHost =
        typeof window !== 'undefined' ? window.location.hostname.toLowerCase() : '';
      const host = parsed.hostname.toLowerCase();
      return ALLOWED_PACK_HOSTS.has(host) || (Boolean(currentHost) && host === currentHost);
    } catch {
      return false;
    }
  }
  return !trimmed.includes('..');
}

export async function computeSha256Hex(buffer: ArrayBuffer): Promise<string> {
  if (typeof crypto === 'undefined' || !crypto.subtle?.digest) {
    throw new Error('当前浏览器环境不支持安全校验，请通过 HTTPS 地址访问本应用后重试。');
  }
  const bytes = new Uint8Array(buffer);
  const nodeBuffer = (
    globalThis as { Buffer?: { from(data: Uint8Array): Uint8Array } }
  ).Buffer;
  const input =
    nodeBuffer && typeof nodeBuffer.from === 'function'
      ? nodeBuffer.from(bytes)
      : bytes;
  const digest = await crypto.subtle.digest('SHA-256', input as BufferSource);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}

export async function fetchVerifiedJson<T>(
  url: string,
  expectedSha256: string,
  fetchImpl: typeof fetch = fetch
): Promise<T> {
  const expected = (expectedSha256 ?? '').trim().toLowerCase();
  if (!SHA256_HEX_RE.test(expected)) {
    throw new Error('资源清单缺少有效的文件校验码，已拒绝加载以保障安全。');
  }
  const response = await fetchImpl(url);
  if (!response.ok) {
    throw new Error(`下载失败 (${response.status})`);
  }
  const buffer = await response.arrayBuffer();
  const actual = await computeSha256Hex(buffer);
  if (actual !== expected) {
    throw new Error(`文件完整性校验未通过（期望 ${expected.slice(0, 8)}，实际 ${actual.slice(0, 8)}）`);
  }
  const text = new TextDecoder('utf-8').decode(buffer);
  return JSON.parse(text) as T;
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

/**
 * Selects ordered candidate base URLs for a pack item.
 * Large packs (e.g. extra-shuowen-dict-v1 at 13.93 MB) prioritize direct R2 CDN or VITE_PACK_BASE_URL,
 * automatically falling back to app-relative `${BASE_URL}packs`.
 */
export function getPackBaseUrlsForItem(
  item: Pick<RegistryPackItem, 'pack_id' | 'pack_type' | 'total_size_bytes' | 'bundled'>,
  explicitBaseUrl?: string,
  env: { VITE_PACK_BASE_URL?: string; BASE_URL?: string } = import.meta.env
): string[] {
  if (explicitBaseUrl && explicitBaseUrl.trim()) {
    return [explicitBaseUrl.trim().replace(/\/+$/, '')];
  }
  const configured = env.VITE_PACK_BASE_URL?.trim().replace(/\/+$/, '');
  const appBase = env.BASE_URL || '/';
  const normalizedAppBase = appBase.endsWith('/') ? appBase : `${appBase}/`;
  const relativeBase = `${normalizedAppBase}packs`;
  const isLargePack =
    !item.bundled &&
    (item.pack_id === EXTRA_DICT_PACK_ID || item.total_size_bytes >= LARGE_PACK_BYTES_THRESHOLD);

  const list: string[] = [];
  if (isLargePack) {
    list.push(DEFAULT_PACK_CDN_BASE_URL);
    if (configured) list.push(configured);
    list.push(relativeBase);
  } else {
    if (configured) list.push(configured);
    list.push(relativeBase);
    list.push(DEFAULT_PACK_CDN_BASE_URL);
  }
  return Array.from(new Set(list));
}

export function resolvePackUrl(baseUrl: string | undefined, relativeOrAbsolute: string): string {
  const trimmed = relativeOrAbsolute.trim();
  if (/^[a-z][a-z0-9+.-]*:/i.test(trimmed) || /^\/\//.test(trimmed)) {
    if (!isAllowedPackUrl(trimmed)) {
      throw new Error('拒绝访问非官方来源或不安全的资源地址。');
    }
    return trimmed;
  }
  const cleanRel = trimmed.replace(/^\/+/, '');
  const effectiveBase = baseUrl ? baseUrl.replace(/\/+$/, '') : getDefaultPackBaseUrl();
  const resolved = `${effectiveBase}/${cleanRel}`;
  if (!isAllowedPackUrl(resolved)) {
    throw new Error('拒绝访问非官方来源或不安全的资源地址。');
  }
  return resolved;
}

export async function fetchPackRegistry(
  baseUrl?: string,
  fetchImpl: typeof fetch = fetch
): Promise<PackRegistry> {
  const primaryUrl = resolvePackUrl(baseUrl, 'registry.json');
  const res = await fetchImpl(primaryUrl, { cache: 'no-cache' });
  if (!res.ok) {
    throw new Error(`无法获取资源目录（${res.status}）`);
  }
  return (await res.json()) as PackRegistry;
}

export function buildLexiconIndexRecord(
  entry: Omit<Entry, 'pack_id'> & { pack_id?: string },
  packId: string,
  sentenceWorks: string[] = []
): LexiconIndexRecord {
  const tradForms = Array.from(
    new Set(
      entry.etymology_branches
        .map((b) => b.trad_form.trim())
        .filter((t) => Boolean(t))
    )
  );
  const pinyins = Array.from(
    new Set(
      entry.senses
        .map((s) => s.pinyin.trim())
        .filter((p) => Boolean(p))
    )
  );
  const pinyinTokens = tokenizePinyin(pinyins);
  const { sourceTier, hasTextbookAlign } = computeLexiconSourceTier(
    packId,
    entry.wordbook_ids,
    entry.senses
  );

  // Order senses for concise preview: textbook/non-Shuowen senses first
  const sortedSenses = [...entry.senses].sort((a, b) => {
    const aAligned = a.textbook_gloss_align?.trim() || a.pos !== '字源' ? 0 : 1;
    const bAligned = b.textbook_gloss_align?.trim() || b.pos !== '字源' ? 0 : 1;
    return aAligned - bAligned;
  });

  const previewGlosses = Array.from(
    new Set(
      sortedSenses
        .map((s) => s.gloss.trim())
        .filter((g) => Boolean(g))
    )
  ).slice(0, 3);

  const sourceWorks = extractSourceWorksFromEntry(entry, sentenceWorks);
  const cleanRadical = normalizeDisplayCjk(entry.radical || '').trim();
  const primaryBranch = entry.etymology_branches[0];

  return {
    entry_id: entry.entry_id,
    pack_id: packId,
    char: entry.char,
    category: entry.category,
    radical: cleanRadical,
    trad_forms: tradForms,
    primary_trad_form: primaryBranch?.trad_form || entry.char,
    seal_glyph_key: primaryBranch?.seal_glyph_key ?? null,
    pinyin_display: pinyins.join(' · '),
    pinyin_norm_tokens: pinyinTokens,
    preview_glosses: previewGlosses,
    total_senses: entry.senses.length,
    source_tier: sourceTier,
    has_textbook_align: hasTextbookAlign,
    source_works: sourceWorks,
    search_blob: buildSearchBlob({
      char: entry.char,
      tradForms,
      radical: cleanRadical,
      pinyinTokens,
      glossParts: entry.senses.map((s) => s.textbook_gloss_align || s.gloss),
      sourceWorks,
    }),
  };
}

export async function rebuildLexiconIndex(database: SinoDrillDB): Promise<number> {
  const [entries, sentences] = await Promise.all([
    database.entries.toArray(),
    database.sentences.toArray(),
  ]);
  const worksByEntryId = new Map<string, Set<string>>();
  for (const sent of sentences) {
    if (!sent.source?.work) continue;
    let set = worksByEntryId.get(sent.entry_id);
    if (!set) {
      set = new Set<string>();
      worksByEntryId.set(sent.entry_id, set);
    }
    set.add(sent.source.work);
  }
  const rows = entries.map((e) =>
    buildLexiconIndexRecord(e, e.pack_id, Array.from(worksByEntryId.get(e.entry_id) ?? []))
  );
  await database.transaction('rw', [database.lexicon_index], async () => {
    await database.lexicon_index.clear();
    const CHUNK = 1000;
    for (let i = 0; i < rows.length; i += CHUNK) {
      await database.lexicon_index.bulkPut(rows.slice(i, i + CHUNK));
    }
  });
  return rows.length;
}

export interface InstallProgress {
  packId: string;
  phase: 'manifest' | 'downloading' | 'committing';
  completedShards: number;
  totalShards: number;
  currentFile?: string;
}

export interface InstallPackOptions {
  force?: boolean;
  appVersion?: string;
}

export async function installOrUpdatePack(
  database: SinoDrillDB,
  registryItem: RegistryPackItem,
  baseUrl?: string,
  onProgress?: (p: InstallProgress) => void,
  fetchImpl: typeof fetch = fetch,
  options?: InstallPackOptions
): Promise<PackManifest> {
  const appVersion = options?.appVersion?.trim() || getCurrentAppVersion();
  const forceReload = Boolean(options?.force);

  // Enforce min_app_version before touching network shards or local DB
  assertCompatibleAppVersion(registryItem.min_app_version, appVersion, registryItem.title);

  const candidateBases = getPackBaseUrlsForItem(registryItem, baseUrl);
  let activeBase = candidateBases[0];
  let manifest: PackManifest | null = null;
  let manifestError: Error | null = null;

  onProgress?.({
    packId: registryItem.pack_id,
    phase: 'manifest',
    completedShards: 0,
    totalShards: 1,
    currentFile: '清单文件',
  });

  for (const candidate of candidateBases) {
    try {
      const manifestUrl = resolvePackUrl(candidate, registryItem.manifest_url);
      manifest = await fetchVerifiedJson<PackManifest>(
        manifestUrl,
        registryItem.manifest_sha256,
        fetchImpl
      );
      activeBase = candidate;
      break;
    } catch (err) {
      manifestError = err instanceof Error ? err : new Error(String(err));
    }
  }

  if (!manifest) {
    throw manifestError ?? new Error(`无法获取数据包清单（${registryItem.title}）`);
  }

  // Re-verify min_app_version from verified manifest before applying any changes
  assertCompatibleAppVersion(
    manifest.min_app_version,
    appVersion,
    manifest.title || registryItem.title
  );

  // Check dependencies
  if (manifest.dependencies.length > 0) {
    const installed = await database.installed_packs.toArray();
    const installedSet = new Set(installed.map((p) => p.pack_id));
    for (const dep of manifest.dependencies) {
      if (!installedSet.has(dep)) {
        throw new Error('请先下载安装基础词库后再安装此扩展包');
      }
    }
  }

  // Plan shards to download & kinds to clear (supports hash diff, removed shards, missing tables, and force reload)
  const existingShards = await database.installed_shards
    .where('pack_id')
    .equals(manifest.pack_id)
    .toArray();
  const existingHashMap = new Map(existingShards.map((s) => [s.file, s.sha256]));
  const manifestFileSet = new Set(manifest.shards.map((s) => s.file));

  const removedKinds = new Set<ShardDescriptor['kind']>();
  for (const prev of existingShards) {
    if (!manifestFileSet.has(prev.file)) {
      const inferred = prev.kind ?? inferShardKindFromFile(prev.file);
      if (inferred) {
        removedKinds.add(inferred);
      }
    }
  }

  const shardsByKind = new Map<ShardDescriptor['kind'], ShardDescriptor[]>();
  for (const s of manifest.shards) {
    const arr = shardsByKind.get(s.kind) ?? [];
    arr.push(s);
    shardsByKind.set(s.kind, arr);
  }

  const affectedKinds = new Set<ShardDescriptor['kind']>();
  if (forceReload) {
    for (const kind of shardsByKind.keys()) {
      affectedKinds.add(kind);
    }
  } else {
    // Any shard hash mismatch marks its entire kind for clean reload so deleted rows cannot linger
    for (const s of manifest.shards) {
      if (existingHashMap.get(s.file)?.toLowerCase() !== s.sha256.toLowerCase()) {
        affectedKinds.add(s.kind);
      }
    }
    // Any removed shard whose kind still exists in the new manifest forces a clean reload of that kind
    for (const removedKind of removedKinds) {
      if (shardsByKind.has(removedKind)) {
        affectedKinds.add(removedKind);
      }
    }
    // Verify actual local row counts for every expected non-empty kind (bypass hash early-return if table is empty)
    for (const [kind, kindShards] of shardsByKind.entries()) {
      if (affectedKinds.has(kind)) continue;
      const expectedCount = getExpectedCountForKind(manifest, kind, kindShards);
      if (expectedCount === 0) continue;
      const actualCount = await countRowsForKind(database, manifest.pack_id, kind);
      if (actualCount === 0) {
        affectedKinds.add(kind);
      }
    }
  }

  const shardsToDownload = manifest.shards.filter((s) => affectedKinds.has(s.kind));
  const kindsToClear = new Set<ShardDescriptor['kind']>([...removedKinds, ...affectedKinds]);

  if (!forceReload && shardsToDownload.length === 0 && removedKinds.size === 0) {
    await database.installed_packs.put({
      pack_id: manifest.pack_id,
      version: manifest.version,
      installed_at: new Date().toISOString(),
    });
    return manifest;
  }

  const packDirPrefix = registryItem.manifest_url.replace(/\/manifest\.json$/i, '');
  const orderedBases = [
    activeBase,
    ...candidateBases.filter((b) => b !== activeBase),
  ];

  let completedCount = 0;
  const downloadedPayloads = await mapConcurrent(shardsToDownload, 3, async (shard) => {
    let parsed: unknown;
    let lastErr: Error | null = null;
    for (const baseCandidate of orderedBases) {
      try {
        const shardUrl = resolvePackUrl(baseCandidate, `${packDirPrefix}/${shard.file}`);
        parsed = await fetchVerifiedJson<unknown>(shardUrl, shard.sha256, fetchImpl);
        lastErr = null;
        break;
      } catch (err) {
        lastErr = err instanceof Error ? err : new Error(String(err));
      }
    }
    if (lastErr) throw lastErr;

    completedCount += 1;
    onProgress?.({
      packId: manifest!.pack_id,
      phase: 'downloading',
      completedShards: completedCount,
      totalShards: shardsToDownload.length,
      currentFile: shard.file,
    });
    return { shard, parsed };
  });

  onProgress?.({
    packId: manifest.pack_id,
    phase: 'committing',
    completedShards: shardsToDownload.length,
    totalShards: shardsToDownload.length,
  });

  // Collect sentence source works upfront so lexicon_index includes textbook work tags
  const sentenceWorksByEntry = new Map<string, Set<string>>();
  for (const { shard, parsed } of downloadedPayloads) {
    if (shard.kind === 'sentences') {
      const data = parsed as { sentences: Array<Omit<Sentence, 'pack_id'>> };
      for (const s of data.sentences) {
        if (!s.source?.work) continue;
        let set = sentenceWorksByEntry.get(s.entry_id);
        if (!set) {
          set = new Set<string>();
          sentenceWorksByEntry.set(s.entry_id, set);
        }
        set.add(s.source.work);
      }
    }
  }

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
      database.punctuation_drills,
      database.dictation_drills,
      database.translation_drills,
      database.culture_drills,
      database.lexicon_index,
      database.installed_packs,
      database.installed_shards,
    ],
    async () => {
      const packId = manifest!.pack_id;

      // Clear every removed or changed kind cleanly before writing new rows
      for (const kind of kindsToClear) {
        await clearRowsForKind(database, packId, kind);
      }

      for (const { shard, parsed } of downloadedPayloads) {
        if (shard.kind === 'wordbooks') {
          const data = parsed as { wordbooks: Array<Omit<Wordbook, 'pack_id'>> };
          if (data.wordbooks.length > 0) {
            await database.wordbooks.bulkPut(
              data.wordbooks.map((w) => ({ ...w, pack_id: packId }))
            );
          }
        } else if (shard.kind === 'entries') {
          const data = parsed as { entries: Array<Omit<Entry, 'pack_id'>> };
          const entriesToPut: Entry[] = [];
          const sensesToPut: Sense[] = [];
          const indexToPut: LexiconIndexRecord[] = [];
          for (const e of data.entries) {
            entriesToPut.push({ ...e, pack_id: packId });
            for (const s of e.senses) {
              sensesToPut.push({
                ...s,
                entry_id: e.entry_id,
                pack_id: packId,
              });
            }
            const works = Array.from(sentenceWorksByEntry.get(e.entry_id) ?? []);
            indexToPut.push(buildLexiconIndexRecord(e, packId, works));
          }
          await database.entries.bulkPut(entriesToPut);
          await database.senses.bulkPut(sensesToPut);
          await database.lexicon_index.bulkPut(indexToPut);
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
        } else if (shard.kind === 'punctuation_drills') {
          const data = parsed as { drills: Array<Omit<PunctuationDrill, 'pack_id'>> };
          await database.punctuation_drills.bulkPut(
            data.drills.map((d) => ({ ...d, pack_id: packId }))
          );
        } else if (shard.kind === 'dictation_drills') {
          const data = parsed as { drills: Array<Omit<DictationDrill, 'pack_id'>> };
          await database.dictation_drills.bulkPut(
            data.drills.map((d) => ({ ...d, pack_id: packId }))
          );
        } else if (shard.kind === 'translation_drills') {
          const data = parsed as { drills: Array<Omit<TranslationDrill, 'pack_id'>> };
          await database.translation_drills.bulkPut(
            data.drills.map((d) => ({ ...d, pack_id: packId }))
          );
        } else if (shard.kind === 'culture_drills') {
          const data = parsed as { drills: Array<Omit<CultureDrill, 'pack_id'>> };
          await database.culture_drills.bulkPut(
            data.drills.map((d) => ({ ...d, pack_id: packId }))
          );
        }
      }

      if (kindsToClear.has('entries') || kindsToClear.has('sentences')) {
        await rebuildLexiconIndexForPack(database, packId);
      }

      const shardRecords: InstalledShard[] = manifest!.shards.map((s) => ({
        pack_id: packId,
        file: s.file,
        sha256: s.sha256,
        kind: s.kind,
      }));
      await database.installed_shards.where('pack_id').equals(packId).delete();
      await database.installed_shards.bulkPut(shardRecords);
      await database.installed_packs.put({
        pack_id: packId,
        version: manifest!.version,
        installed_at: new Date().toISOString(),
      });
    }
  );

  invalidateLexiconCache(database);
  return manifest;
}

export async function uninstallPack(database: SinoDrillDB, packId: string): Promise<void> {
  if (packId === 'core-exam-v1') {
    throw new Error('核心词库不可卸载');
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
      database.punctuation_drills,
      database.dictation_drills,
      database.translation_drills,
      database.culture_drills,
      database.lexicon_index,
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
        database.punctuation_drills.where('pack_id').equals(packId).delete(),
        database.dictation_drills.where('pack_id').equals(packId).delete(),
        database.translation_drills.where('pack_id').equals(packId).delete(),
        database.culture_drills.where('pack_id').equals(packId).delete(),
        database.lexicon_index.where('pack_id').equals(packId).delete(),
        database.installed_shards.where('pack_id').equals(packId).delete(),
        database.installed_packs.delete(packId),
      ]);
    }
  );
  invalidateLexiconCache(database);
}
