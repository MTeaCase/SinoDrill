import { useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useLiveQuery } from 'dexie-react-hooks';
import { ArrowLeft, Bookmark, Eye, EyeOff, GitFork, Volume2, X } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { getGrammarTagLabel, getTextbookFullLabel } from '@/core/labels';
import { speakClassicalText } from '@/core/tts';
import { toggleBookmark } from '@/db/queries';
import { db } from '@/db/schema';
import type { PassageAnnotation, PassageParagraph } from '@/types/contracts';

interface TextSegment {
  text: string;
  annotation?: PassageAnnotation;
  key: string;
}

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

export function PassageReaderPage() {
  const { passageId } = useParams<{ passageId: string }>();
  const navigate = useNavigate();

  const passage = useLiveQuery(
    () => (passageId ? db.passages.get(passageId) : undefined),
    [passageId]
  );
  const settings = useLiveQuery(() => db.settings.get('user'), []);
  const bookmark = useLiveQuery(
    () => (passageId ? db.bookmarks.get(['passage', passageId]) : undefined),
    [passageId]
  );

  const [showTranslations, setShowTranslations] = useState(true);
  const [selectedAnn, setSelectedAnn] = useState<PassageAnnotation | null>(null);
  const [ttsNotice, setTtsNotice] = useState(false);

  const segmentedParagraphs = useMemo(() => {
    if (!passage) return [];
    return passage.paragraphs.map((p) => ({
      para: p,
      segments: segmentParagraph(p),
    }));
  }, [passage]);

  if (!passage) {
    return (
      <AppShell hideBottomNav>
        <div className="p-6 text-center text-sm text-[var(--sd-text-muted)]">正在加载课文…</div>
      </AppShell>
    );
  }

  return (
    <AppShell hideBottomNav>
      <header className="sticky top-0 z-30 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 py-2.5 flex items-center justify-between border-b border-[var(--sd-divider)]">
        <button
          type="button"
          onClick={() => navigate(-1)}
          aria-label="返回"
          className="w-10 h-10 flex items-center justify-center"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>
        <div className="text-center min-w-0 px-2">
          <h1 className="text-base font-bold font-reading truncate">{passage.title}</h1>
          <p className="text-[11px] text-[var(--sd-text-muted)] truncate">
            {passage.dynasty} · {passage.author} · {getTextbookFullLabel(passage.textbook_volume)}
          </p>
        </div>
        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={() => setShowTranslations((v) => !v)}
            aria-label="切换逐段译文"
            className="w-10 h-10 flex items-center justify-center text-[var(--sd-text-secondary)]"
          >
            {showTranslations ? <Eye className="w-5 h-5" /> : <EyeOff className="w-5 h-5" />}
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
      </header>

      <main className="px-4 py-4 pb-36 space-y-4">
        {passage.background_note && (
          <div
            className="p-3.5 text-xs leading-relaxed bg-[var(--sd-surface)] border border-[var(--sd-border)] text-[var(--sd-text-secondary)]"
            style={{ borderRadius: 'var(--sd-radius-md)' }}
          >
            {passage.background_note}
          </div>
        )}

        {ttsNotice && (
          <div className="p-2.5 text-xs bg-[var(--sd-info-bg)] text-[var(--sd-info)] rounded">
            当前设备未安装中文语音包，请结合课下注释注音阅读。
          </div>
        )}

        <div className="text-xs text-[var(--sd-text-muted)]">
          提示：点击文中带下划线的字词即可弹出统编版课下注释并跳转字源。
        </div>

        <div className="space-y-4">
          {segmentedParagraphs.map(({ para, segments }) => (
            <article
              key={para.para_index}
              className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
              style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-sm)' }}
            >
              <div className="flex items-center justify-between text-xs text-[var(--sd-text-muted)]">
                <span>第 {para.para_index + 1} 段</span>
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

              <p className="font-reading text-[18px] leading-[1.95] tracking-wide">
                {segments.map((seg) => {
                  if (!seg.annotation) {
                    return <span key={seg.key}>{seg.text}</span>;
                  }
                  const active =
                    selectedAnn?.span[0] === seg.annotation.span[0] &&
                    selectedAnn?.surface === seg.annotation.surface;
                  return (
                    <button
                      key={seg.key}
                      type="button"
                      onClick={() => setSelectedAnn(seg.annotation!)}
                      className={`inline underline decoration-dotted decoration-2 underline-offset-4 px-0.5 rounded transition-colors ${
                        active
                          ? 'bg-[var(--sd-highlight-target-bg)] text-[var(--sd-highlight-target)] font-semibold'
                          : 'decoration-[var(--sd-primary)] hover:bg-[var(--sd-primary-container)]/50'
                      }`}
                    >
                      {seg.text}
                    </button>
                  );
                })}
              </p>

              {showTranslations && (
                <p className="text-sm leading-relaxed text-[var(--sd-text-secondary)] pt-2 border-t border-[var(--sd-divider)]">
                  {para.translation}
                </p>
              )}
            </article>
          ))}
        </div>
      </main>

      {/* Bottom Annotation Drawer */}
      {selectedAnn && (
        <div className="fixed bottom-0 left-0 right-0 z-40 bg-[var(--sd-surface)] border-t-2 border-[var(--sd-primary)] shadow-lg">
          <div className="max-w-[760px] mx-auto p-4 space-y-2">
            <div className="flex items-start justify-between gap-2">
              <div className="flex items-baseline gap-2 flex-wrap">
                <span className="text-lg font-bold font-reading text-[var(--sd-highlight-target)]">
                  {selectedAnn.surface}
                </span>
                {selectedAnn.pinyin && (
                  <span className="text-xs font-medium text-[var(--sd-pinyin-text)]">
                    [{selectedAnn.pinyin}]
                  </span>
                )}
                {selectedAnn.grammar_tags.map((tag) => (
                  <span
                    key={tag}
                    className="text-[11px] px-1.5 py-0.5 bg-[var(--sd-grammar-tag-bg)] text-[var(--sd-grammar-tag-text)] rounded"
                  >
                    {getGrammarTagLabel(tag)}
                  </span>
                ))}
              </div>
              <button
                type="button"
                onClick={() => setSelectedAnn(null)}
                aria-label="关闭注释"
                className="p-1 text-[var(--sd-text-muted)]"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <p className="text-sm text-[var(--sd-text-primary)]">{selectedAnn.gloss}</p>
            {selectedAnn.entry_id && (
              <Link
                to={`/lexicon/${selectedAnn.entry_id}${
                  selectedAnn.sense_id ? `?sense=${selectedAnn.sense_id}` : ''
                }`}
                className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--sd-primary)] hover:underline"
              >
                <GitFork className="w-3.5 h-3.5" />
                跳转到「{selectedAnn.surface}」说文字源图谱
              </Link>
            )}
          </div>
        </div>
      )}
    </AppShell>
  );
}
