import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowLeft,
  Bookmark,
  BookOpen,
  Play,
  Trash2,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { loadBookmarkReviewQueue } from '@/db/queries';
import { db } from '@/db/schema';
import type { BookmarkRecord } from '@/types/contracts';

type BookmarkFilter = 'all' | 'vocab' | 'passage' | 'drill';

export function BookmarksPage() {
  const navigate = useNavigate();
  const [filter, setFilter] = useState<BookmarkFilter>('all');

  const bookmarks = useLiveQuery(() => db.bookmarks.orderBy('created_at').reverse().toArray(), []);
  const entries = useLiveQuery(() => db.entries.toArray(), []);
  const senses = useLiveQuery(() => db.senses.toArray(), []);
  const passages = useLiveQuery(() => db.passages.toArray(), []);
  const grammarDrills = useLiveQuery(() => db.grammar_drills.toArray(), []);
  const punctDrills = useLiveQuery(() => db.punctuation_drills.toArray(), []);
  const dictDrills = useLiveQuery(() => db.dictation_drills.toArray(), []);
  const reviewableQueue = useLiveQuery(() => loadBookmarkReviewQueue(), [bookmarks?.length]);

  const entryMap = useMemo(() => new Map((entries ?? []).map((e) => [e.entry_id, e])), [entries]);
  const senseMap = useMemo(() => new Map((senses ?? []).map((s) => [s.sense_id, s])), [senses]);
  const passageMap = useMemo(
    () => new Map((passages ?? []).map((p) => [p.passage_id, p])),
    [passages]
  );
  const grammarMap = useMemo(
    () => new Map((grammarDrills ?? []).map((d) => [d.drill_id, d])),
    [grammarDrills]
  );
  const punctMap = useMemo(
    () => new Map((punctDrills ?? []).map((d) => [d.drill_id, d])),
    [punctDrills]
  );
  const dictMap = useMemo(
    () => new Map((dictDrills ?? []).map((d) => [d.drill_id, d])),
    [dictDrills]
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
        let title = bm.target_id;
        let subtitle = '';
        let badge = '收藏';
        let href: string | undefined;

        if (bm.target_type === 'entry') {
          const e = entryMap.get(bm.target_id);
          badge = '字词';
          title = e ? `「${e.char}」` : bm.target_id;
          subtitle = e
            ? e.senses
                .slice(0, 2)
                .map((s) => `[${s.pos}] ${s.gloss}`)
                .join('；')
            : '离线词条未加载';
          href = `/lexicon/${bm.target_id}`;
        } else if (bm.target_type === 'sense') {
          const s = senseMap.get(bm.target_id);
          const e = s ? entryMap.get(s.entry_id) : undefined;
          badge = '义项';
          title = e && s ? `「${e.char}」· [${s.pos}] ${s.gloss}` : bm.target_id;
          subtitle = s ? `${s.pinyin}${s.mnemonic_tip ? ` · ${s.mnemonic_tip}` : ''}` : '';
          href = e ? `/lexicon/${e.entry_id}?sense=${bm.target_id}` : undefined;
        } else if (bm.target_type === 'passage') {
          const p = passageMap.get(bm.target_id);
          badge = '课文';
          title = p ? `《${p.title}》` : bm.target_id;
          subtitle = p ? `${p.dynasty} · ${p.author}` : '';
          href = `/passages/${bm.target_id}`;
        } else if (bm.target_type === 'drill') {
          if (bm.target_id.startsWith('d_punct_')) {
            const d = punctMap.get(bm.target_id);
            badge = '断句';
            title = d ? d.punctuated_text : bm.target_id;
            subtitle = d ? `《${d.source.work}》` : '';
          } else if (bm.target_id.startsWith('d_dict_')) {
            const d = dictMap.get(bm.target_id);
            badge = '默写';
            title = d ? d.quote_text : bm.target_id;
            subtitle = d ? `《${d.source.work}》` : '';
          } else {
            const d = grammarMap.get(bm.target_id);
            badge = '语法';
            title = d ? d.prompt_sentence : bm.target_id;
            subtitle = d ? `《${d.source_work}》 · ${d.question}` : '';
            if (d?.entry_id) href = `/lexicon/${d.entry_id}`;
          }
        }

        return { bm, title, subtitle, badge, href };
      });
  }, [bookmarks, filter, entryMap, senseMap, passageMap, punctMap, dictMap, grammarMap]);

  const handleDelete = async (bm: BookmarkRecord) => {
    await db.bookmarks.delete([bm.target_type, bm.target_id]);
  };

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

          <button
            type="button"
            disabled={!reviewableQueue || reviewableQueue.length === 0}
            onClick={() => navigate('/study?mode=bookmarks')}
            className="px-3.5 py-1.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-xs font-semibold rounded-lg inline-flex items-center gap-1 disabled:opacity-45"
          >
            <Play className="w-3.5 h-3.5" />
            一键专项复习（{reviewableQueue?.length ?? 0}）
          </button>
        </div>
      </header>

      <main className="px-4 py-4 space-y-2.5">
        {enriched.length > 0 ? (
          enriched.map(({ bm, title, subtitle, badge, href }) => (
            <div
              key={`${bm.target_type}:${bm.target_id}`}
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-start justify-between gap-3 rounded-xl"
            >
              <div className="min-w-0 space-y-1">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded">
                    {badge}
                  </span>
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
              生词收藏夹暂时为空
            </p>
            <p className="text-xs text-[var(--sd-text-muted)]">
              在课文精读页点按任意注释或汉字，即可一键加入「生词收藏夹」。
            </p>
          </div>
        )}
      </main>
    </AppShell>
  );
}
