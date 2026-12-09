import type { ContextPinyinItem } from '@/types/contracts';

export interface CodePointSliceResult {
  chars: string[];
  prefix: string;
  slice: string;
  suffix: string;
}

/**
 * Slices `text` strictly by 0-based half-open Unicode code-point indices `[start, end)`
 * using `Array.from(text)` so CJK Extension B/C/D surrogate pairs never shift offsets.
 */
export function sliceByCodePoints(text: string, span: [number, number]): CodePointSliceResult {
  const chars = Array.from(text);
  const start = Math.max(0, Math.min(span[0], chars.length));
  const end = Math.max(start, Math.min(span[1], chars.length));
  return {
    chars,
    prefix: chars.slice(0, start).join(''),
    slice: chars.slice(start, end).join(''),
    suffix: chars.slice(end).join(''),
  };
}

export interface RenderedCharToken {
  index: number;
  char: string;
  isHighlighted: boolean;
  pinyin?: string;
  pinyinNote?: string;
}

/**
 * Builds per-code-point tokens with target span highlighting and verified selective ruby pinyin.
 */
export function tokenizeSentenceWithRuby(
  text: string,
  highlightSpan?: [number, number] | null,
  contextPinyin?: ContextPinyinItem[] | null
): RenderedCharToken[] {
  const chars = Array.from(text);
  const pinyinMap = new Map<number, ContextPinyinItem>();

  if (contextPinyin) {
    for (const item of contextPinyin) {
      if (item.index >= 0 && item.index < chars.length && chars[item.index] === item.char) {
        pinyinMap.set(item.index, item);
      }
    }
  }

  const start = highlightSpan ? Math.max(0, highlightSpan[0]) : -1;
  const end = highlightSpan ? Math.min(chars.length, highlightSpan[1]) : -1;

  return chars.map((char, index) => {
    const py = pinyinMap.get(index);
    return {
      index,
      char,
      isHighlighted: highlightSpan ? index >= start && index < end : false,
      pinyin: py?.pinyin,
      pinyinNote: py?.note,
    };
  });
}
