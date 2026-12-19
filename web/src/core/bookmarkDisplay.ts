import type {
  BookmarkRecord,
  CultureDrill,
  DictationDrill,
  Entry,
  GrammarDrill,
  Passage,
  PunctuationDrill,
  Sense,
  TranslationDrill,
} from '@/types/contracts';

export interface BookmarkLookupMaps {
  entryMap: Map<string, Entry>;
  senseMap: Map<string, Sense>;
  passageMap: Map<string, Passage>;
  grammarMap: Map<string, GrammarDrill>;
  punctMap: Map<string, PunctuationDrill>;
  dictMap: Map<string, DictationDrill>;
  transMap?: Map<string, TranslationDrill>;
  cultMap?: Map<string, CultureDrill>;
}

export interface FormattedBookmarkDisplay {
  bm: BookmarkRecord;
  badge: string;
  title: string;
  subtitle: string;
  href?: string;
}

/**
 * Formats any `BookmarkRecord` (`entry`, `sense`, `passage`, `drill`) into human-readable labels,
 * ensuring pages like `/stats` and `/bookmarks` never expose raw IDs such as `sense: s_xxx`.
 */
export function formatBookmarkDisplay(
  bm: BookmarkRecord,
  maps: BookmarkLookupMaps
): FormattedBookmarkDisplay {
  let title = '已收藏内容（所属分册未安装）';
  let subtitle = '';
  let badge = '收藏';
  let href: string | undefined;

  if (bm.target_type === 'entry') {
    const e = maps.entryMap.get(bm.target_id);
    badge = '字词';
    title = e ? `「${e.char}」` : '生词词条（离线词库未安装）';
    subtitle = e
      ? e.senses
          .slice(0, 2)
          .map((s) => `[${s.pos}] ${s.gloss}`)
          .join('；')
      : '安装对应词库后即可查看完整释义';
    href = `/lexicon/${bm.target_id}`;
  } else if (bm.target_type === 'sense') {
    const s = maps.senseMap.get(bm.target_id);
    const e = s ? maps.entryMap.get(s.entry_id) : undefined;
    badge = '义项';
    title =
      e && s
        ? `「${e.char}」· [${s.pos}] ${s.gloss}`
        : s
          ? `[${s.pos}] ${s.gloss}`
          : '收藏义项（所属词库未安装）';
    subtitle = s ? `${s.pinyin}${s.mnemonic_tip ? ` · ${s.mnemonic_tip}` : ''}` : '';
    href = e ? `/lexicon/${e.entry_id}?sense=${bm.target_id}` : undefined;
  } else if (bm.target_type === 'passage') {
    const p = maps.passageMap.get(bm.target_id);
    badge = '课文';
    title = p ? `《${p.title}》` : '收藏课文（所属分册未安装）';
    subtitle = p ? `${p.dynasty} · ${p.author}` : '';
    href = `/passages/${bm.target_id}`;
  } else if (bm.target_type === 'drill') {
    if (bm.target_id.startsWith('d_punct_')) {
      const d = maps.punctMap.get(bm.target_id);
      badge = '断句';
      title = d ? d.punctuated_text : '收藏断句题（专项题库未安装）';
      subtitle = d ? `《${d.source.work}》` : '';
    } else if (bm.target_id.startsWith('d_dict_')) {
      const d = maps.dictMap.get(bm.target_id);
      badge = '默写';
      title = d ? d.quote_text : '收藏默写名句（专项题库未安装）';
      subtitle = d ? `《${d.source.work}》` : '';
    } else if (bm.target_id.startsWith('d_trans_')) {
      const d = maps.transMap?.get(bm.target_id);
      badge = '翻译';
      title = d ? d.source_text : '收藏翻译题（专项包未安装）';
      subtitle = d ? `《${d.source.work}》` : '';
    } else if (bm.target_id.startsWith('d_cult_')) {
      const d = maps.cultMap?.get(bm.target_id);
      badge = '常识';
      title = d ? d.term : '收藏文化常识（专项包未安装）';
      subtitle = d ? d.summary : '';
    } else {
      const d = maps.grammarMap.get(bm.target_id);
      badge = '语法';
      title = d ? d.prompt_sentence : '收藏虚词语法题';
      subtitle = d ? `《${d.source_work}》 · ${d.question}` : '';
      if (d?.entry_id) href = `/lexicon/${d.entry_id}`;
    }
  }

  return { bm, badge, title, subtitle, href };
}
