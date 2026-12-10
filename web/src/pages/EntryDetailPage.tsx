import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { ArrowLeft, Bookmark, BookOpen, Volume2 } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { RubySentence } from '@/components/RubySentence';
import { SealGlyph } from '@/components/SealGlyph';
import { SenseGraphSvg } from '@/components/SenseGraphSvg';
import { isMastered } from '@/core/fsrs';
import { speakClassicalText } from '@/core/tts';
import { normalizeDisplayCjk } from '@/core/unicode';
import { toggleBookmark } from '@/db/queries';
import { db } from '@/db/schema';

export function EntryDetailPage() {
  const { entryId } = useParams<{ entryId: string }>();
  const [searchParams] = useSearchParams();
  const initialSenseParam = searchParams.get('sense');
  const navigate = useNavigate();

  const entry = useLiveQuery(
    () => (entryId ? db.entries.get(entryId) : undefined),
    [entryId]
  );
  const sentences = useLiveQuery(
    () => (entryId ? db.sentences.where('entry_id').equals(entryId).toArray() : []),
    [entryId]
  );
  const senseStates = useLiveQuery(() => db.sense_states.toArray(), []);
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const bookmark = useLiveQuery(
    () => (entryId ? db.bookmarks.get(['entry', entryId]) : undefined),
    [entryId]
  );

  const [selectedBranchId, setSelectedBranchId] = useState<string | null>(null);
  const [selectedSenseId, setSelectedSenseId] = useState<string | null>(initialSenseParam);
  const [ttsFallback, setTtsFallback] = useState(false);

  useEffect(() => {
    if (!entry) return;
    if (initialSenseParam) {
      const targetSense = entry.senses.find((s) => s.sense_id === initialSenseParam);
      if (targetSense) {
        setSelectedBranchId(targetSense.branch_id);
        setSelectedSenseId(targetSense.sense_id);
        return;
      }
    }
    const firstBranch = entry.etymology_branches[0];
    if (firstBranch) {
      setSelectedBranchId((prev) =>
        prev && entry.etymology_branches.some((b) => b.branch_id === prev) ? prev : firstBranch.branch_id
      );
    }
  }, [entry, initialSenseParam]);

  const activeBranch = useMemo(() => {
    if (!entry) return undefined;
    return (
      entry.etymology_branches.find((b) => b.branch_id === selectedBranchId) ??
      entry.etymology_branches[0]
    );
  }, [entry, selectedBranchId]);

  const branchSenses = useMemo(() => {
    if (!entry || !activeBranch) return [];
    return entry.senses.filter((s) => s.branch_id === activeBranch.branch_id);
  }, [entry, activeBranch]);

  useEffect(() => {
    if (!branchSenses.length) return;
    if (!selectedSenseId || !branchSenses.some((s) => s.sense_id === selectedSenseId)) {
      setSelectedSenseId(branchSenses[0].sense_id);
    }
  }, [branchSenses, selectedSenseId]);

  const masteredSenseIds = useMemo(() => {
    const set = new Set<string>();
    for (const st of senseStates ?? []) {
      if (isMastered(st.state, st.stability)) set.add(st.sense_id);
    }
    return set;
  }, [senseStates]);

  const activeSense = useMemo(
    () => branchSenses.find((s) => s.sense_id === selectedSenseId) ?? branchSenses[0],
    [branchSenses, selectedSenseId]
  );

  const activeSenseSentences = useMemo(() => {
    if (!activeSense || !sentences) return [];
    return sentences.filter((s) => s.sense_id === activeSense.sense_id);
  }, [activeSense, sentences]);

  if (!entry || !activeBranch) {
    return (
      <AppShell hideBottomNav>
        <div className="p-6 text-center text-sm text-[var(--sd-text-muted)]">正在加载词条…</div>
      </AppShell>
    );
  }

  const totalMastered = entry.senses.filter((s) => masteredSenseIds.has(s.sense_id)).length;
  const categoryLabel =
    entry.category === 'shici' ? '实词' : entry.category === 'xuci' ? '虚词' : '复音词';
  const primaryPinyin = Array.from(new Set(branchSenses.map((s) => s.pinyin))).join(' / ');
  const cleanRadical = normalizeDisplayCjk(entry.radical).trim() || '—';
  const cleanIds = normalizeDisplayCjk(entry.ids_decomposition).trim() || '—';
  const cleanShuowenRaw = activeBranch.shuowen_raw
    ? normalizeDisplayCjk(activeBranch.shuowen_raw).trim()
    : '';

  return (
    <AppShell hideBottomNav>
      {/* Top Bar */}
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 py-2.5 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <button
          type="button"
          onClick={() => navigate(-1)}
          aria-label="返回"
          className="w-10 h-10 flex items-center justify-center text-[var(--sd-text-primary)]"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>
        <h1 className="text-base font-bold font-reading text-[var(--sd-primary)]">字源图谱</h1>
        <button
          type="button"
          onClick={() => void toggleBookmark('entry', entry.entry_id)}
          aria-label="收藏词条"
          className={`w-10 h-10 flex items-center justify-center ${
            bookmark ? 'text-[var(--sd-accent-seal)]' : 'text-[var(--sd-text-secondary)]'
          }`}
        >
          <Bookmark className="w-5 h-5" fill={bookmark ? 'currentColor' : 'none'} />
        </button>
      </header>

      <main className="px-4 py-4 space-y-4">
        {/* Hero Card */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 flex items-center gap-4"
          style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-sm)' }}
        >
          <SealGlyph
            sealGlyphKey={activeBranch.seal_glyph_key}
            tradForm={activeBranch.trad_form}
            size="lg"
          />
          <div className="flex-1 min-w-0 space-y-1.5">
            <div className="flex items-baseline gap-2.5 flex-wrap">
              <span className="text-[40px] leading-none font-bold font-reading">
                {entry.char}
              </span>
              {activeBranch.trad_form !== entry.char && (
                <span className="text-base text-[var(--sd-text-secondary)] font-reading">
                  （繁：{activeBranch.trad_form}）
                </span>
              )}
              <span className="text-sm font-semibold">{primaryPinyin}</span>
              <span className="text-xs text-[var(--sd-text-muted)]">· {categoryLabel}</span>
            </div>

            <div className="flex items-center gap-2 flex-wrap">
              <span
                className="px-2 py-0.5 text-xs font-medium bg-[var(--sd-secondary)] text-[var(--sd-on-secondary)]"
                style={{ borderRadius: 'var(--sd-radius-pill)' }}
              >
                已掌握 {totalMastered}/{entry.senses.length} 义项
              </span>
              <span className="text-xs text-[var(--sd-text-muted)]">
                部首：{cleanRadical} · 部件：{cleanIds}
              </span>
            </div>
          </div>
        </section>

        {/* Etymology trad_form Branch Selector (for merged simplified characters like 发 -> 發 / 髮) */}
        {entry.etymology_branches.length > 1 && (
          <section className="space-y-1.5">
            <div className="text-xs text-[var(--sd-text-muted)]">
              简繁合并字 · 请选择正体字源分支：
            </div>
            <div className="flex gap-2">
              {entry.etymology_branches.map((branch) => {
                const active = branch.branch_id === activeBranch.branch_id;
                return (
                  <button
                    key={branch.branch_id}
                    type="button"
                    onClick={() => setSelectedBranchId(branch.branch_id)}
                    className={`min-h-[44px] px-4 py-2 border text-sm font-reading font-semibold transition-all ${
                      active
                        ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)]'
                        : 'bg-[var(--sd-surface)] text-[var(--sd-text-primary)] border-[var(--sd-border)]'
                    }`}
                    style={{ borderRadius: 'var(--sd-radius-md)' }}
                  >
                    正体「{branch.trad_form}」
                  </button>
                );
              })}
            </div>
          </section>
        )}

        {/* 《说文解字》溯源 */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] border-l-4 border-l-[var(--sd-accent-seal)] p-4 space-y-1.5"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--sd-accent-seal)]">
            <BookOpen className="w-4 h-4" />
            <span>《说文解字》溯源 · {activeBranch.trad_form}</span>
          </div>
          {cleanShuowenRaw && (
            <p className="font-reading text-base font-medium text-[var(--sd-text-primary)]">
              “{cleanShuowenRaw}”
            </p>
          )}
          <p className="text-sm text-[var(--sd-text-secondary)] leading-relaxed">
            {activeBranch.shuowen_plain}
          </p>
          <p className="text-xs text-[var(--sd-text-muted)]">{activeBranch.extension_summary}</p>
        </section>

        {/* Interactive 本义 → 引申义 DAG Graph */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 paper-dot-grid space-y-2"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold">义项引申关系图（tier 0 → {Math.max(...activeBranch.sense_graph.nodes.map((n) => n.tier), 0)}）</h2>
            <span className="text-xs text-[var(--sd-text-muted)]">点击节点查看例句</span>
          </div>
          <SenseGraphSvg
            nodes={activeBranch.sense_graph.nodes}
            edges={activeBranch.sense_graph.edges}
            activeSenseId={activeSense?.sense_id}
            masteredSenseIds={masteredSenseIds}
            onSelectSense={(sid) => setSelectedSenseId(sid)}
          />
        </section>

        {/* Sense Tabs + Anchored Examples */}
        <section className="space-y-3">
          <div className="flex flex-wrap gap-2">
            {branchSenses.map((s, idx) => {
              const active = s.sense_id === activeSense?.sense_id;
              const mastered = masteredSenseIds.has(s.sense_id);
              return (
                <button
                  key={s.sense_id}
                  type="button"
                  onClick={() => setSelectedSenseId(s.sense_id)}
                  className={`px-3 py-1.5 text-xs font-medium border flex items-center gap-1.5 transition-all ${
                    active
                      ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)] border-[var(--sd-primary)]'
                      : 'bg-[var(--sd-surface)] text-[var(--sd-text-primary)] border-[var(--sd-border)]'
                  }`}
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <span>
                    {idx + 1}. [{s.pos}] {s.gloss}
                  </span>
                  {mastered && (
                    <span className="w-2 h-2 rounded-full bg-[var(--sd-success)] inline-block" />
                  )}
                </button>
              );
            })}
          </div>

          {activeSense && (
            <div
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
              style={{ borderRadius: 'var(--sd-radius-lg)' }}
            >
              <div className="flex items-center justify-between gap-2 flex-wrap">
                <div className="space-y-0.5">
                  <div className="text-sm font-bold text-[var(--sd-primary)]">
                    [{activeSense.pos}] {activeSense.pinyin} · {activeSense.gloss}
                  </div>
                  {activeSense.textbook_gloss_align && (
                    <div className="text-xs text-[var(--sd-text-muted)]">
                      统编教材注：{activeSense.textbook_gloss_align}
                    </div>
                  )}
                </div>
                <span className="text-xs px-2 py-0.5 bg-[var(--sd-surface-variant)] rounded">
                  {masteredSenseIds.has(activeSense.sense_id) ? '已掌握' : '学习中'}
                </span>
              </div>

              {activeSense.mnemonic_tip && (
                <p className="text-xs text-[var(--sd-text-secondary)] bg-[var(--sd-surface-variant)]/60 p-2.5 rounded">
                  记忆点拨：{activeSense.mnemonic_tip}
                </p>
              )}

              {ttsFallback && (
                <div className="text-xs text-[var(--sd-info)] bg-[var(--sd-info-bg)] px-2.5 py-1.5 rounded">
                  当前设备未安装中文语音包，已展示重点注音。
                </div>
              )}

              <div className="space-y-2.5 pt-1">
                {activeSenseSentences.map((sent) => (
                  <div
                    key={sent.sentence_id}
                    className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)] rounded-lg space-y-1.5"
                  >
                    <p className="text-lg leading-relaxed">
                      <RubySentence
                        text={sent.text}
                        highlightSpan={sent.target_span}
                        contextPinyin={sent.context_pinyin}
                        showPinyin
                      />
                    </p>
                    <p className="text-xs text-[var(--sd-text-secondary)]">{sent.translation}</p>
                    <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)] pt-1">
                      <span>
                        《{sent.source.work}》 · {sent.source.is_textbook ? '课内教材' : '课外拓展'}
                      </span>
                      <button
                        type="button"
                        onClick={() => {
                          const r = speakClassicalText({
                            text: sent.text,
                            tts_text: sent.tts_text,
                            audio_key: sent.audio_key,
                            rate: settings?.ttsRate ?? 0.88,
                            onFallback: () => setTtsFallback(true),
                          });
                          if (r.mode === 'visual_pinyin_fallback') setTtsFallback(true);
                        }}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-[var(--sd-primary-container)] text-[var(--sd-primary)] rounded font-medium"
                      >
                        <Volume2 className="w-3.5 h-3.5" />
                        朗读
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}
        </section>
      </main>
    </AppShell>
  );
}
