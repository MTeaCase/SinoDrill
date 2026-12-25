import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import {
  ArrowRight,
  Bookmark,
  Check,
  ChevronLeft,
  ChevronRight,
  Download,
  Volume2,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { SealGlyph } from '@/components/SealGlyph';
import {
  CULTURE_CATEGORIES_ORDER,
  formatTranslationDisplay,
  getCultureCategoryLabel,
} from '@/core/labels';
import { speakClassicalText } from '@/core/tts';
import { formatIdsStructure } from '@/core/unicode';
import { db } from '@/db/schema';
import {
  commitStudyLearnAction,
  loadLearnCultureCards,
  loadLearnWordCards,
  toggleBookmark,
  type LearnWordCard,
} from '@/db/queries';
import { EXTRA_EXAM_V2_PACK_ID } from '@/packs/packManager';
import { usePackBootstrap } from '@/packs/PackBootstrapContext';
import { PassagesPage } from './PassagesPage';
import type { CultureCategory, CultureDrill } from '@/types/contracts';

type LearnSubTab = 'words' | 'culture' | 'passages';

export function LearnPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const tabParam = searchParams.get('tab');
  const activeTab: LearnSubTab =
    tabParam === 'culture' || tabParam === 'passages' ? tabParam : 'words';

  const switchTab = (tab: LearnSubTab) => {
    const next = new URLSearchParams(searchParams);
    next.set('tab', tab);
    setSearchParams(next, { replace: true });
  };

  if (activeTab === 'passages') {
    return (
      <div>
        <AppShell wideDesktop>
          <div className="px-4 sm:px-6 pt-5">
            <LearnHeaderTabs activeTab={activeTab} onSwitch={switchTab} />
          </div>
          <div className="-mt-4">
            <PassagesPage embedded />
          </div>
        </AppShell>
      </div>
    );
  }

  return (
    <AppShell wideDesktop>
      <div className="px-4 sm:px-6 pt-5 pb-8 space-y-5">
        <LearnHeaderTabs activeTab={activeTab} onSwitch={switchTab} />
        {activeTab === 'words' ? <WordLearnPanel /> : <CultureLearnPanel />}
      </div>
    </AppShell>
  );
}

function LearnHeaderTabs({
  activeTab,
  onSwitch,
}: {
  activeTab: LearnSubTab;
  onSwitch: (tab: LearnSubTab) => void;
}) {
  return (
    <div className="space-y-4">
      <header>
        <h1 className="text-xl sm:text-2xl font-bold font-reading tracking-tight">学习</h1>
        <p className="text-xs text-[var(--sd-text-muted)] mt-0.5">
          先看懂再练习，每天学会的卡片次日自动加入复习
        </p>
      </header>
      <div
        className="grid grid-cols-3 p-1 bg-[var(--sd-surface-variant)] border border-[var(--sd-divider)]"
        style={{ borderRadius: 'var(--sd-radius-md)' }}
        role="tablist"
        aria-label="学习板块切换"
      >
        {(
          [
            { id: 'words', label: '文言字词' },
            { id: 'culture', label: '文化常识' },
            { id: 'passages', label: '课文精读' },
          ] as const
        ).map((tab) => {
          const active = activeTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => onSwitch(tab.id)}
              className={`py-2 text-xs sm:text-sm transition-all ${
                active
                  ? 'bg-[var(--sd-surface-elevated)] border border-[var(--sd-border)] text-[var(--sd-text-primary)] font-semibold'
                  : 'border border-transparent text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)]'
              }`}
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              {tab.label}
            </button>
          );
        })}
      </div>
    </div>
  );
}

function WordLearnPanel() {
  const navigate = useNavigate();
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const [excludeIds, setExcludeIds] = useState<string[]>([]);
  const [groupIndex, setGroupIndex] = useState(0);
  const [groupCards, setGroupCards] = useState<LearnWordCard[]>([]);
  const [groupDone, setGroupDone] = useState(false);
  const [loading, setLoading] = useState(true);
  const [wordbookTitle, setWordbookTitle] = useState('');
  const [unlearnedTotal, setUnlearnedTotal] = useState(0);
  const [ttsHint, setTtsHint] = useState(false);
  const [saving, setSaving] = useState(false);

  const loadNextGroup = async (exclude: string[]) => {
    setLoading(true);
    const res = await loadLearnWordCards({
      wordbookId: settings?.activeWordbookId,
      groupSize: 5,
      excludeEntryIds: exclude,
    });
    setWordbookTitle(res.wordbook?.title ?? '');
    setUnlearnedTotal(res.unlearnedTotal);
    setGroupCards(res.cards);
    setGroupIndex(0);
    setGroupDone(false);
    setLoading(false);
  };

  useEffect(() => {
    if (settings === undefined) return;
    setExcludeIds([]);
    void loadNextGroup([]);
  }, [settings?.activeWordbookId]);

  const currentCard = groupCards[groupIndex];
  const bookmarked = useLiveQuery(
    async () => {
      if (!currentCard) return false;
      return Boolean(await db.bookmarks.get(['entry', currentCard.entry.entry_id]));
    },
    [currentCard?.entry.entry_id]
  );

  const handleAction = async (action: 'learn_tomorrow' | 'skip_familiar') => {
    if (!currentCard || saving) return;
    setSaving(true);
    try {
      const visibleSenses = currentCard.senses.slice(0, 4);
      for (const s of visibleSenses) {
        await commitStudyLearnAction({
          targetType: 'sense',
          targetId: s.sense_id,
          action,
          onlyIfNew: true,
        });
      }
      const nextExclude = [...excludeIds, currentCard.entry.entry_id];
      setExcludeIds(nextExclude);
      if (groupIndex + 1 < groupCards.length) {
        setGroupIndex((i) => i + 1);
      } else {
        setGroupDone(true);
      }
    } finally {
      setSaving(false);
    }
  };

  if (loading) {
    return (
      <div
        className="h-64 bg-[var(--sd-surface-variant)] animate-pulse"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      />
    );
  }

  if (groupCards.length === 0) {
    return (
      <div
        className="p-8 bg-[var(--sd-surface)] border border-[var(--sd-border)] text-center space-y-3"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      >
        <div className="text-base font-bold font-reading">当前词书的字词已全部学完</div>
        <p className="text-xs text-[var(--sd-text-secondary)]">
          可以去「练习」页巩固复习，或切换其他词书继续学习。
        </p>
        <div className="flex justify-center gap-2 pt-2">
          <Link
            to="/packs"
            className="px-4 py-2 text-xs font-medium bg-[var(--sd-surface-variant)] border border-[var(--sd-border)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            切换词书
          </Link>
          <button
            type="button"
            onClick={() => navigate('/study?mode=comprehensive')}
            className="px-4 py-2 text-xs font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            去练习巩固
          </button>
        </div>
      </div>
    );
  }

  if (groupDone) {
    return (
      <div
        className="p-7 bg-[var(--sd-surface)] border border-[var(--sd-border)] text-center space-y-4"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      >
        <div className="w-12 h-12 mx-auto rounded-full bg-[var(--sd-secondary)]/15 text-[var(--sd-secondary)] flex items-center justify-center">
          <Check className="w-6 h-6" />
        </div>
        <div className="space-y-1">
          <h2 className="text-lg font-bold font-reading">这一组 {groupCards.length} 个字词已记下</h2>
          <p className="text-xs text-[var(--sd-text-secondary)]">
            已为你安排明天复习，也可以先去刷词巩固其他词条，或继续学习下一组。
          </p>
        </div>
        <div className="flex flex-col sm:flex-row justify-center gap-2.5 pt-1">
          <button
            type="button"
            onClick={() => navigate('/study?mode=context_choice')}
            className="px-5 py-2.5 text-sm font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)] inline-flex items-center justify-center gap-1.5"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <span>去刷词练习</span>
            <ArrowRight className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => void loadNextGroup(excludeIds)}
            className="px-5 py-2.5 text-sm font-medium bg-[var(--sd-surface-variant)] border border-[var(--sd-border)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            继续学下一组
          </button>
        </div>
      </div>
    );
  }

  const entry = currentCard.entry;
  const primaryBranch = entry.etymology_branches[0];
  const idsText = entry.ids_decomposition ? formatIdsStructure(entry.ids_decomposition) : '';

  return (
    <div className="space-y-4 max-w-[760px]">
      <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)]">
        <span className="truncate">{wordbookTitle}</span>
        <span className="tabular-nums shrink-0">
          本组 {groupIndex + 1} / {groupCards.length}（待学 {unlearnedTotal} 词）
        </span>
      </div>

      <article
        className="p-5 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-4"
        style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-card)' }}
      >
        {/* Headword + Seal */}
        <div className="flex items-start justify-between gap-4">
          <div className="flex items-center gap-4 min-w-0">
            <div className="w-16 h-16 shrink-0 flex items-center justify-center bg-[var(--sd-background)] border border-[var(--sd-divider)] font-reading text-4xl font-bold"
              style={{ borderRadius: 'var(--sd-radius-md)' }}
            >
              {entry.char}
            </div>
            <div className="min-w-0 space-y-1">
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-sm font-semibold text-[var(--sd-primary)]">
                  {Array.from(new Set(currentCard.senses.map((s) => s.pinyin))).join(' · ')}
                </span>
                {entry.radical && (
                  <span className="text-[11px] px-1.5 py-0.5 bg-[var(--sd-surface-variant)] text-[var(--sd-text-secondary)] rounded">
                    部首 {entry.radical}
                  </span>
                )}
              </div>
              {idsText && (
                <div className="text-xs text-[var(--sd-text-muted)]">{idsText}</div>
              )}
              <Link
                to={`/lexicon/${entry.entry_id}`}
                className="inline-block text-xs text-[var(--sd-primary)] hover:underline"
              >
                查看完整字源与演进图谱
              </Link>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {primaryBranch?.seal_glyph_key && (
              <SealGlyph
                sealGlyphKey={primaryBranch.seal_glyph_key}
                tradForm={primaryBranch.trad_form || entry.char}
                size="sm"
              />
            )}
            <button
              type="button"
              onClick={() => void toggleBookmark('entry', entry.entry_id)}
              aria-label={bookmarked ? '取消收藏' : '收藏该字'}
              className={`p-2 border ${
                bookmarked
                  ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] border-[var(--sd-primary)]/40'
                  : 'bg-[var(--sd-surface-variant)]/60 text-[var(--sd-text-secondary)] border-[var(--sd-divider)]'
              }`}
              style={{ borderRadius: 'var(--sd-radius-sm)' }}
            >
              <Bookmark className="w-4 h-4" fill={bookmarked ? 'currentColor' : 'none'} />
            </button>
          </div>
        </div>

        {/* Shuowen plain summary */}
        {primaryBranch?.shuowen_plain && (
          <div
            className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)] text-xs text-[var(--sd-text-secondary)] leading-relaxed"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <span className="font-semibold text-[var(--sd-text-primary)]">字源简说：</span>
            {primaryBranch.shuowen_plain}
          </div>
        )}

        {/* Senses + sample sentence */}
        <div className="space-y-3">
          {currentCard.senses.slice(0, 4).map((sense) => {
            const sample = currentCard.sentences.find((st) => st.sense_id === sense.sense_id);
            const tr = sample ? formatTranslationDisplay(sample.translation) : null;
            return (
              <div
                key={sense.sense_id}
                className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)] space-y-1.5"
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <div className="flex flex-wrap items-baseline gap-2">
                  <span className="text-[11px] font-semibold px-1.5 py-0.5 bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] rounded">
                    {sense.pos}
                  </span>
                  <span className="text-sm font-bold">{sense.gloss}</span>
                  <span className="text-xs text-[var(--sd-text-muted)]">{sense.pinyin}</span>
                </div>
                {sample && (
                  <div className="space-y-1 pt-1">
                    <div className="flex items-start justify-between gap-2">
                      <p className="text-sm font-reading leading-relaxed">{sample.text}</p>
                      <button
                        type="button"
                        onClick={() => {
                          const res = speakClassicalText({
                            text: sample.text,
                            tts_text: sample.tts_text || sample.text,
                            audio_key: sample.audio_key,
                            rate: settings?.ttsRate ?? 0.88,
                          });
                          if (res.mode === 'visual_pinyin_fallback') setTtsHint(true);
                        }}
                        aria-label="朗读例句"
                        className="p-1 text-[var(--sd-text-muted)] hover:text-[var(--sd-primary)] shrink-0"
                      >
                        <Volume2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                    <p className="text-xs text-[var(--sd-text-secondary)]">
                      {tr?.label === '课下注释参考' ? '课下注释参考：' : ''}
                      {tr?.displayText} · 《{sample.source.work}》
                    </p>
                  </div>
                )}
              </div>
            );
          })}
        </div>

        {ttsHint && (
          <p className="text-[11px] text-[var(--sd-text-muted)]">
            当前设备暂未检测到中文语音包，可直接对照注音朗读。
          </p>
        )}

        {/* Action Buttons */}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 pt-1">
          <button
            type="button"
            disabled={saving}
            onClick={() => void handleAction('skip_familiar')}
            className="py-2.5 bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-border)] text-sm font-medium text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)] disabled:opacity-50"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            已熟悉，跳过
          </button>
          <button
            type="button"
            disabled={saving}
            onClick={() => void handleAction('learn_tomorrow')}
            className="py-2.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold disabled:opacity-50"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            学会了，明天复习
          </button>
        </div>
      </article>
    </div>
  );
}

function CultureLearnPanel() {
  const { registry, installPack } = usePackBootstrap();
  const [selectedCategory, setSelectedCategory] = useState<CultureCategory | null>(null);
  const [cursor, setCursor] = useState(0);
  const [downloading, setDownloading] = useState(false);
  const [dlError, setDlError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const cultureData = useLiveQuery(
    () => loadLearnCultureCards({ category: selectedCategory ?? 'all' }),
    [selectedCategory]
  );

  const v2Item = registry?.packs.find((p) => p.pack_id === EXTRA_EXAM_V2_PACK_ID);

  const handleInstallV2 = async () => {
    if (!v2Item || downloading) return;
    setDownloading(true);
    setDlError(null);
    try {
      await installPack(v2Item);
    } catch (err) {
      setDlError(err instanceof Error ? err.message : String(err));
    } finally {
      setDownloading(false);
    }
  };

  if (cultureData === undefined) {
    return (
      <div
        className="h-56 bg-[var(--sd-surface-variant)] animate-pulse"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      />
    );
  }

  if (!cultureData.installed) {
    return (
      <div
        className="p-6 bg-[var(--sd-surface)] border border-[var(--sd-border)] text-center space-y-3 max-w-lg mx-auto"
        style={{ borderRadius: 'var(--sd-radius-lg)' }}
      >
        <h2 className="text-base font-bold font-reading">文化常识扩展包尚未下载</h2>
        <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
          下载后即可离线学习六大专题（官职任免、称谓礼俗、科举教育、天文历法、地理疆域、宗法器物），同时解锁句子翻译与文化常识专项练习。
        </p>
        {dlError && <p className="text-xs text-[var(--sd-error)]">下载失败：{dlError}</p>}
        <button
          type="button"
          onClick={() => void handleInstallV2()}
          disabled={downloading || !v2Item}
          className="px-5 py-2.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold inline-flex items-center gap-2 disabled:opacity-50"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          <Download className="w-4 h-4" />
          <span>
            {downloading
              ? '正在下载…'
              : v2Item
                ? `一键下载（${(v2Item.total_size_bytes / 1024).toFixed(0)} KB）`
                : '暂未找到扩展包'}
          </span>
        </button>
      </div>
    );
  }

  if (!selectedCategory) {
    return (
      <div className="space-y-4">
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
          {CULTURE_CATEGORIES_ORDER.map((cat) => {
            const counts = cultureData.countsByCategory[cat] ?? { total: 0, learned: 0 };
            const pct = counts.total > 0 ? Math.round((counts.learned / counts.total) * 100) : 0;
            return (
              <button
                key={cat}
                type="button"
                onClick={() => {
                  setSelectedCategory(cat);
                  setCursor(0);
                }}
                className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] hover:border-[var(--sd-primary)] text-left space-y-2.5 transition-colors"
                style={{ borderRadius: 'var(--sd-radius-lg)' }}
              >
                <div className="flex items-center justify-between">
                  <span className="font-bold text-sm font-reading">
                    {getCultureCategoryLabel(cat)}
                  </span>
                  <ChevronRight className="w-4 h-4 text-[var(--sd-text-muted)]" />
                </div>
                <div className="text-xs text-[var(--sd-text-muted)] tabular-nums">
                  已学 {counts.learned} / {counts.total} 条
                </div>
                <div
                  className="h-1.5 bg-[var(--sd-surface-variant)] overflow-hidden"
                  style={{ borderRadius: '999px' }}
                >
                  <div
                    className="h-full bg-[var(--sd-secondary)]"
                    style={{ width: `${pct}%`, borderRadius: '999px' }}
                  />
                </div>
              </button>
            );
          })}
        </div>
      </div>
    );
  }

  const drills: CultureDrill[] = cultureData.drills;
  const card = drills[cursor];

  const handleCultureAction = async (action: 'learn_tomorrow' | 'skip_familiar') => {
    if (!card || saving) return;
    setSaving(true);
    try {
      await commitStudyLearnAction({
        targetType: 'drill',
        targetId: card.drill_id,
        action,
        onlyIfNew: true,
      });
      if (cursor + 1 < drills.length) {
        setCursor((c) => c + 1);
      } else {
        setSelectedCategory(null);
      }
    } finally {
      setSaving(false);
    }
  };

  if (!card) {
    return (
      <div className="text-center py-8 text-sm text-[var(--sd-text-muted)]">
        当前专题暂无条目。
      </div>
    );
  }

  return (
    <div className="space-y-4 max-w-[760px]">
      <div className="flex items-center justify-between">
        <button
          type="button"
          onClick={() => setSelectedCategory(null)}
          className="inline-flex items-center gap-1 text-xs font-medium text-[var(--sd-text-secondary)] hover:text-[var(--sd-primary)]"
        >
          <ChevronLeft className="w-4 h-4" />
          返回六大专题
        </button>
        <span className="text-xs text-[var(--sd-text-muted)] tabular-nums">
          {getCultureCategoryLabel(selectedCategory)} · {cursor + 1} / {drills.length}
        </span>
      </div>

      <article
        className="p-5 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-4"
        style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-card)' }}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <span className="text-[11px] px-2 py-0.5 bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] rounded">
              {getCultureCategoryLabel(card.category)}
            </span>
            <h2 className="text-xl font-bold font-reading mt-2">{card.term}</h2>
          </div>
          {cultureData.learnedIds.has(card.drill_id) && (
            <span className="text-[11px] px-2 py-0.5 bg-[var(--sd-secondary)]/15 text-[var(--sd-secondary)] rounded shrink-0">
              已学过
            </span>
          )}
        </div>

        <p className="text-sm leading-relaxed">{card.summary}</p>

        {card.context_sentence && (
          <div
            className="p-3 bg-[var(--sd-background)] border border-[var(--sd-divider)] space-y-1"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            <p className="font-reading text-base">{card.context_sentence}</p>
            <p className="text-xs text-[var(--sd-text-muted)]">出处：《{card.source.work}》</p>
          </div>
        )}

        {card.mnemonic_tip && (
          <div
            className="px-3 py-2 text-xs bg-[var(--sd-primary-container)]/50 text-[var(--sd-on-primary-container)]"
            style={{ borderRadius: 'var(--sd-radius-sm)' }}
          >
            记忆提示：{card.mnemonic_tip}
          </div>
        )}

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 pt-1">
          <button
            type="button"
            disabled={saving}
            onClick={() => void handleCultureAction('skip_familiar')}
            className="py-2.5 bg-[var(--sd-surface-variant)]/70 border border-[var(--sd-border)] text-sm font-medium text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)] disabled:opacity-50"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            已熟悉，跳过
          </button>
          <button
            type="button"
            disabled={saving}
            onClick={() => void handleCultureAction('learn_tomorrow')}
            className="py-2.5 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold disabled:opacity-50"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            学会了，明天复习
          </button>
        </div>
      </article>
    </div>
  );
}
