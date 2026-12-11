import type { Entry, Sense } from '@/types/contracts';
import { normalizeDisplayCjk } from './unicode';

const EXTRA_PINYIN_MAP: Record<string, string> = {
  '\u0261': 'g', // Latin small letter script g (ɡ) used in Shuowen dataset
  'ü': 'v',
  'ǖ': 'v',
  'ǘ': 'v',
  'ǚ': 'v',
  'ǜ': 'v',
  'ā': 'a',
  'á': 'a',
  'ǎ': 'a',
  'à': 'a',
  'ē': 'e',
  'é': 'e',
  'ě': 'e',
  'è': 'e',
  'ī': 'i',
  'í': 'i',
  'ǐ': 'i',
  'ì': 'i',
  'ō': 'o',
  'ó': 'o',
  'ǒ': 'o',
  'ò': 'o',
  'ū': 'u',
  'ú': 'u',
  'ǔ': 'u',
  'ù': 'u',
  'ń': 'n',
  'ň': 'n',
  'ǹ': 'n',
  'ḿ': 'm',
};

/**
 * Normalizes tone-marked Mandarin pinyin into lowercase ASCII
 * (e.g. "zhōnɡ" -> "zhong", "lǚ" -> "lv lu").
 */
export function normalizePinyin(raw: string): string {
  if (!raw || !raw.trim()) return '';
  let mapped = '';
  for (const ch of raw.toLowerCase()) {
    mapped += EXTRA_PINYIN_MAP[ch] ?? ch;
  }
  const nfd = mapped.normalize('NFD');
  const stripped = nfd.replace(/[\u0300-\u036f]+/g, '');
  const primary = stripped
    .replace(/[^a-z0-9\s]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!primary) return '';
  if (primary.includes('v')) {
    return `${primary} ${primary.replace(/v/g, 'u')}`.trim();
  }
  return primary;
}

export function tokenizePinyin(pinyins: string[]): string[] {
  const tokens = new Set<string>();
  for (const py of pinyins) {
    const norm = normalizePinyin(py);
    if (!norm) continue;
    for (const part of norm.split(' ')) {
      if (part) tokens.add(part);
    }
  }
  return Array.from(tokens);
}

export function isAsciiPinyinQuery(query: string): boolean {
  const trimmed = query.trim();
  if (!trimmed) return false;
  return /^[a-zA-ZüÜ\s]+$/.test(trimmed);
}

export function computeLexiconSourceTier(
  packId: string,
  wordbookIds: string[],
  senses: Array<Pick<Sense, 'textbook_gloss_align' | 'pos'>>
): { sourceTier: 0 | 1 | 2; hasTextbookAlign: 0 | 1 } {
  const isCore = packId === 'core-exam-v1' || wordbookIds.length > 0;
  const hasTextbookAlign = senses.some(
    (s) => Boolean(s.textbook_gloss_align && s.textbook_gloss_align.trim().length > 0)
  )
    ? 1
    : 0;
  const sourceTier: 0 | 1 | 2 = isCore ? 0 : hasTextbookAlign ? 1 : 2;
  return { sourceTier, hasTextbookAlign };
}

export function extractSourceWorksFromEntry(
  entry: Pick<Entry, 'senses'>,
  sentenceWorks: string[] = []
): string[] {
  const works = new Set<string>();
  for (const w of sentenceWorks) {
    if (w.trim()) works.add(w.trim());
  }
  for (const s of entry.senses) {
    const tip = s.mnemonic_tip || '';
    const matches = tip.match(/《([^》]+)》/g);
    if (matches) {
      for (const m of matches) {
        const inner = m.slice(1, -1).trim();
        if (inner && inner !== '说文') works.add(inner);
      }
    }
  }
  return Array.from(works).slice(0, 8);
}

export function buildSearchBlob(params: {
  char: string;
  tradForms: string[];
  radical: string;
  pinyinTokens: string[];
  glossParts: string[];
  sourceWorks: string[];
}): string {
  const parts = new Set<string>();
  const addClean = (val: string) => {
    const clean = normalizeDisplayCjk(val).trim().toLowerCase();
    if (clean) parts.add(clean);
  };
  addClean(params.char);
  params.tradForms.forEach(addClean);
  addClean(params.radical);
  params.pinyinTokens.forEach((t) => parts.add(t.toLowerCase()));
  params.glossParts.slice(0, 8).forEach(addClean);
  params.sourceWorks.slice(0, 6).forEach(addClean);
  return Array.from(parts).join(' ');
}
