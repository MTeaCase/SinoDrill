import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { Search, ChevronRight } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { SealGlyph } from '@/components/SealGlyph';
import { isMastered } from '@/core/fsrs';
import { db } from '@/db/schema';

export function LexiconPage() {
  const [query, setQuery] = useState('');
  const [categoryFilter, setCategoryFilter] = useState<'all' | 'shici' | 'xuci' | 'compound'>('all');

  const entries = useLiveQuery(() => db.entries.toArray(), []);
  const senses = useLiveQuery(() => db.senses.toArray(), []);
  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);

  const senseStatsByEntry = useMemo(() => {
    const stateMap = new Map((senseStates ?? []).map((s) => [s.sense_id, s]));
    const map = new Map<
      string,
      { total: number; mastered: number; pinyins: string[]; glosses: string[] }
    >();

    for (const s of senses ?? []) {
      const cur = map.get(s.entry_id) ?? { total: 0, mastered: 0, pinyins: [], glosses: [] };
      cur.total += 1;
      const st = stateMap.get(s.sense_id);
      if (st && isMastered(st.state, st.stability)) cur.mastered += 1;
      if (!cur.pinyins.includes(s.pinyin)) cur.pinyins.push(s.pinyin);
      if (cur.glosses.length < 3) cur.glosses.push(s.gloss);
      map.set(s.entry_id, cur);
    }
    return map;
  }, [senses, senseStates]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return (entries ?? []).filter((e) => {
      if (categoryFilter !== 'all' && e.category !== categoryFilter) return false;
      if (!q) return true;
      if (e.char.includes(q)) return true;
      if (e.etymology_branches.some((b) => b.trad_form.includes(q))) return true;
      const stats = senseStatsByEntry.get(e.entry_id);
      if (stats?.pinyins.some((p) => p.toLowerCase().includes(q))) return true;
      if (stats?.glosses.some((g) => g.toLowerCase().includes(q))) return true;
      return e.senses.some((s) => s.gloss.toLowerCase().includes(q));
    });
  }, [entries, categoryFilter, query, senseStatsByEntry]);

  return (
    <AppShell>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 pt-4 pb-3 space-y-3 border-b border-[var(--sd-divider)]">
        <div className="flex items-center justify-between">
          <h1 className="text-lg font-bold font-reading">说文小篆 · 字源词典</h1>
          <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
            共 {filtered.length} / {entries?.length ?? 0} 词条
          </span>
        </div>

        <div className="relative">
          <Search className="w-4 h-4 text-[var(--sd-text-muted)] absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="搜索简/繁体字、拼音或释义（如：兵、說、yuè、吝惜）"
            className="w-full min-h-[44px] pl-9 pr-3 text-sm bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-text-primary)] placeholder:text-[var(--sd-text-muted)] focus:outline-none focus:border-[var(--sd-primary)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          />
        </div>

        <div className="flex gap-2">
          {[
            { key: 'all', label: '全部' },
            { key: 'shici', label: '实词' },
            { key: 'xuci', label: '虚词' },
            { key: 'compound', label: '复音词' },
          ].map((tab) => {
            const active = categoryFilter === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => setCategoryFilter(tab.key as typeof categoryFilter)}
                className={`px-3 py-1.5 text-xs font-medium border transition-all ${
                  active
                    ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40'
                    : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                }`}
                style={{ borderRadius: 'var(--sd-radius-pill)' }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>
      </header>

      <main className="px-4 py-3 space-y-2.5">
        {filtered.map((entry) => {
          const primaryBranch = entry.etymology_branches[0];
          const stats = senseStatsByEntry.get(entry.entry_id);
          return (
            <Link
              key={entry.entry_id}
              to={`/lexicon/${entry.entry_id}`}
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-3.5 flex items-center gap-3 hover:border-[var(--sd-primary)] transition-all"
              style={{ borderRadius: 'var(--sd-radius-md)', boxShadow: 'var(--sd-shadow-sm)' }}
            >
              <SealGlyph
                sealGlyphKey={primaryBranch?.seal_glyph_key}
                tradForm={primaryBranch?.trad_form ?? entry.char}
                size="sm"
              />
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="text-xl font-bold font-reading">{entry.char}</span>
                  {entry.etymology_branches.length > 1 && (
                    <span className="text-xs px-1.5 py-0.5 bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)] rounded">
                      繁：{entry.etymology_branches.map((b) => b.trad_form).join(' / ')}
                    </span>
                  )}
                  <span className="text-xs text-[var(--sd-text-secondary)]">
                    {stats?.pinyins.join(' · ')}
                  </span>
                </div>
                <p className="text-xs text-[var(--sd-text-muted)] truncate mt-0.5">
                  {stats?.glosses.join('；')}
                </p>
              </div>
              <div className="text-right shrink-0 flex items-center gap-1.5">
                <span className="text-xs tabular-nums text-[var(--sd-secondary)] font-medium">
                  {stats?.mastered ?? 0}/{stats?.total ?? entry.senses.length}
                </span>
                <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)]" />
              </div>
            </Link>
          );
        })}

        {filtered.length === 0 && (
          <div className="text-center py-12 text-sm text-[var(--sd-text-muted)]">
            未找到匹配的文言词条
          </div>
        )}
      </main>
    </AppShell>
  );
}
