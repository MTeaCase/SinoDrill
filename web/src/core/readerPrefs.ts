export type ReaderMode = 'plain' | 'parallel' | 'cloze';

export interface ReaderStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

const KEY_LAST_PASSAGE_ID = 'sinodrill-last-passage-id';
const KEY_READER_MODE = 'sinodrill-reader-mode';
const KEY_READER_FONT_SIZE = 'sinodrill-reader-font-size';

function safeStorage(): ReaderStorage | null {
  try {
    if (
      typeof window !== 'undefined' &&
      window.localStorage &&
      typeof window.localStorage.getItem === 'function' &&
      typeof window.localStorage.setItem === 'function'
    ) {
      return window.localStorage;
    }
  } catch {
    // ignore storage access errors in SSR/restricted contexts
  }
  return null;
}

export function getLastPassageId(storage: ReaderStorage | null = safeStorage()): string | null {
  return storage?.getItem(KEY_LAST_PASSAGE_ID) ?? null;
}

export function setLastPassageId(
  passageId: string,
  storage: ReaderStorage | null = safeStorage()
): void {
  if (!passageId) return;
  storage?.setItem(KEY_LAST_PASSAGE_ID, passageId);
}

export function getSavedReaderMode(storage: ReaderStorage | null = safeStorage()): ReaderMode {
  const raw = storage?.getItem(KEY_READER_MODE);
  if (raw === 'plain' || raw === 'parallel' || raw === 'cloze') {
    return raw;
  }
  return 'parallel';
}

export function setSavedReaderMode(
  mode: ReaderMode,
  storage: ReaderStorage | null = safeStorage()
): void {
  storage?.setItem(KEY_READER_MODE, mode);
}

export function getSavedReaderFontSize(storage: ReaderStorage | null = safeStorage()): number {
  const raw = Number(storage?.getItem(KEY_READER_FONT_SIZE));
  if (Number.isFinite(raw) && raw >= 15 && raw <= 26) {
    return Math.round(raw);
  }
  return 19;
}

export function setSavedReaderFontSize(
  sizePx: number,
  storage: ReaderStorage | null = safeStorage()
): number {
  const clamped = Math.max(15, Math.min(26, Math.round(sizePx)));
  storage?.setItem(KEY_READER_FONT_SIZE, String(clamped));
  return clamped;
}
