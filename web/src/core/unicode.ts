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

const RARE_RADICAL_FALLBACKS: ReadonlyMap<number, string> = new Map([
  [0x20b1e, '廾'], // 𠬞
  [0x28e0f, '阜'], // 𨸏
  [0x26951, '臼'], // 𦥑
  [0x2a7b6, '白'], // 𪞶
]);

const KANGXI_TO_CJK =
  '一丨丶丿乙亅二亠人儿入八冂冖氷几凵刀力勹匕匚匸十卜卩厂厶又' +
  '口囗土士夂夊夕大女子宀寸小尢尸屮山巛工己巾干幺广廴廾弋弓彐彡彳' +
  '心戈戶手支攴文斗斤方无日曰月木欠止歹殳毋比毛氏气水火爪父爻爿片牙牛犬' +
  '玄玉瓜瓦甘生用田疋疒癶白皮皿目矛矢石示禸禾穴立' +
  '竹米糸缶网羊羽老而耒耳聿肉臣自至臼舌舛舟艮色艸虍虫血行衣襾' +
  '見角言谷豆豕豸貝赤走足身車辛辰辵邑酉釆里' +
  '金長門阜隶隹雨靑非面革韋韭音頁風飛食首香' +
  '馬骨高髟鬥鬯鬲鬼魚鳥鹵鹿麥麻黃黍黑黹黽鼎鼓鼠鼻齊齒龍龜龠';

/**
 * Normalizes Ext-B Shuowen radicals, Kangxi radicals (`U+2F00..U+2FD5`), and IDS operators
 * (`U+2FF0..U+2FFB`) for display so devices without CJK Ext-B / Kangxi fonts never render
 * missing-glyph boxes (`▯`). Display-only: never use on indexed spans.
 */
export function normalizeDisplayCjk(raw: string): string {
  if (!raw) return raw;
  const out: string[] = [];
  for (const ch of raw) {
    const cp = ch.codePointAt(0);
    if (cp === undefined) continue;
    const rareFallback = RARE_RADICAL_FALLBACKS.get(cp);
    if (rareFallback !== undefined) {
      out.push(rareFallback);
    } else if (cp >= 0x2f00 && cp <= 0x2fd5) {
      const idx = cp - 0x2f00;
      out.push(KANGXI_TO_CJK[idx] ?? ' ');
    } else if (cp >= 0x2ff0 && cp <= 0x2ffb) {
      // omit IDS structural operators like ⿱/⿰ from display
    } else {
      out.push(ch);
    }
  }
  return out.join('');
}
