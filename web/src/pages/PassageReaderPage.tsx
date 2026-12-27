import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowLeft,
  Bookmark,
  BookOpen,
  ChevronDown,
  ChevronUp,
  GitFork,
  Type,
  Volume2,
  X,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { recordReadPassage } from '@/core/badges';
import { getGrammarTagLabel, getTextbookFullLabel } from '@/core/labels';
import {
  getSavedReaderFontSize,
  getSavedReaderMode,
  setLastPassageId,
  setSavedReaderFontSize,
  setSavedReaderMode,
  type ReaderMode,
} from '@/core/readerPrefs';
import { speakClassicalText } from '@/core/tts';
import { normalizeDisplayCjk } from '@/core/unicode';
import { lookupCharEntries, toggleBookmark } from '@/db/queries';
import { db } from '@/db/schema';
import { EXTRA_DICT_PACK_ID } from '@/packs/packManager';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import type {
  Entry,
  PassageAnnotation,
  PassageParagraph,
  Sentence,
} from '@/types/contracts';

interface TextSegment {
  text: string;
  annotation?: PassageAnnotation;
  key: string;
}

const HAN_CHAR_REGEX = /^\p{Script=Han}$/u;

/**
 * Splits a paragraph strictly by Unicode code points (`Array.from`) so clickable
 * textbook footnote annotations align even when Extension-B characters appear.
 */
function segmentParagraph(para: PassageParagraph): TextSegment[] {
  const chars = Array.from(para.text);
  const sorted = [...para.annotations].sort((a, b) => a.span[0] - b.span[0]);
  const segments: TextSegment[] = [];
  let cursor = 0;

  for (let i = 0; i < sorted.length; i += 1) {
    const ann = sorted[i];
    const start = Math.max(cursor, ann.span[0]);
    const end = Math.min(chars.length, ann.span[1]);
    if (start > cursor) {
      segments.push({
        text: chars.slice(cursor, start).join(''),
        key: `plain_${para.para_index}_${cursor}`,
      });
    }
    if (end > start) {
      segments.push({
        text: chars.slice(start, end).join(''),
        annotation: ann,
        key: `ann_${para.para_index}_${start}_${i}`,
      });
      cursor = end;
    }
  }

  if (cursor < chars.length) {
    segments.push({
      text: chars.slice(cursor).join(''),
      key: `plain_${para.para_index}_${cursor}`,
    });
  }
  return segments;
}

interface LookupSheetState {
  title: string;
  annotation: PassageAnnotation | null;
  loadingDict: boolean;
  dictEntries: Array<{ entry: Entry; sentences: Sentence[] }>;
}

export function PassageReaderPage() {
  const { passageId } = useParams<{ passageId: string }>();
  const navigate = useNavigate();
  const { registry } = usePackBootstrap();

  const passageQuery = useLiveQuery(async () => {
    if (!passageId) return { status: 'missing' as const, passage: null };
    const row = await db.passages.get(passageId);
    return row
      ? { status: 'found' as const, passage: row }
      : { status: 'missing' as const, passage: null };
  }, [passageId]);
  const passage = passageQuery?.status === 'found' ? passageQuery.passage : undefined;

  useEffect(() => {
    if (passage?.passage_id) {
      recordReadPassage(passage.passage_id);
    }
  }, [passage?.passage_id]);
  const extraDictCountLabel = useMemo(() => {
    const pack = (registry?.packs ?? []).find((p) => p.pack_id === EXTRA_DICT_PACK_ID);
    const count = pack?.counts_preview?.entries;
    return typeof count === 'number' && count > 0 ? `${count.toLocaleString('en-US')} 词条` : '万余词条';
  }, [registry]);
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const bookmark = useLiveQuery(
    () => (passageId ? db.bookmarks.get(['passage', passageId]) : undefined),
    [passageId]
  );
  const extraInstalled = useLiveQuery(
    async () => Boolean(await db.installed_packs.get(EXTRA_DICT_PACK_ID)),
    []
  );

  const [readerMode, setReaderMode] = useState<ReaderMode>(() => getSavedReaderMode());
  const [fontSizePx, setFontSizePx] = useState<number>(() => getSavedReaderFontSize());
  const [showFontBar, setShowFontBar] = useState(false);
  const [backgroundExpanded, setBackgroundExpanded] = useState(false);
  const [revealedClozeKeys, setRevealedClozeKeys] = useState<Set<string>>(() => new Set());
  const [lookupSheet, setLookupSheet] = useState<LookupSheetState | null>(null);
  const [expandDictInAnnotation, setExpandDictInAnnotation] = useState(false);
  const [bookmarkedEntryIds, setBookmarkedEntryIds] = useState<Set<string>>(() => new Set());
  const [bookmarkedSenseIds, setBookmarkedSenseIds] = useState<Set<string>>(() => new Set());
  const [ttsNotice, setTtsNotice] = useState(false);

  useEffect(() => {
    if (passage?.passage_id) {
      setLastPassageId(passage.passage_id);
    }
  }, [passage?.passage_id]);

  useEffect(() => {
    setRevealedClozeKeys(new Set());
    setBackgroundExpanded(false);
    setTtsNotice(false);
    setLookupSheet(null);
  }, [passageId]);

  const sameVolumePassages = useLiveQuery(
    () =>
      passage
        ? db.passages.where('textbook_volume').equals(passage.textbook_volume).sortBy('passage_id')
        : [],
    [passage?.textbook_volume]
  );

  const { prevPassage, nextPassage } = useMemo(() => {
    if (!passage || !sameVolumePassages?.length) return { prevPassage: null, nextPassage: null };
    const idx = sameVolumePassages.findIndex((p) => p.passage_id === passage.passage_id);
    if (idx === -1) return { prevPassage: null, nextPassage: null };
    return {
      prevPassage: idx > 0 ? sameVolumePassages[idx - 1] : null,
      nextPassage: idx < sameVolumePassages.length - 1 ? sameVolumePassages[idx + 1] : null,
    };
  }, [passage, sameVolumePassages]);

  const segmentedParagraphs = useMemo(() => {
    if (!passage) return [];
    return passage.paragraphs.map((p) => ({
      para: p,
      segments: segmentParagraph(p),
    }));
  }, [passage]);

  const handleModeChange = (mode: ReaderMode) => {
    setReaderMode(mode);
    setSavedReaderMode(mode);
  };

  const handleAdjustFont = (delta: number) => {
    setFontSizePx((prev) => setSavedReaderFontSize(prev + delta));
  };

  const loadBookmarkedMap = async (
    entries: Array<{ entry: Entry }>,
    senseId?: string | null
  ) => {
    const bmEntrySet = new Set<string>();
    const bmSenseSet = new Set<string>();
    for (const item of entries) {
      const bm = await db.bookmarks.get(['entry', item.entry.entry_id]);
      if (bm) bmEntrySet.add(item.entry.entry_id);
    }
    if (senseId) {
      const sBm = await db.bookmarks.get(['sense', senseId]);
      if (sBm) bmSenseSet.add(senseId);
    }
    setBookmarkedEntryIds(bmEntrySet);
    setBookmarkedSenseIds(bmSenseSet);
  };

  const handleSelectAnnotation = async (ann: PassageAnnotation, segmentKey: string) => {
    setRevealedClozeKeys((prev) => {
      if (prev.has(segmentKey)) return prev;
      const next = new Set(prev);
      next.add(segmentKey);
      return next;
    });
    setExpandDictInAnnotation(false);
    setLookupSheet({
      title: ann.surface,
      annotation: ann,
      loadingDict: true,
      dictEntries: [],
    });

    let matched: Array<{ entry: Entry; sentences: Sentence[] }> = [];
    if (ann.entry_id) {
      const linked = await db.entries.get(ann.entry_id);
      if (linked) {
        const sents = await db.sentences.where('entry_id').equals(linked.entry_id).toArray();
        matched = [{ entry: linked, sentences: sents }];
      }
    }
    if (matched.length === 0) {
      const firstChar = Array.from(ann.surface)[0];
      if (firstChar) {
        matched = await lookupCharEntries(firstChar);
      }
    }
    await loadBookmarkedMap(matched, ann.sense_id);
    setLookupSheet((cur) =>
      cur && cur.title === ann.surface && cur.annotation === ann
        ? { ...cur, loadingDict: false, dictEntries: matched }
        : cur
    );
  };

  const handleLookupChar = async (ch: string) => {
    const clean = ch.trim();
    if (!clean) return;
    setExpandDictInAnnotation(true);
    setLookupSheet({
      title: clean,
      annotation: null,
      loadingDict: true,
      dictEntries: [],
    });
    const matched = await lookupCharEntries(clean);
    await loadBookmarkedMap(matched, null);
    setLookupSheet((cur) =>
      cur && cur.title === clean && cur.annotation === null
        ? { ...cur, loadingDict: false, dictEntries: matched }
        : cur
    );
  };

  const handleToggleEntryBookmark = async (entryId: string) => {
    const note = passage ? `《${passage.title}》` : undefined;
    const active = await toggleBookmark('entry', entryId, note);
    setBookmarkedEntryIds((prev) => {
      const next = new Set(prev);
      if (active) next.add(entryId);
      else next.delete(entryId);
      return next;
    });
  };

  const handleToggleSenseBookmark = async (senseId: string) => {
    const note = passage ? `《${passage.title}》` : undefined;
    const active = await toggleBookmark('sense', senseId, note);
    setBookmarkedSenseIds((prev) => {
      const next = new Set(prev);
      if (active) next.add(senseId);
      else next.delete(senseId);
      return next;
    });
  };

  if (passageQuery === undefined) {
    return (
      <AppShell hideBottomNav>
        <div className="p-6 text-center text-sm text-[var(--sd-text-muted)]">正在加载课文…</div>
      </AppShell>
    );
  }

  if (passageQuery.status === 'missing' || !passage) {
    return (
      <AppShell hideBottomNav>
        <header className="px-4 py-3 flex items-center gap-2 border-b border-[var(--sd-divider)]">
          <button
            type="button"
            onClick={() => navigate(-1)}
            aria-label="返回"
            className="w-10 h-10 flex items-center justify-center"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <h1 className="text-base font-bold font-reading">统编版课文精读</h1>
        </header>
        <main className="p-6 flex-1 flex items-center justify-center">
          <div className="max-w-sm w-full bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-xl p-6 text-center space-y-3">
            <BookOpen className="w-9 h-9 mx-auto text-[var(--sd-text-muted)]" />
            <h2 className="text-base font-bold font-reading">未找到该课文或所属分册未安装</h2>
            <p className="text-xs text-[var(--sd-text-muted)] leading-relaxed">
              当前离线库中未检索到该篇目。请返回课文目录确认对应教材分册是否已下载安装。
            </p>
            <div className="flex flex-wrap justify-center gap-2 pt-1">
              <button
                type="button"
                onClick={() => navigate(-1)}
                className="px-4 py-2 text-xs font-medium border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] rounded-lg"
              >
                返回上页
              </button>
              <Link
                to="/passages"
                className="px-4 py-2 text-xs font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)] rounded-lg"
              >
                前往课文目录
              </Link>
              <Link
                to="/packs"
                className="px-4 py-2 text-xs font-medium border border-[var(--sd-border)] bg-[var(--sd-surface)] rounded-lg"
              >
                下载分册
              </Link>
            </div>
          </div>
        </main>
      </AppShell>
    );
  }

  const isClozeMode = readerMode === 'cloze';
  const showTranslations = readerMode === 'parallel';
  const selectedAnn = lookupSheet?.annotation ?? null;

  const renderLookupBody = () => {
    if (!lookupSheet) return null;
    return (
      <div className="space-y-3">
        <div className="flex items-start justify-between gap-2">
          <div className="flex items-baseline gap-2 flex-wrap">
            {lookupSheet.annotation ? (
              <>
                <span className="text-lg font-bold font-reading text-[var(--sd-highlight-target)]">
                  {lookupSheet.annotation.surface}
                </span>
                {lookupSheet.annotation.pinyin && (
                  <span className="text-xs font-medium text-[var(--sd-pinyin-text)]">
                    [{lookupSheet.annotation.pinyin}]
                  </span>
                )}
                <span className="text-[11px] px-1.5 py-0.5 bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] font-semibold rounded">
                  教材课下注释
                </span>
                {lookupSheet.annotation.grammar_tags.map((tag) => (
                  <span
                    key={tag}
                    className="text-[11px] px-1.5 py-0.5 bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)] rounded"
                  >
                    {getGrammarTagLabel(tag)}
                  </span>
                ))}
              </>
            ) : (
              <span className="text-lg font-bold font-reading text-[var(--sd-primary)]">
                全库秒查 · 「{lookupSheet.title}」
              </span>
            )}
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            {(() => {
              const annSenseId = lookupSheet.annotation?.sense_id;
              const fallbackEntryId =
                lookupSheet.annotation?.entry_id ?? lookupSheet.dictEntries[0]?.entry.entry_id;
              if (annSenseId) {
                const isSaved = bookmarkedSenseIds.has(annSenseId);
                return (
                  <button
                    type="button"
                    onClick={() => void handleToggleSenseBookmark(annSenseId)}
                    className={`px-2.5 py-1 text-xs font-semibold rounded-lg border inline-flex items-center gap-1 ${
                      isSaved
                        ? 'bg-[var(--sd-primary-container)] text-[var(--sd-accent-seal)] border-[var(--sd-accent-seal)]/40'
                        : 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                    }`}
                  >
                    <Bookmark className="w-3.5 h-3.5" fill={isSaved ? 'currentColor' : 'none'} />
                    {isSaved ? '已收藏生词' : '收藏生词'}
                  </button>
                );
              }
              if (fallbackEntryId) {
                const isSaved = bookmarkedEntryIds.has(fallbackEntryId);
                return (
                  <button
                    type="button"
                    onClick={() => void handleToggleEntryBookmark(fallbackEntryId)}
                    className={`px-2.5 py-1 text-xs font-semibold rounded-lg border inline-flex items-center gap-1 ${
                      isSaved
                        ? 'bg-[var(--sd-primary-container)] text-[var(--sd-accent-seal)] border-[var(--sd-accent-seal)]/40'
                        : 'bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                    }`}
                  >
                    <Bookmark className="w-3.5 h-3.5" fill={isSaved ? 'currentColor' : 'none'} />
                    {isSaved ? '已收藏生词' : '收藏生词'}
                  </button>
                );
              }
              return null;
            })()}
            <button
              type="button"
              onClick={() => setLookupSheet(null)}
              aria-label="关闭注释浮层"
              className="p-1 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {lookupSheet.annotation && (
          <div className="space-y-2">
            <p className="text-sm leading-relaxed text-[var(--sd-text-primary)]">
              {lookupSheet.annotation.gloss}
            </p>
            {lookupSheet.dictEntries.length > 0 && (
              <button
                type="button"
                onClick={() => setExpandDictInAnnotation((v) => !v)}
                className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--sd-primary)] hover:underline"
              >
                {expandDictInAnnotation ? '收起词典全解' : '展开词典全解与《说文》义项'}
                {expandDictInAnnotation ? (
                  <ChevronUp className="w-3.5 h-3.5" />
                ) : (
                  <ChevronDown className="w-3.5 h-3.5" />
                )}
              </button>
            )}
          </div>
        )}

        {lookupSheet.loadingDict ? (
          <div className="text-xs text-[var(--sd-text-muted)]">
            正在检索内置词典与《说文解字》…
          </div>
        ) : (!lookupSheet.annotation || expandDictInAnnotation) &&
          lookupSheet.dictEntries.length > 0 ? (
          <div className="space-y-2.5 pt-2 border-t border-[var(--sd-divider)]">
            {lookupSheet.dictEntries.map(({ entry }) => {
              const branch = entry.etymology_branches[0];
              const isBm = bookmarkedEntryIds.has(entry.entry_id);
              const sortedSenses = [...entry.senses]
                .sort((a, b) => {
                  const aScore = a.textbook_gloss_align || a.pos !== '字源' ? 0 : 1;
                  const bScore = b.textbook_gloss_align || b.pos !== '字源' ? 0 : 1;
                  return aScore - bScore;
                })
                .slice(0, 4);
              const pinyins = Array.from(
                new Set(sortedSenses.map((s) => s.pinyin).filter(Boolean))
              ).join(' / ');

              return (
                <div
                  key={entry.entry_id}
                  className="p-3 bg-[var(--sd-surface-variant)]/55 border border-[var(--sd-border)] rounded-lg space-y-2"
                >
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-baseline gap-2 flex-wrap">
                      <span className="text-lg font-bold font-reading">{entry.char}</span>
                      {branch && branch.trad_form !== entry.char && (
                        <span className="text-xs text-[var(--sd-text-secondary)]">
                          正体 {branch.trad_form}
                        </span>
                      )}
                      {pinyins && (
                        <span className="text-xs font-medium text-[var(--sd-pinyin-text)]">
                          {pinyins}
                        </span>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={() => void handleToggleEntryBookmark(entry.entry_id)}
                      aria-label={`收藏 ${entry.char}`}
                      className={`p-1 ${
                        isBm ? 'text-[var(--sd-accent-seal)]' : 'text-[var(--sd-text-muted)]'
                      }`}
                    >
                      <Bookmark className="w-4 h-4" fill={isBm ? 'currentColor' : 'none'} />
                    </button>
                  </div>

                  <div className="space-y-1 text-xs text-[var(--sd-text-primary)]">
                    {sortedSenses.map((s, idx) => (
                      <div key={s.sense_id}>
                        {idx + 1}. [{s.pos}] {s.gloss}
                      </div>
                    ))}
                  </div>

                  {branch?.shuowen_raw && (
                    <p className="text-xs text-[var(--sd-text-muted)] line-clamp-2">
                      《说文》：{normalizeDisplayCjk(branch.shuowen_raw)}
                    </p>
                  )}

                  <Link
                    to={`/lexicon/${entry.entry_id}${
                      lookupSheet.annotation?.sense_id
                        ? `?sense=${lookupSheet.annotation.sense_id}`
                        : sortedSenses[0]
                          ? `?sense=${sortedSenses[0].sense_id}`
                          : ''
                    }`}
                    onClick={() => setLookupSheet(null)}
                    className="w-full py-2 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold rounded inline-flex items-center justify-center gap-1.5"
                  >
                    <GitFork className="w-3.5 h-3.5" />
                    查看「{entry.char}」完整词典释义与字源
                  </Link>
                </div>
              );
            })}
          </div>
        ) : !lookupSheet.annotation ? (
          <div className="text-xs text-[var(--sd-text-secondary)] space-y-2 pt-1">
            <p>
              {extraInstalled
                ? `当前词典索引暂未收录「${lookupSheet.title}」。`
                : `核心 274 词库暂未收录「${lookupSheet.title}」。下载《说文》全库扩展词典（${extraDictCountLabel}）即可实现正文任意汉字点击秒查！`}
            </p>
            {!extraInstalled && (
              <Link
                to="/lexicon"
                className="inline-flex items-center gap-1 font-semibold text-[var(--sd-primary)] hover:underline"
              >
                前往字源词典安装《说文》全库 →
              </Link>
            )}
          </div>
        ) : (
          lookupSheet.annotation.entry_id && (
            <Link
              to={`/lexicon/${lookupSheet.annotation.entry_id}${
                lookupSheet.annotation.sense_id
                  ? `?sense=${lookupSheet.annotation.sense_id}`
                  : ''
              }`}
              className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--sd-primary)] hover:underline"
            >
              <GitFork className="w-3.5 h-3.5" />
              跳转到「{lookupSheet.annotation.surface}」说文字源图谱
            </Link>
          )
        )}
      </div>
    );
  };

  return (
    <AppShell hideBottomNav wideDesktop>
      {/* Top Reader Header + 3-Mode Switcher + Font Adjuster */}
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm border-b border-[var(--sd-divider)]">
        <div className="px-4 py-2 flex items-center justify-between gap-2">
          <button
            type="button"
            onClick={() => navigate(-1)}
            aria-label="返回"
            className="w-10 h-10 flex items-center justify-center shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="text-center min-w-0 px-1">
            <h1 className="text-base font-bold font-reading truncate">{passage.title}</h1>
            <p className="text-[11px] text-[var(--sd-text-muted)] truncate">
              {passage.dynasty} · {passage.author} ·{' '}
              {getTextbookFullLabel(passage.textbook_volume)}
            </p>
          </div>
          <div className="flex items-center gap-1 shrink-0">
            <button
              type="button"
              onClick={() => setShowFontBar((v) => !v)}
              aria-label="调节正文字号"
              className={`w-10 h-10 flex items-center justify-center ${
                showFontBar ? 'text-[var(--sd-primary)]' : 'text-[var(--sd-text-secondary)]'
              }`}
            >
              <Type className="w-5 h-5" />
            </button>
            <button
              type="button"
              onClick={() => void toggleBookmark('passage', passage.passage_id)}
              aria-label="收藏课文"
              className={`w-10 h-10 flex items-center justify-center ${
                bookmark ? 'text-[var(--sd-accent-seal)]' : 'text-[var(--sd-text-secondary)]'
              }`}
            >
              <Bookmark className="w-5 h-5" fill={bookmark ? 'currentColor' : 'none'} />
            </button>
          </div>
        </div>

        {/* 3-Mode Bar */}
        <div className="px-4 pb-2.5">
          <div
            className="grid grid-cols-3 gap-1 p-1 bg-[var(--sd-surface-variant)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
            role="tablist"
            aria-label="精读模式"
          >
            {(
              [
                { key: 'plain', label: '纯文精读' },
                { key: 'parallel', label: '逐段对译' },
                { key: 'cloze', label: '挖空自测' },
              ] as const
            ).map((m) => {
              const active = readerMode === m.key;
              return (
                <button
                  key={m.key}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  onClick={() => handleModeChange(m.key)}
                  className={`py-1.5 text-xs font-medium border transition-all ${
                    active
                      ? 'bg-[var(--sd-surface-elevated)] border-[var(--sd-border)] text-[var(--sd-primary)] font-bold shadow-xs'
                      : 'border-transparent text-[var(--sd-text-secondary)]'
                  }`}
                  style={{ borderRadius: 'var(--sd-radius-sm)' }}
                >
                  {m.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* Font Size Adjuster */}
        {showFontBar && (
          <div className="px-4 pb-2.5 flex items-center justify-between text-xs">
            <span className="text-[var(--sd-text-secondary)] tabular-nums">
              正文字号：{fontSizePx}px
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => handleAdjustFont(-2)}
                className="px-3 py-1 border border-[var(--sd-border)] bg-[var(--sd-surface)] font-bold rounded"
              >
                A-
              </button>
              <button
                type="button"
                onClick={() => handleAdjustFont(2)}
                className="px-3 py-1 border border-[var(--sd-border)] bg-[var(--sd-surface)] font-bold rounded"
              >
                A+
              </button>
            </div>
          </div>
        )}
      </header>

      <main className="px-4 py-4 pb-44 lg:pb-8">
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
          <div className="lg:col-span-7 space-y-4">
            {passage.background_note && (
          <div
            className="p-3 bg-[var(--sd-surface-variant)]/65 border border-[var(--sd-border)] text-xs leading-relaxed text-[var(--sd-text-secondary)] space-y-1"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <button
              type="button"
              onClick={() => setBackgroundExpanded((v) => !v)}
              className="w-full flex items-center justify-between font-semibold text-[var(--sd-primary)]"
            >
              <span>题解与写作背景</span>
              {backgroundExpanded ? (
                <ChevronUp className="w-4 h-4" />
              ) : (
                <ChevronDown className="w-4 h-4" />
              )}
            </button>
            <p className={backgroundExpanded ? '' : 'line-clamp-2'}>{passage.background_note}</p>
          </div>
        )}

        {ttsNotice && (
          <div className="p-2.5 text-xs bg-[var(--sd-info-bg)] text-[var(--sd-info)] rounded">
            当前设备未安装中文语音包，请结合课下注释注音阅读。
          </div>
        )}

        <div className="flex items-center justify-between gap-2 text-xs text-[var(--sd-text-muted)]">
          <span>
            {isClozeMode
              ? '自测模式：点高亮挖空词核对注释，点任意汉字查全库词典'
              : '轻触文中任意汉字秒查词典，点下划线词看统编版课下注释'}
          </span>
          {isClozeMode && revealedClozeKeys.size > 0 && (
            <button
              type="button"
              onClick={() => setRevealedClozeKeys(new Set())}
              className="text-[var(--sd-primary)] hover:underline shrink-0"
            >
              重新隐藏挖空
            </button>
          )}
        </div>

        <div className="space-y-4">
          {segmentedParagraphs.map(({ para, segments }) => (
            <article
              key={para.para_index}
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
              style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-sm)' }}
            >
              <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)]">
                <span>〔第 {para.para_index + 1} 段〕</span>
                <button
                  type="button"
                  onClick={() => {
                    const r = speakClassicalText({
                      text: para.text,
                      tts_text: para.tts_text ?? para.text,
                      audio_key: para.audio_key ?? `${passage.passage_id}_p${para.para_index}`,
                      rate: settings?.ttsRate ?? 0.88,
                      onFallback: () => setTtsNotice(true),
                    });
                    if (r.mode === 'visual_pinyin_fallback') setTtsNotice(true);
                  }}
                  className="inline-flex items-center gap-1 text-[var(--sd-primary)] font-medium"
                >
                  <Volume2 className="w-3.5 h-3.5" />
                  朗读本段
                </button>
              </div>

              <p
                className="font-reading tracking-wide"
                style={{ fontSize: `${fontSizePx}px`, lineHeight: 1.85 }}
              >
                {segments.map((seg, segIdx) => {
                  const ann = seg.annotation;
                  if (!ann) {
                    // Strip leading closing punctuation already grouped with previous annotation
                    const prevSeg = segIdx > 0 ? segments[segIdx - 1] : undefined;
                    let textToRender = seg.text;
                    if (prevSeg?.annotation) {
                      textToRender = textToRender.replace(/^[，。；：？！、》）”’]+/, '');
                    }
                    if (!textToRender) return null;
                    const chars = Array.from(textToRender);
                    return (
                      <span key={seg.key}>
                        {chars.map((ch, idx) => {
                          if (!HAN_CHAR_REGEX.test(ch)) {
                            return <span key={`${seg.key}_${idx}`}>{ch}</span>;
                          }
                          const isLookedUp =
                            lookupSheet?.annotation === null && lookupSheet?.title === ch;
                          return (
                            <span
                              key={`${seg.key}_${idx}`}
                              role="button"
                              tabIndex={0}
                              onClick={() => void handleLookupChar(ch)}
                              onKeyDown={(e) => {
                                if (e.key === 'Enter' || e.key === ' ') {
                                  e.preventDefault();
                                  void handleLookupChar(ch);
                                }
                              }}
                              className={`inline cursor-pointer transition-colors ${
                                isLookedUp
                                  ? 'bg-[var(--sd-highlight-target-bg)] text-[var(--sd-highlight-target)] font-bold rounded'
                                  : 'text-inherit hover:text-[var(--sd-primary)]'
                              }`}
                            >
                              {ch}
                            </span>
                          );
                        })}
                      </span>
                    );
                  }

                  const active =
                    selectedAnn?.span[0] === ann.span[0] &&
                    selectedAnn?.surface === ann.surface;
                  const isRevealed = revealedClozeKeys.has(seg.key);
                  const maskedText =
                    isClozeMode && !isRevealed
                      ? '＿'.repeat(Math.max(1, Math.min(4, Array.from(seg.text).length)))
                      : seg.text;

                  // Glue trailing closing CJK punctuation onto the annotated span to preserve UAX #14 line-start rules
                  const nextSeg = segIdx + 1 < segments.length ? segments[segIdx + 1] : undefined;
                  const trailingPunctMatch =
                    nextSeg && !nextSeg.annotation
                      ? nextSeg.text.match(/^[，。；：？！、》）”’]+/)
                      : null;
                  const trailingPunct = trailingPunctMatch ? trailingPunctMatch[0] : '';

                  return (
                    <span key={seg.key} className="whitespace-nowrap">
                      <span
                        role="button"
                        tabIndex={0}
                        onClick={() => void handleSelectAnnotation(ann, seg.key)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            void handleSelectAnnotation(ann, seg.key);
                          }
                        }}
                        className={`inline cursor-pointer underline underline-offset-4 px-0.5 rounded transition-colors ${
                          isClozeMode && !isRevealed
                            ? 'decoration-solid decoration-2 decoration-[var(--sd-primary)] text-[var(--sd-primary)] font-bold'
                            : active
                              ? 'decoration-dotted decoration-2 bg-[var(--sd-highlight-target-bg)] text-[var(--sd-highlight-target)] font-semibold'
                              : 'decoration-dotted decoration-2 decoration-[var(--sd-primary)] hover:bg-[var(--sd-primary-container)]/50'
                        }`}
                      >
                        {maskedText}
                      </span>
                      {trailingPunct}
                    </span>
                  );
                })}
              </p>

              {showTranslations && (
                <p
                  className="leading-relaxed text-[var(--sd-text-secondary)] pt-2 border-t border-[var(--sd-divider)]"
                  style={{ fontSize: `${Math.max(13, fontSizePx - 4)}px` }}
                >
                  {para.translation}
                </p>
              )}
            </article>
          ))}
            </div>

            {(prevPassage || nextPassage) && (
              <nav
                aria-label="同册课文切换"
                className="flex items-center justify-between gap-2 pt-2 border-t border-[var(--sd-divider)]"
              >
                {prevPassage ? (
                  <Link
                    to={`/passages/${prevPassage.passage_id}`}
                    onClick={() => setLookupSheet(null)}
                    className="flex-1 min-w-0 p-3 bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-lg hover:border-[var(--sd-primary)] transition-all"
                  >
                    <div className="text-[11px] text-[var(--sd-text-muted)]">← 上一篇</div>
                    <div className="text-sm font-bold font-reading truncate">
                      《{prevPassage.title}》
                    </div>
                  </Link>
                ) : (
                  <div className="flex-1" />
                )}

                {nextPassage ? (
                  <Link
                    to={`/passages/${nextPassage.passage_id}`}
                    onClick={() => setLookupSheet(null)}
                    className="flex-1 min-w-0 p-3 text-right bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-lg hover:border-[var(--sd-primary)] transition-all"
                  >
                    <div className="text-[11px] text-[var(--sd-text-muted)]">下一篇 →</div>
                    <div className="text-sm font-bold font-reading truncate">
                      《{nextPassage.title}》
                    </div>
                  </Link>
                ) : (
                  <div className="flex-1" />
                )}
              </nav>
            )}
          </div>

          {/* Desktop (>= 1024px) Sticky Inspector Panel aligned beside passage */}
          <aside className="hidden lg:block lg:col-span-5 lg:sticky lg:top-32">
            <div
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 max-h-[calc(100dvh-10rem)] overflow-y-auto"
              style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-md)' }}
              aria-label="桌面端字词精解面板"
            >
              {lookupSheet ? (
                renderLookupBody()
              ) : (
                <div className="py-10 text-center space-y-2">
                  <BookOpen className="w-8 h-8 mx-auto text-[var(--sd-text-muted)]" />
                  <div className="text-sm font-semibold text-[var(--sd-text-secondary)]">
                    字词即查 &amp; 统编课注面板
                  </div>
                  <p className="text-xs text-[var(--sd-text-muted)] leading-relaxed">
                    点击左侧正文任意下划线注释或汉字，即可在此对照显示课下注释、《说文》原文与生词收藏。
                  </p>
                </div>
              )}
            </div>
          </aside>
        </div>
      </main>

      {/* Mobile (< 1024px) Bottom Sheet */}
      {lookupSheet && (
        <div
          className="lg:hidden fixed bottom-0 left-0 right-0 z-40 bg-[var(--sd-surface)] border-t-2 border-[var(--sd-primary)] shadow-2xl max-h-[65vh] overflow-y-auto"
          role="dialog"
          aria-label="字词即查释义浮层"
        >
          <div className="max-w-[760px] mx-auto p-4">{renderLookupBody()}</div>
        </div>
      )}
    </AppShell>
  );
}
