const GRAMMAR_TAG_LABELS: Record<string, string> = {
  tongjia: '通假字',
  gujin_yiyi: '古今异义',
  pianyi_fuci: '偏义复词',
  cilei_huoyong: '词类活用',
  ming_zuo_dong: '名作动',
  ming_zuo_zhuang: '名作状',
  xing_zuo_dong: '形作动',
  xing_zuo_ming: '形作名',
  dong_zuo_ming: '动作名',
  shidong: '使动用法',
  yidong: '意动用法',
  weidong: '为动用法',
  panduanju: '判断句',
  beidongju: '被动句',
  shenglueju: '省略句',
  daozhuangju: '倒装句',
  binyu_qianzhi: '宾语前置',
  dingyu_houzhi: '定语后置',
  zhuangyu_houzhi: '状语后置',
  zhuwei_daozhuang: '主谓倒装',
  guding_jushi: '固定句式',
  xuci_usage: '虚词用法',
  special_syntax: '特殊句式',
  shici_usage: '实词',
};

const TEXTBOOK_FULL_LABELS: Record<string, string> = {
  g7a: '七年级上册',
  g7b: '七年级下册',
  g8a: '八年级上册',
  g8b: '八年级下册',
  g9a: '九年级上册',
  g9b: '九年级下册',
  hs_req1: '高中必修上册',
  hs_req2: '高中必修下册',
  hs_opt1: '选择性必修上册',
  hs_opt2: '选择性必修中册',
  hs_opt3: '选择性必修下册',
};

const TEXTBOOK_SHORT_LABELS: Record<string, string> = {
  g7a: '七上',
  g7b: '七下',
  g8a: '八上',
  g8b: '八下',
  g9a: '九上',
  g9b: '九下',
  hs_req1: '必修上',
  hs_req2: '必修下',
  hs_opt1: '选必上',
  hs_opt2: '选必中',
  hs_opt3: '选必下',
};

export function getGrammarTagLabel(tag: string): string {
  return GRAMMAR_TAG_LABELS[tag] ?? tag;
}

export function getTextbookFullLabel(volume: string | undefined | null): string {
  if (!volume) return '';
  return TEXTBOOK_FULL_LABELS[volume] ?? volume;
}

export function getTextbookShortLabel(volume: string | undefined | null): string {
  if (!volume) return '';
  return TEXTBOOK_SHORT_LABELS[volume] ?? volume;
}

export interface PackCountsPreviewInput {
  entries?: number;
  passages?: number;
  punctuation_drills?: number;
  dictation_drills?: number;
  translation_drills?: number;
  culture_drills?: number;
}

/**
 * Dynamically formats `registry.json` `counts_preview` fields into a readable Chinese summary,
 * never emitting misleading "0 词条" subtitles for exam or textbook packs.
 */
export function formatPackCountsSubtitle(
  countsPreview?: PackCountsPreviewInput | null
): string {
  if (!countsPreview) return '';
  const parts: string[] = [];
  if ((countsPreview.entries ?? 0) > 0) {
    parts.push(`${Number(countsPreview.entries).toLocaleString('en-US')} 词条`);
  }
  if ((countsPreview.passages ?? 0) > 0) {
    parts.push(`${Number(countsPreview.passages).toLocaleString('en-US')} 篇精读`);
  }
  if ((countsPreview.punctuation_drills ?? 0) > 0) {
    parts.push(`${Number(countsPreview.punctuation_drills).toLocaleString('en-US')} 道断句`);
  }
  if ((countsPreview.dictation_drills ?? 0) > 0) {
    parts.push(`${Number(countsPreview.dictation_drills).toLocaleString('en-US')} 道默写`);
  }
  if ((countsPreview.translation_drills ?? 0) > 0) {
    parts.push(`${Number(countsPreview.translation_drills).toLocaleString('en-US')} 道翻译`);
  }
  if ((countsPreview.culture_drills ?? 0) > 0) {
    parts.push(`${Number(countsPreview.culture_drills).toLocaleString('en-US')} 道常识`);
  }
  return parts.join(' · ');
}

export const CULTURE_CATEGORY_LABELS: Record<string, string> = {
  official: '官职任免',
  etiquette: '称谓礼俗',
  exam: '科举教育',
  calendar: '天文历法',
  geography: '地理疆域',
  kinship: '宗法器物',
};

export const CULTURE_CATEGORIES_ORDER = [
  'official',
  'etiquette',
  'exam',
  'calendar',
  'geography',
  'kinship',
] as const;

export const POINT_TYPE_LABELS: Record<string, string> = {
  shici: '实词',
  xuci: '虚词',
  huoyong: '词类活用',
  jushi: '特殊句式',
  gujin: '古今异义',
  tongjia: '通假字',
  pianyi: '偏义复词',
};

export const EXERCISE_MODE_LABELS: Record<string, string> = {
  context_choice: '语境选义',
  same_char_compare: '同字辨析',
  grammar_drill: '虚词与句式',
  punctuation_drill: '文言断句',
  dictation_drill: '名句默写',
  translation_drill: '句子翻译',
  culture_drill: '文化常识',
  study_learn: '卡片精学',
};

export const EXERCISE_MODE_SHORT_LABELS: Record<string, string> = {
  vocab: '字词',
  mixed: '字词',
  context_choice: '选义',
  same_char_compare: '辨析',
  grammar_drill: '语法',
  punctuation_drill: '断句',
  dictation_drill: '默写',
  translation_drill: '翻译',
  culture_drill: '常识',
};

export function getCultureCategoryLabel(category: string): string {
  return CULTURE_CATEGORY_LABELS[category] ?? category;
}

export function getPointTypeLabel(pointType: string): string {
  return POINT_TYPE_LABELS[pointType] ?? pointType;
}

export function getExerciseModeLabel(mode: string): string {
  return EXERCISE_MODE_LABELS[mode] ?? mode;
}

export const JUNIOR_VOLUMES = ['g7a', 'g7b', 'g8a', 'g8b', 'g9a', 'g9b'] as const;
export const SENIOR_VOLUMES = ['hs_req1', 'hs_req2', 'hs_opt1', 'hs_opt2', 'hs_opt3'] as const;

const ANNOTATION_STYLE_TRANSLATION_RE = /^（[^）]+）\s*/;

export interface FormattedTranslationDisplay {
  isAnnotationNote: boolean;
  label: '课下注释参考' | '白话译文';
  displayText: string;
}

/**
 * Detects legacy annotation-style `（篇名）...` translation strings in core-exam-v1 and
 * labels them accurately as textbook annotation references while stripping redundant prefixes.
 */
export function formatTranslationDisplay(translation: string): FormattedTranslationDisplay {
  const trimmed = translation.trim();
  const isAnnotationNote = ANNOTATION_STYLE_TRANSLATION_RE.test(trimmed);
  return {
    isAnnotationNote,
    label: isAnnotationNote ? '课下注释参考' : '白话译文',
    displayText: isAnnotationNote ? trimmed.replace(ANNOTATION_STYLE_TRANSLATION_RE, '').trim() : trimmed,
  };
}
