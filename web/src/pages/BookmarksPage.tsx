import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowLeft,
  Bookmark,
  BookOpen,
  Layers,
  Play,
  RotateCw,
  Trash2,
  X,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { formatBookmarkDisplay } from '@/core/bookmarkDisplay';
import { getBookmarkStratification } from '@/db/queries';
import { db } from '@/db/schema';
import type { BookmarkRecord } from '@/types/contracts';

type BookmarkFilter = 'all' | 'vocab' | 'passage' | 'drill';

interface FlashcardItem {
  key: string;
  charTitle: string;
  pinyin: string;
  glossSummary: string;
  detailText: string;
  href?: string;
  isReferenceOnly: boolean;
}

export function BookmarksPage() {
  const navigate = useNavigate();
  const [filter, setFilter] = useState<BookmarkFilter>('all');
  const [flashcardIdx, setFlashcardIdx] = useState<number | null>(null);
  const [flashcardFlipped, setFlashcardFlipped] = useState(false);

  useEffect(() => {
    if (flashcardIdx === null) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setFlashcardIdx(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [flashcardIdx]);

  const bookmarks = useLiveQuery(() => db.bookmarks.orderBy('created_at').reverse().toArray(), []);
  const entries = useLiveQuery(() => db.entries.toArray(), []);
  const senses = useLiveQuery(() => db.senses.toArray(), []);
  const passages = useLiveQuery(() => db.passages.toArray(), []);
  const grammarDrills = useLiveQuery(() => db.grammar_drills.toArray(), []);
  const punctDrills = useLiveQuery(() => db.punctuation_drills.toArray(), []);
  const dictDrills = useLiveQuery(() => db.dictation_drills.toArray(), []);
  const transDrills = useLiveQuery(() => db.translation_drills.toArray(), []);
  const cultDrills = useLiveQuery(() => db.culture_drills.toArray(), []);
  const stratification = useLiveQuery(() => getBookmarkStratification(), [bookmarks?.length]);

  const isHydrating =
    bookmarks === undefined ||
    entries === undefined ||
    senses === undefined ||
    passages === undefined ||
    grammarDrills === undefined ||
    punctDrills === undefined ||
    dictDrills === undefined ||
    transDrills === undefined ||
    cultDrills === undefined;

  const maps = useMemo(
    () => ({
      entryMap: new Map((entries ?? []).map((e) => [e.entry_id, e])),
      senseMap: new Map((senses ?? []).map((s) => [s.sense_id, s])),
      passageMap: new Map((passages ?? []).map((p) => [p.passage_id, p])),
      grammarMap: new Map((grammarDrills ?? []).map((d) => [d.drill_id, d])),
      punctMap: new Map((punctDrills ?? []).map((d) => [d.drill_id, d])),
      dictMap: new Map((dictDrills ?? []).map((d) => [d.drill_id, d])),
      transMap: new Map((transDrills ?? []).map((d) => [d.drill_id, d])),
      cultMap: new Map((cultDrills ?? []).map((d) => [d.drill_id, d])),
    }),
    [entries, senses, passages, grammarDrills, punctDrills, dictDrills, transDrills, cultDrills]
  );

  const referenceOnlySet = useMemo(
    () => new Set(stratification?.referenceOnlyKeys ?? []),
    [stratification?.referenceOnlyKeys]
  );

  const enriched = useMemo(() => {
    return (bookmarks ?? [])
      .filter((bm) => {
        if (filter === 'all') return true;
        if (filter === 'vocab') return bm.target_type === 'entry' || bm.target_type === 'sense';
        if (filter === 'passage') return bm.target_type === 'passage';
        return bm.target_type === 'drill';
      })
      .map((bm) => {
        const display = formatBookmarkDisplay(bm, maps);
        const isReferenceOnly = referenceOnlySet.has(`${bm.target_type}:${bm.target_id}`);
        return { ...display, isReferenceOnly };
      });
  }, [bookmarks, filter, maps, referenceOnlySet]);

  const flashcardDeck = useMemo<FlashcardItem[]>(() => {
    const cards: FlashcardItem[] = [];
    for (const bm of bookmarks ?? []) {
      if (bm.target_type !== 'entry' && bm.target_type !== 'sense') continue;
      const isReferenceOnly = referenceOnlySet.has(`${bm.target_type}:${bm.target_id}`);
      if (bm.target_type === 'entry') {
        const e = maps.entryMap.get(bm.target_id);
        if (!e) continue;
        cards.push({
          key: `entry:${bm.target_id}`,
          charTitle: e.char,
          pinyin: Array.from(new Set(e.senses.map((s) => s.pinyin).filter(Boolean))).join(' / '),
          glossSummary: e.senses
            .slice(0, 4)
            .map((s, idx) => `${idx + 1}. [${s.pos}] ${s.gloss}`)
            .join('\n'),
          detailText: e.etymology_branches[0]?.shuowen_raw
            ? `《说文》：${e.etymology_branches[0].shuowen_raw}`
            : e.etymology_branches[0]?.shuowen_plain ?? '',
          href: `/lexicon/${e.entry_id}`,
          isReferenceOnly,
        });
      } else {
        const s = maps.senseMap.get(bm.target_id);
        const e = s ? maps.entryMap.get(s.entry_id) : undefined;
        if (!s || !e) continue;
        cards.push({
          key: `sense:${bm.target_id}`,
          charTitle: e.char,
          pinyin: s.pinyin,
          glossSummary: `[${s.pos}] ${s.gloss}`,
          detailText: s.mnemonic_tip || e.etymology_branches[0]?.shuowen_raw || '',
          href: `/lexicon/${e.entry_id}?sense=${s.sense_id}`,
          isReferenceOnly,
        });
      }
    }
    return cards;
  }, [bookmarks, maps, referenceOnlySet]);

  const handleDelete = async (bm: BookmarkRecord) => {
    await db.bookmarks.delete([bm.target_type, bm.target_id]);
  };

  const playableVocabCount = stratification?.playableCount ?? 0;
  const referenceOnlyCount = stratification?.referenceOnlyCount ?? 0;
  const ctaReviewableCount = playableVocabCount + (stratification?.drillPlayableCount ?? 0);

  return (
    <AppShell>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 pt-4 pb-3 space-y-2.5 border-b border-[var(--sd-divider)]">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => navigate(-1)}
              aria-label="返回"
              className="w-9 h-9 flex items-center justify-center rounded-lg border border-[var(--sd-border)] bg-[var(--sd-surface)]"
            >
              <ArrowLeft className="w-4 h-4" />
            </button>
            <h1 className="text-lg font-bold font-reading">生词收藏夹</h1>
          </div>
          <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
            共 {bookmarks?.length ?? 0} 条
          </span>
        </div>

        <div className="flex items-center justify-between gap-2 flex-wrap">
          <div className="flex gap-1.5 flex-wrap">
            {(
              [
                { key: 'all', label: '全部' },
                { key: 'vocab', label: '生词字义' },
                { key: 'passage', label: '课文篇目' },
                { key: 'drill', label: '专项题' },
              ] as const
            ).map((tab) => (
              <button
                key={tab.key}
                type="button"
                onClick={() => setFilter(tab.key)}
                className={`px-3 py-1 text-xs rounded-full border ${
                  filter === tab.key
                    ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40 font-semibold'
                    : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                }`}
              >
                {tab.label}
              </button>
            ))}
          </div>

          <div className="flex items-center gap-2 flex-wrap">
            {flashcardDeck.length > 0 && (
              <button
                type="button"
                onClick={() => {
                  setFlashcardIdx(0);
                  setFlashcardFlipped(false);
                }}
                className="px-3 py-1.5 border border-[var(--sd-border)] bg-[var(--sd-surface)] text-xs font-semibold rounded-lg inline-flex items-center gap-1 hover:border-[var(--sd-primary)]"
              >
                <Layers className="w-3.5 h-3.5 text-[var(--sd-secondary)]" />
                字卡翻转自测（{flashcardDeck.length}）
              </button>
            )}
            <button
              type="button"
              disabled={ctaReviewableCount === 0}
              onClick={() => navigate('/study?mode=bookmarks')}
              className="px-3.5 py-1.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold rounded-lg inline-flex items-center gap-1 disabled:opacity-45"
            >
              <Play className="w-3.5 h-3.5" />
              一键专项重练（{ctaReviewableCount}）
            </button>
          </div>
        </div>

        {(playableVocabCount > 0 || referenceOnlyCount > 0) && (
          <div className="text-[11px] text-[var(--sd-text-muted)] flex flex-wrap items-center gap-2 pt-0.5">
            <span>
              考纲可入刷题队列：<strong className="text-[var(--sd-primary)] tabular-nums">{playableVocabCount}</strong> 个生词
            </span>
            <span>·</span>
            <span>
              仅查阅 / 无例句：<strong className="tabular-nums">{referenceOnlyCount}</strong> 个（不入刷题队列，支持字卡翻转自测）
            </span>
          </div>
        )}
      </header>

      <main className="px-4 py-4 space-y-2.5">
        {isHydrating ? (
          <div className="space-y-2.5 animate-pulse">
            <div className="h-20 bg-[var(--sd-surface-variant)] rounded-xl" />
            <div className="h-20 bg-[var(--sd-surface-variant)] rounded-xl" />
            <div className="h-20 bg-[var(--sd-surface-variant)] rounded-xl" />
          </div>
        ) : enriched.length > 0 ? (
          enriched.map(({ bm, title, subtitle, badge, href, isReferenceOnly }) => (
            <div
              key={`${bm.target_type}:${bm.target_id}`}
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-start justify-between gap-3 rounded-xl"
            >
              <div className="min-w-0 space-y-1">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded">
                    {badge}
                  </span>
                  {isReferenceOnly && (
                    <span className="px-1.5 py-0.5 text-[10px] font-medium bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] border border-[var(--sd-border)] rounded">
                      仅查阅 · 不入刷题队列
                    </span>
                  )}
                  {bm.note && (
                    <span className="px-1.5 py-0.5 text-[10px] bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] rounded">
                      来自 {bm.note}
                    </span>
                  )}
                  <span className="text-[11px] text-[var(--sd-text-muted)]">
                    {new Date(bm.created_at).toLocaleDateString('zh-CN')}
                  </span>
                </div>
                <div className="text-sm font-bold font-reading text-[var(--sd-text-primary)] truncate">
                  {title}
                </div>
                {subtitle && (
                  <div className="text-xs text-[var(--sd-text-secondary)] line-clamp-2">
                    {subtitle}
                  </div>
                )}
              </div>

              <div className="flex items-center gap-1.5 shrink-0">
                {href && (
                  <Link
                    to={href}
                    className="px-2.5 py-1.5 text-xs font-semibold border border-[var(--sd-border)] bg-[var(--sd-surface-variant)] text-[var(--sd-primary)] rounded-lg inline-flex items-center gap-1"
                  >
                    <BookOpen className="w-3.5 h-3.5" />
                    查看
                  </Link>
                )}
                <button
                  type="button"
                  onClick={() => void handleDelete(bm)}
                  aria-label={`取消收藏 ${title}`}
                  className="p-2 text-[var(--sd-text-muted)] hover:text-[var(--sd-error)] rounded-lg"
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            </div>
          ))
        ) : (
          <div className="bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-xl p-8 text-center space-y-2">
            <Bookmark className="w-8 h-8 text-[var(--sd-text-muted)] mx-auto" />
            <p className="text-sm font-medium text-[var(--sd-text-secondary)]">
              {(bookmarks?.length ?? 0) > 0 && filter !== 'all'
                ? '当前分类下暂无收藏记录'
                : '生词收藏夹暂时为空'}
            </p>
            <p className="text-xs text-[var(--sd-text-muted)]">
              {(bookmarks?.length ?? 0) > 0 && filter !== 'all'
                ? '可切换至「全部」查看其他已收藏的字词、课文或专项题。'
                : '在课文精读页点按任意注释或汉字，即可一键加入「生词收藏夹」。'}
            </p>
          </div>
        )}
      </main>

      {/* Lightweight Flashcard Flip Self-Check Modal for all & reference-only vocab */}
      {flashcardIdx !== null && flashcardDeck[flashcardIdx] && (
        <div
          className="fixed inset-0 z-50 bg-[var(--sd-scrim)] flex items-center justify-center p-4"
          onClick={() => setFlashcardIdx(null)}
        >
          {(() => {
            const card = flashcardDeck[flashcardIdx];
            return (
              <div
                className="bg-[var(--sd-surface)] border border-[var(--sd-border)] max-w-md w-full p-5 space-y-4"
                style={{ borderRadius: 'var(--sd-radius-lg)' }}
                role="dialog"
                aria-modal="true"
                aria-label="收藏生词字卡自测"
                onClick={(e) => e.stopPropagation()}
              >
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <span className="text-xs font-bold text-[var(--sd-primary)] tabular-nums">
                      字卡 {flashcardIdx + 1} / {flashcardDeck.length}
                    </span>
                    {card.isReferenceOnly && (
                      <span className="px-1.5 py-0.5 text-[10px] bg-[var(--sd-surface-variant)] text-[var(--sd-text-muted)] rounded">
                        仅查阅扩展词
                      </span>
                    )}
                  </div>
                  <button
                    type="button"
                    onClick={() => setFlashcardIdx(null)}
                    aria-label="关闭字卡自测"
                    className="p-1 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)]"
                  >
                    <X className="w-4 h-4" />
                  </button>
                </div>

                <button
                  type="button"
                  onClick={() => setFlashcardFlipped((v) => !v)}
                  className="w-full min-h-[200px] p-5 bg-[var(--sd-surface-variant)]/55 border border-[var(--sd-border)] rounded-xl flex flex-col items-center justify-center text-center space-y-2 hover:border-[var(--sd-primary)] transition-all"
                >
                  <div className="text-4xl font-bold font-reading text-[var(--sd-text-primary)]">
                    {card.charTitle}
                  </div>
                  {card.pinyin && (
                    <div className="text-xs font-medium text-[var(--sd-pinyin-text)]">
                      {card.pinyin}
                    </div>
                  )}

                  {!flashcardFlipped ? (
                    <div className="pt-3 text-xs text-[var(--sd-primary)] inline-flex items-center gap-1">
                      <RotateCw className="w-3.5 h-3.5" />
                      点击翻面查看释义与出处
                    </div>
                  ) : (
                    <div className="pt-3 border-t border-[var(--sd-divider)] w-full text-left space-y-1.5">
                      <div className="text-xs text-[var(--sd-text-primary)] whitespace-pre-line leading-relaxed">
                        {card.glossSummary}
                      </div>
                      {card.detailText && (
                        <div className="text-[11px] text-[var(--sd-text-muted)] leading-relaxed">
                          {card.detailText}
                        </div>
                      )}
                    </div>
                  )}
                </button>

                <div className="flex items-center justify-between gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      setFlashcardIdx((i) =>
                        i === null ? 0 : (i - 1 + flashcardDeck.length) % flashcardDeck.length
                      );
                      setFlashcardFlipped(false);
                    }}
                    className="px-3.5 py-2 text-xs border border-[var(--sd-border)] rounded-lg"
                  >
                    上一张
                  </button>
                  {card.href && (
                    <Link
                      to={card.href}
                      onClick={() => setFlashcardIdx(null)}
                      className="text-xs font-semibold text-[var(--sd-primary)] hover:underline"
                    >
                      查看完整字源 →
                    </Link>
                  )}
                  <button
                    type="button"
                    onClick={() => {
                      setFlashcardIdx((i) =>
                        i === null ? 0 : (i + 1) % flashcardDeck.length
                      );
                      setFlashcardFlipped(false);
                    }}
                    className="px-3.5 py-2 text-xs font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)] rounded-lg"
                  >
                    下一张
                  </button>
                </div>
              </div>
            );
          })()}
        </div>
      )}
    </AppShell>
  );
}
