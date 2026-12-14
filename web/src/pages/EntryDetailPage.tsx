import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowLeft,
  Bookmark,
  BookOpen,
  ChevronDown,
  ChevronUp,
  Volume2,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { RubySentence } from '@/components/RubySentence';
import { SealGlyph } from '@/components/SealGlyph';
import { SenseGraphSvg } from '@/components/SenseGraphSvg';
import { isMastered } from '@/core/fsrs';
import { formatTranslationDisplay, getGrammarTagLabel } from '@/core/labels';
import { speakClassicalText } from '@/core/tts';
import { formatIdsStructure, normalizeDisplayCjk } from '@/core/unicode';
import { toggleBookmark } from '@/db/queries';
import { db } from '@/db/schema';

interface ParsedShuowenPlain {
  fanqie: string | null;
  summaryText: string;
  duanNote: string | null;
}

export function parseShuowenPlain(plain: string): ParsedShuowenPlain {
  const clean = plain.trim();
  if (!clean) return { fanqie: null, summaryText: '', duanNote: null };

  const duanMarker = '段注摘要：';
  const duanIdx = clean.indexOf(duanMarker);
  const duanNote =
    duanIdx >= 0 ? clean.slice(duanIdx + duanMarker.length).trim() || null : null;

  const beforeDuan =
    duanIdx >= 0 ? clean.slice(0, duanIdx).trim().replace(/[；｜|]+$/, '') : clean;
  const segments = beforeDuan
    .split(/[；｜|]/)
    .map((s) => s.trim())
    .filter(Boolean);

  let fanqie: string | null = null;
  const remaining: string[] = [];
  for (const seg of segments) {
    if (seg.startsWith('反切：')) {
      fanqie = seg.slice('反切：'.length).trim() || null;
    } else {
      remaining.push(seg);
    }
  }

  return {
    fanqie,
    summaryText: remaining.join(' · '),
    duanNote,
  };
}

export function EntryDetailPage() {
  const { entryId } = useParams<{ entryId: string }>();
  const [searchParams] = useSearchParams();
  const initialSenseParam = searchParams.get('sense');
  const navigate = useNavigate();

  const entryQuery = useLiveQuery(async () => {
    if (!entryId) return { status: 'missing' as const, entry: null };
    const row = await db.entries.get(entryId);
    return row
      ? { status: 'found' as const, entry: row }
      : { status: 'missing' as const, entry: null };
  }, [entryId]);
  const entry = entryQuery?.status === 'found' ? entryQuery.entry : undefined;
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
  const [duanExpanded, setDuanExpanded] = useState(false);
  const [showAllSentences, setShowAllSentences] = useState(false);
  const [ttsFallback, setTtsFallback] = useState(false);
  const [speakingSentenceId, setSpeakingSentenceId] = useState<string | null>(null);

  useEffect(() => {
    setShowAllSentences(false);
    setDuanExpanded(false);
  }, [entryId]);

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
        prev && entry.etymology_branches.some((b) => b.branch_id === prev)
          ? prev
          : firstBranch.branch_id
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

  const parsedPlain = useMemo(
    () => parseShuowenPlain(activeBranch?.shuowen_plain ?? ''),
    [activeBranch?.shuowen_plain]
  );

  if (entryQuery === undefined) {
    return (
      <AppShell hideBottomNav>
        <div className="p-6 text-center text-sm text-[var(--sd-text-muted)]">正在加载词条…</div>
      </AppShell>
    );
  }

  if (entryQuery.status === 'missing' || !entry || !activeBranch) {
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
          <h1 className="text-base font-bold font-reading">字源词典</h1>
        </header>
        <main className="p-6 flex-1 flex items-center justify-center">
          <div className="max-w-sm w-full bg-[var(--sd-surface)] border border-[var(--sd-border)] rounded-xl p-6 text-center space-y-3">
            <BookOpen className="w-9 h-9 mx-auto text-[var(--sd-text-muted)]" />
            <h2 className="text-base font-bold font-reading">未找到该词条或所属词典未安装</h2>
            <p className="text-xs text-[var(--sd-text-muted)] leading-relaxed">
              若该词属于《说文》全库或教材扩展词条，请先在字源词典或词书页安装扩展词典包后再查阅。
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
                to="/lexicon"
                className="px-4 py-2 text-xs font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)] rounded-lg"
              >
                前往字源词典
              </Link>
            </div>
          </div>
        </main>
      </AppShell>
    );
  }

  const totalMastered = entry.senses.filter((s) => masteredSenseIds.has(s.sense_id)).length;
  const isCoreEntry = entry.wordbook_ids.length > 0;
  const categoryLabel =
    entry.category === 'shici' ? '实词' : entry.category === 'xuci' ? '虚词' : '复音词';
  const primaryPinyin = Array.from(
    new Set(branchSenses.map((s) => s.pinyin).filter(Boolean))
  ).join(' / ');
  const cleanRadical = normalizeDisplayCjk(entry.radical).trim() || '—';
  const cleanIds = formatIdsStructure(entry.ids_decomposition).trim() || '—';
  const cleanShuowenRaw = activeBranch.shuowen_raw
    ? normalizeDisplayCjk(activeBranch.shuowen_raw).trim()
    : '';
  const visibleSentences = showAllSentences
    ? activeSenseSentences
    : activeSenseSentences.slice(0, 6);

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
        <h1 className="text-base font-bold font-reading text-[var(--sd-primary)]">
          字源图谱 · 词典全解
        </h1>
        <button
          type="button"
          onClick={() => void toggleBookmark('entry', entry.entry_id)}
          aria-label={bookmark ? '取消收藏词条' : '收藏词条'}
          className={`min-h-[36px] px-2.5 inline-flex items-center gap-1 rounded-lg border text-xs font-semibold transition-all ${
            bookmark
              ? 'bg-[var(--sd-primary-container)] text-[var(--sd-accent-seal)] border-[var(--sd-accent-seal)]/35'
              : 'bg-[var(--sd-surface)] text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
          }`}
        >
          <Bookmark className="w-4 h-4" fill={bookmark ? 'currentColor' : 'none'} />
          <span>{bookmark ? '已收藏' : '收藏'}</span>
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
              <span className="text-sm font-semibold text-[var(--sd-pinyin-text)]">
                {primaryPinyin}
              </span>
              <span className="text-xs text-[var(--sd-text-muted)]">· {categoryLabel}</span>
            </div>

            <div className="flex items-center gap-2 flex-wrap">
              {isCoreEntry ? (
                <span
                  className="px-2 py-0.5 text-xs font-medium bg-[var(--sd-secondary)] text-[var(--sd-on-secondary)] tabular-nums"
                  style={{ borderRadius: 'var(--sd-radius-pill)' }}
                >
                  已掌握 {totalMastered}/{entry.senses.length} 义项
                </span>
              ) : (
                <span
                  className="px-2 py-0.5 text-xs font-medium bg-[var(--sd-primary-container)] text-[var(--sd-primary)]"
                  style={{ borderRadius: 'var(--sd-radius-pill)' }}
                >
                  扩展词典（非考纲刷题词）
                </span>
              )}
              <span className="text-xs text-[var(--sd-text-muted)]">
                部首：{cleanRadical} · {cleanIds}
              </span>
            </div>
          </div>
        </section>

        {/* Etymology trad_form Branch Selector */}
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

        {/* Tier 1: 词性义项速览 */}
        <section
          className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
          aria-label="词性义项速览"
        >
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-bold">词性义项速览</h2>
            <span className="text-[11px] text-[var(--sd-text-muted)]">点击切换例证与注解</span>
          </div>

          <div className="flex flex-wrap gap-2">
            {branchSenses.map((s, idx) => {
              const active = s.sense_id === activeSense?.sense_id;
              const mastered = masteredSenseIds.has(s.sense_id);
              return (
                <button
                  key={s.sense_id}
                  type="button"
                  onClick={() => {
                    setSelectedSenseId(s.sense_id);
                    setShowAllSentences(false);
                  }}
                  className={`px-3 py-1.5 text-xs font-medium border flex items-center gap-1.5 transition-all ${
                    active
                      ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)] font-semibold'
                      : 'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-secondary)] border-[var(--sd-border)]'
                  }`}
                  style={{ borderRadius: 'var(--sd-radius-pill)' }}
                >
                  <span>
                    {idx + 1}. {s.pos} · {s.gloss}
                  </span>
                  {mastered && (
                    <span className="w-2 h-2 rounded-full bg-[var(--sd-success)] inline-block" />
                  )}
                </button>
              );
            })}
          </div>

          {activeSense && (
            <div className="pt-2.5 border-t border-[var(--sd-divider)] space-y-2">
              <div className="flex items-center gap-1.5 flex-wrap">
                <span className="text-xs px-2 py-0.5 rounded bg-[var(--sd-secondary-container)] text-[var(--sd-on-secondary-container)] font-semibold">
                  {activeSense.pinyin} · {activeSense.pos}
                </span>
                {activeSense.grammar_tags.map((tag) => (
                  <span
                    key={tag}
                    className="text-[11px] px-2 py-0.5 rounded bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)]"
                  >
                    {getGrammarTagLabel(tag)}
                  </span>
                ))}
                {isCoreEntry && (
                  <span className="text-[11px] px-2 py-0.5 rounded bg-[var(--sd-surface-variant)] text-[var(--sd-text-muted)] ml-auto">
                    {masteredSenseIds.has(activeSense.sense_id) ? '已掌握' : '学习中'}
                  </span>
                )}
              </div>

              <div className="text-base font-bold font-reading text-[var(--sd-text-primary)]">
                {activeSense.gloss}
              </div>

              {activeSense.textbook_gloss_align && (
                <div className="text-xs text-[var(--sd-info)] bg-[var(--sd-info-bg)] px-2.5 py-1.5 rounded">
                  教材原注：{activeSense.textbook_gloss_align}
                </div>
              )}

              {activeSense.mnemonic_tip && (
                <p className="text-xs text-[var(--sd-text-secondary)] bg-[var(--sd-surface-variant)]/60 p-2.5 rounded">
                  记忆与出处：{activeSense.mnemonic_tip}
                </p>
              )}
            </div>
          )}
        </section>

        {/* Tier 2: 教材与课外例证 */}
        {activeSense && (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            aria-label="教材与课外例证"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold">教材与课外例证</h2>
              <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                {activeSenseSentences.length} 条例句
              </span>
            </div>

            {ttsFallback && (
              <div className="text-xs text-[var(--sd-info)] bg-[var(--sd-info-bg)] px-2.5 py-1.5 rounded">
                当前设备未安装中文语音包，已展示重点注音。
              </div>
            )}

            {activeSenseSentences.length === 0 ? (
              <p className="text-xs text-[var(--sd-text-muted)]">
                该义项暂未收录独立例句，可参考上方词性释义或下方《说文解字》原注。
              </p>
            ) : (
              <div className="space-y-2.5">
                {visibleSentences.map((sent) => (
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
                    {sent.translation && (() => {
                      const tr = formatTranslationDisplay(sent.translation);
                      return (
                        <p className="text-xs text-[var(--sd-text-secondary)]">
                          <span className="font-semibold text-[var(--sd-text-primary)]">
                            {tr.label}：
                          </span>
                          {tr.displayText}
                        </p>
                      );
                    })()}
                    <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)] pt-1">
                      <span>
                        《{sent.source.work}》 ·{' '}
                        {sent.source.is_textbook ? '统编教材' : '课外拓展'}
                      </span>
                      <button
                        type="button"
                        onClick={() => {
                          const r = speakClassicalText({
                            text: sent.text,
                            tts_text: sent.tts_text,
                            audio_key: sent.audio_key,
                            rate: settings?.ttsRate ?? 0.88,
                            onStart: () => setSpeakingSentenceId(sent.sentence_id),
                            onEnd: () =>
                              setSpeakingSentenceId((cur) => (cur === sent.sentence_id ? null : cur)),
                            onFallback: () => setTtsFallback(true),
                          });
                          if (r.mode === 'visual_pinyin_fallback') setTtsFallback(true);
                        }}
                        className={`inline-flex items-center gap-1 px-2.5 py-1 rounded font-medium transition-all ${
                          speakingSentenceId === sent.sentence_id
                            ? 'bg-[var(--sd-primary)] text-[var(--sd-on-primary)]'
                            : 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)]'
                        }`}
                      >
                        <Volume2 className={`w-3.5 h-3.5 ${speakingSentenceId === sent.sentence_id ? 'animate-pulse' : ''}`} />
                        {speakingSentenceId === sent.sentence_id ? '朗读中…' : '朗读'}
                      </button>
                    </div>
                  </div>
                ))}

                {activeSenseSentences.length > 6 && (
                  <button
                    type="button"
                    onClick={() => setShowAllSentences((v) => !v)}
                    className="w-full py-2 text-xs font-medium text-[var(--sd-primary)] border border-[var(--sd-border)] rounded hover:border-[var(--sd-primary)]"
                  >
                    {showAllSentences
                      ? '收起部分例证'
                      : `展开全部 ${activeSenseSentences.length} 条例证`}
                  </button>
                )}
              </div>
            )}
          </section>
        )}

        {/* Tier 3: 《说文解字》原文与段注（可折叠） */}
        {(cleanShuowenRaw || activeBranch.shuowen_plain) && (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] border-l-4 border-l-[var(--sd-accent-seal)] p-4 space-y-2.5"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            aria-label="说文原文与段注"
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-1.5 text-xs font-bold text-[var(--sd-accent-seal)]">
                <BookOpen className="w-4 h-4" />
                <span>《说文解字》溯源 · {activeBranch.trad_form}</span>
              </div>
              {parsedPlain.fanqie && (
                <span className="text-[11px] px-2 py-0.5 rounded bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)]">
                  反切：{parsedPlain.fanqie}
                </span>
              )}
            </div>

            {cleanShuowenRaw && (
              <p className="font-reading text-base font-medium leading-relaxed text-[var(--sd-text-primary)]">
                {cleanShuowenRaw.endsWith('”') || cleanShuowenRaw.endsWith('」')
                  ? cleanShuowenRaw
                  : `“${cleanShuowenRaw}”`}
              </p>
            )}

            {parsedPlain.summaryText && (
              <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
                {normalizeDisplayCjk(parsedPlain.summaryText)}
              </p>
            )}

            {parsedPlain.duanNote && (
              <div className="bg-[var(--sd-surface-variant)]/75 rounded-lg p-2.5 space-y-1">
                <button
                  type="button"
                  onClick={() => setDuanExpanded((v) => !v)}
                  aria-expanded={duanExpanded}
                  className="w-full flex items-center justify-between text-xs font-semibold text-[var(--sd-primary)]"
                >
                  <span>段玉裁《说文解字注》摘要</span>
                  {duanExpanded ? (
                    <ChevronUp className="w-4 h-4" />
                  ) : (
                    <ChevronDown className="w-4 h-4" />
                  )}
                </button>
                <p
                  className={`text-xs text-[var(--sd-text-secondary)] leading-relaxed ${
                    duanExpanded ? '' : 'line-clamp-2'
                  }`}
                >
                  {normalizeDisplayCjk(parsedPlain.duanNote)}
                </p>
              </div>
            )}

            {activeBranch.extension_summary && (
              <p
                className={`text-xs text-[var(--sd-text-muted)] leading-relaxed ${
                  duanExpanded ? '' : 'line-clamp-2'
                }`}
              >
                {normalizeDisplayCjk(activeBranch.extension_summary)}
              </p>
            )}
          </section>
        )}

        {/* Tier 4: Interactive 本义 → 引申义 DAG Graph */}
        {activeBranch.sense_graph.nodes.length > 0 && (
          <section
            className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 paper-dot-grid space-y-2"
            style={{ borderRadius: 'var(--sd-radius-lg)' }}
            aria-label="语义演化图谱"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold">本义 → 引申义演进图谱</h2>
              <span className="text-xs text-[var(--sd-text-muted)]">点击节点联动上方义项</span>
            </div>
            <SenseGraphSvg
              nodes={activeBranch.sense_graph.nodes}
              edges={activeBranch.sense_graph.edges}
              activeSenseId={activeSense?.sense_id}
              masteredSenseIds={masteredSenseIds}
              onSelectSense={(sid) => setSelectedSenseId(sid)}
            />
          </section>
        )}
      </main>
    </AppShell>
  );
}
