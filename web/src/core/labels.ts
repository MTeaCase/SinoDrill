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
