import type { SinoDrillDB } from './schema';
import type { LexiconIndexRecord } from '@/types/contracts';

export interface LexiconScopeCounts {
  total: number;
  core: number;
  textbook: number;
  shuowen: number;
}

interface CacheEntry {
  rows: LexiconIndexRecord[];
  counts: LexiconScopeCounts;
  countSnapshot: number;
}

const cacheByDb = new WeakMap<SinoDrillDB, CacheEntry>();

export async function getCachedLexiconRows(database: SinoDrillDB): Promise<CacheEntry> {
  const countSnapshot = await database.lexicon_index.count();
  const cached = cacheByDb.get(database);
  if (cached && cached.countSnapshot === countSnapshot) {
    return cached;
  }
  const rows = await database.lexicon_index.toArray();
  const counts: LexiconScopeCounts = {
    total: rows.length,
    core: 0,
    textbook: 0,
    shuowen: 0,
  };
  for (const row of rows) {
    if (row.source_tier === 0) counts.core += 1;
    if (row.has_textbook_align === 1) counts.textbook += 1;
    if (row.source_tier === 2) counts.shuowen += 1;
  }
  const entry: CacheEntry = { rows, counts, countSnapshot };
  cacheByDb.set(database, entry);
  return entry;
}

export function invalidateLexiconCache(database: SinoDrillDB): void {
  cacheByDb.delete(database);
}
