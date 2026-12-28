export type ThemeStyle = 'paper' | 'minimal';
export type ColorMode = 'light' | 'dark' | 'system';
export type ResolvedThemeKey = 'paper-light' | 'paper-dark' | 'minimal-light' | 'minimal-dark';

export type StageTag =
  | 'junior'
  | 'senior'
  | 'junior_core'
  | 'senior_core'
  | 'zhongkao_core'
  | 'gaokao_120'
  | 'xuci_18'
  | 'g7a'
  | 'g7b'
  | 'g8a'
  | 'g8b'
  | 'g9a'
  | 'g9b'
  | 'hs_req1'
  | 'hs_req2'
  | 'hs_opt1'
  | 'hs_opt2'
  | 'hs_opt3';

export type TextbookVolume =
  | 'g7a'
  | 'g7b'
  | 'g8a'
  | 'g8b'
  | 'g9a'
  | 'g9b'
  | 'hs_req1'
  | 'hs_req2'
  | 'hs_opt1'
  | 'hs_opt2'
  | 'hs_opt3';

export type FsrsStateString = 'New' | 'Learning' | 'Review' | 'Relearning';
export type ExerciseMode =
  | 'context_choice'
  | 'same_char_compare'
  | 'grammar_drill'
  | 'punctuation_drill'
  | 'dictation_drill'
  | 'translation_drill'
  | 'culture_drill';

export type ReviewLogExerciseMode = ExerciseMode | 'study_learn';

export type MixedSessionModule =
  | 'vocab_core'
  | 'punctuation_drill'
  | 'dictation_drill'
  | 'translation_drill'
  | 'culture_drill';

export type ExamScopeStage = 'auto' | 'all' | 'junior' | 'senior';

export interface ExamScopePref {
  stage: ExamScopeStage;
  scope: string;
  genre?: 'all' | 'prose' | 'poetry';
}

export interface ExamScopesMap {
  punctuation_drill?: ExamScopePref;
  dictation_drill?: ExamScopePref;
  translation_drill?: ExamScopePref;
  culture_drill?: ExamScopePref;
}

export type ExamType = 'zhongkao' | 'gaokao' | 'custom';

export interface ExamGoal {
  enabled: boolean;
  examType: ExamType;
  label: string;
  targetDate: string;
}

export interface RegistryPackItem {
  pack_id: string;
  pack_type: 'core' | 'textbook' | 'audio' | 'extra';
  title: string;
  description?: string;
  version: string;
  min_app_version: string;
  bundled: boolean;
  textbook_volume?: TextbookVolume;
  stage_coverage: StageTag[];
  manifest_url: string;
  manifest_sha256: string;
  total_size_bytes: number;
  dependencies?: string[];
  counts_preview?: {
    entries?: number;
    senses?: number;
    sentences?: number;
    grammar_drills?: number;
    passages?: number;
    punctuation_drills?: number;
    dictation_drills?: number;
    translation_drills?: number;
    culture_drills?: number;
    audio_clips?: number;
  };
}

export interface PackRegistry {
  schema_version: 1;
  curriculum_standard: 'CN-TongBian-2024';
  updated_at: string;
  base_url?: string;
  packs: RegistryPackItem[];
}

export interface ShardDescriptor {
  kind:
    | 'wordbooks'
    | 'entries'
    | 'sentences'
    | 'grammar_drills'
    | 'passages'
    | 'glyphs_seal'
    | 'punctuation_drills'
    | 'dictation_drills'
    | 'translation_drills'
    | 'culture_drills'
    | 'audio_index'
    | 'audio_bundle';
  file: string;
  sha256: string;
  size_bytes: number;
  item_count?: number;
}

export interface PackManifest {
  schema_version: 1;
  pack_id: string;
  pack_type: 'core' | 'textbook' | 'audio' | 'extra';
  title: string;
  description?: string;
  version: string;
  min_app_version: string;
  curriculum_standard: 'CN-TongBian-2024';
  textbook_volume?: TextbookVolume;
  built_at?: string;
  stage_coverage: StageTag[];
  counts: {
    wordbooks: number;
    entries: number;
    senses: number;
    sentences: number;
    grammar_drills: number;
    passages: number;
    seal_glyphs: number;
    punctuation_drills?: number;
    dictation_drills?: number;
    translation_drills?: number;
    culture_drills?: number;
    audio_clips?: number;
  };
  shards: ShardDescriptor[];
  dependencies: string[];
}

export interface Wordbook {
  wordbook_id: string;
  pack_id: string;
  title: string;
  stage: 'junior' | 'senior' | 'all';
  kind: 'exam_core' | 'textbook' | 'grammar_special';
  textbook_volume?: TextbookVolume;
  description: string;
  entry_ids: string[];
  drill_ids: string[];
  order: number;
}

export interface SenseGraphNode {
  id: string;
  label: string;
  sense_id?: string | null;
  node_type: 'root' | 'extended' | 'borrowed' | 'grammaticalized';
  tier: number;
}

export interface SenseGraphEdge {
  from: string;
  to: string;
  relation:
    | 'extension'
    | 'metaphor'
    | 'metonymy'
    | 'specialization'
    | 'generalization'
    | 'grammaticalization'
    | 'loan'
    | 'causative';
  label?: string;
}

export interface EtymologyBranch {
  branch_id: string;
  trad_form: string;
  seal_glyph_key: string | null;
  shuowen_raw: string;
  shuowen_plain: string;
  extension_summary: string;
  sense_graph: {
    nodes: SenseGraphNode[];
    edges: SenseGraphEdge[];
  };
}

export interface Sense {
  sense_id: string;
  entry_id: string;
  pack_id: string;
  branch_id: string;
  trad_form: string;
  pinyin: string;
  pos: string;
  gloss: string;
  textbook_gloss_align: string;
  stage_tags: StageTag[];
  grammar_tags: string[];
  mnemonic_tip: string;
  extra_distractors: string[];
  conflict_group?: string | null;
  verified: boolean;
}

export interface Entry {
  entry_id: string;
  pack_id: string;
  char: string;
  category: 'shici' | 'xuci' | 'compound';
  stage_tags: StageTag[];
  wordbook_ids: string[];
  radical: string;
  ids_decomposition: string;
  etymology_branches: EtymologyBranch[];
  senses: Omit<Sense, 'entry_id' | 'pack_id'>[];
}

export interface ContextPinyinItem {
  index: number;
  char: string;
  pinyin: string;
  note?: string;
}

export interface SentenceSource {
  work: string;
  author?: string | null;
  dynasty?: string | null;
  textbook_volume?: TextbookVolume | null;
  is_textbook: boolean;
}

export interface Sentence {
  sentence_id: string;
  pack_id: string;
  entry_id: string;
  sense_id: string;
  text: string;
  target_span: [number, number];
  translation: string;
  source: SentenceSource;
  stage_tags: StageTag[];
  grammar_tags: string[];
  context_pinyin: ContextPinyinItem[];
  tts_text: string;
  audio_key: string;
  verified: boolean;
}

export interface DrillChoice {
  id: 'A' | 'B' | 'C' | 'D';
  text: string;
  is_correct: boolean;
}

export interface GrammarDrill {
  drill_id: string;
  pack_id: string;
  drill_type: 'xuci_usage' | 'special_syntax' | 'cilei_huoyong' | 'tongjia' | 'gujin_yiyi';
  sub_type: string;
  stage_tags: StageTag[];
  prompt_sentence: string;
  highlight_span: [number, number];
  source_work: string;
  question: string;
  choices: DrillChoice[];
  explanation: string;
  tts_text: string;
  audio_key: string;
  entry_id?: string | null;
  context_pinyin?: ContextPinyinItem[];
  verified?: boolean;
}

export interface ClueSpan {
  span: [number, number];
  label: string;
  explanation: string;
}

export interface PunctuationDrill {
  drill_id: string;
  pack_id: string;
  raw_text: string;
  punctuated_text: string;
  break_indices: number[];
  acceptable_extra_breaks?: number[];
  candidate_slots?: number[];
  clue_spans: ClueSpan[];
  translation: string;
  source: SentenceSource;
  stage_tags: StageTag[];
  difficulty: 1 | 2 | 3;
  context_pinyin: ContextPinyinItem[];
  tts_text: string;
  audio_key: string;
  verified: boolean;
}

export interface ErrorProneBlank {
  span: [number, number];
  char: string;
  distractors: string[];
  tip: string;
}

export interface DictationDrill {
  drill_id: string;
  pack_id: string;
  genre: 'prose' | 'poetry';
  scenario_prompt: string;
  quote_text: string;
  error_prone_blanks: ErrorProneBlank[];
  translation: string;
  source: SentenceSource;
  stage_tags: StageTag[];
  difficulty: 1 | 2 | 3;
  context_pinyin: ContextPinyinItem[];
  tts_text: string;
  audio_key: string;
  verified: boolean;
}

export type PointType =
  | 'shici'
  | 'xuci'
  | 'huoyong'
  | 'jushi'
  | 'gujin'
  | 'tongjia'
  | 'pianyi';

export interface ScoringPoint {
  point_id: string;
  span: [number, number];
  term: string;
  point_type: PointType;
  correct_translation: string;
  distractors: string[];
  note: string;
}

export interface TranslationDrill {
  drill_id: string;
  pack_id: string;
  source_text: string;
  reference_translation: string;
  scoring_points: ScoringPoint[];
  source: SentenceSource;
  stage_tags: StageTag[];
  difficulty: 1 | 2 | 3;
  context_pinyin: ContextPinyinItem[];
  tts_text: string;
  audio_key: string;
  verified: boolean;
}

export type CultureCategory =
  | 'official'
  | 'etiquette'
  | 'exam'
  | 'calendar'
  | 'geography'
  | 'kinship';

export interface CultureOption {
  key: 'A' | 'B' | 'C' | 'D';
  text: string;
  is_correct: boolean;
  item_note: string;
}

export interface CultureDrill {
  drill_id: string;
  pack_id: string;
  subtype: 'concept_choice' | 'error_spot';
  category: CultureCategory;
  term: string;
  summary: string;
  prompt: string;
  context_sentence: string | null;
  highlight_span?: [number, number] | null;
  options: CultureOption[];
  explanation: string;
  mnemonic_tip: string;
  source: SentenceSource;
  stage_tags: StageTag[];
  difficulty: 1 | 2 | 3;
  context_pinyin: ContextPinyinItem[];
  tts_text: string;
  audio_key: string;
  verified: boolean;
}

export interface PassageAnnotation {
  span: [number, number];
  surface: string;
  sense_id?: string | null;
  entry_id?: string | null;
  gloss: string;
  pinyin?: string | null;
  grammar_tags: string[];
}

export interface PassageParagraph {
  para_index: number;
  text: string;
  translation: string;
  tts_text?: string;
  audio_key?: string;
  annotations: PassageAnnotation[];
}

export interface Passage {
  passage_id: string;
  pack_id: string;
  textbook_volume: TextbookVolume;
  stage: 'junior' | 'senior';
  title: string;
  author: string;
  dynasty: string;
  unit_title?: string;
  background_note?: string;
  paragraphs: PassageParagraph[];
}

export interface SealGlyph {
  glyph_key: string;
  pack_id: string;
  char: string;
  trad_form: string;
  path_d: string;
  unicode_seal?: string | null;
}

export interface LexiconIndexRecord {
  entry_id: string;
  pack_id: string;
  char: string;
  category: 'shici' | 'xuci' | 'compound';
  radical: string;
  trad_forms: string[];
  primary_trad_form: string;
  seal_glyph_key: string | null;
  pinyin_display: string;
  pinyin_norm_tokens: string[];
  preview_glosses: string[];
  total_senses: number;
  source_tier: 0 | 1 | 2; // 0 = core exam, 1 = textbook aligned, 2 = shuowen full dict
  has_textbook_align: 0 | 1;
  source_works: string[];
  search_blob: string;
}

export interface InstalledPack {
  pack_id: string;
  version: string;
  installed_at: string;
}

export interface InstalledShard {
  pack_id: string;
  file: string;
  sha256: string;
  kind?: ShardDescriptor['kind'];
}

export interface SenseFsrsState {
  sense_id: string;
  state: FsrsStateString;
  due: string;
  stability: number;
  difficulty: number;
  elapsed_days: number;
  scheduled_days: number;
  learning_steps: number;
  reps: number;
  lapses: number;
  last_review: string | null;
  recent_sentence_ids: string[];
}

export interface DrillFsrsState {
  drill_id: string;
  state: FsrsStateString;
  due: string;
  stability: number;
  difficulty: number;
  elapsed_days: number;
  scheduled_days: number;
  learning_steps: number;
  reps: number;
  lapses: number;
  last_review: string | null;
}

export interface ReviewLogRecord {
  log_id: string;
  target_type: 'sense' | 'drill';
  target_id: string;
  exercise_mode: ReviewLogExerciseMode;
  sentence_id?: string | null;
  rating: 1 | 2 | 3 | 4;
  state_before: FsrsStateString;
  due_before: string;
  stability_before: number;
  difficulty_before: number;
  elapsed_days: number;
  scheduled_days: number;
  response_ms: number;
  used_hint: boolean;
  is_correct: boolean;
  reviewed_at: string;
}

export interface BookmarkRecord {
  target_type: 'entry' | 'sense' | 'sentence' | 'drill' | 'passage';
  target_id: string;
  note?: string;
  created_at: string;
}

export interface UserSettings {
  id: 'user';
  themeStyle: ThemeStyle;
  colorMode: ColorMode;
  activeWordbookId: string;
  ttsRate: number;
  dailyNewLimit: number;
  dailyReviewLimit: number;
  enableFuzz: boolean;
  autoPlayTts: boolean;
  examGoal?: ExamGoal | null;
  showFsrsRatingBar?: boolean;
  dailyMixedExamPerMode?: number;
  mixedSessionModules?: MixedSessionModule[];
  examScopes?: ExamScopesMap;
  privacyAcceptedVersion?: number;
}

export interface BackupSettingsPayload {
  themeStyle: ThemeStyle;
  colorMode: ColorMode;
  activeWordbookId: string;
  ttsRate: number;
  dailyNewLimit: number;
  dailyReviewLimit: number;
  enableFuzz?: boolean;
  autoPlayTts?: boolean;
  examGoal?: ExamGoal | null;
  showFsrsRatingBar?: boolean;
  dailyMixedExamPerMode?: number;
  mixedSessionModules?: MixedSessionModule[];
  examScopes?: ExamScopesMap;
  privacyAcceptedVersion?: number;
}

export interface BackupV1 {
  schema_version: 1;
  exported_at: string;
  client_platform: 'web' | 'android';
  client_version?: string;
  fsrs_config_version: string;
  settings: BackupSettingsPayload;
  sense_states: Array<Omit<SenseFsrsState, 'learning_steps'> & { learning_steps?: number }>;
  drill_states: Array<Omit<DrillFsrsState, 'learning_steps'> & { learning_steps?: number }>;
  review_logs: ReviewLogRecord[];
  bookmarks: Array<BookmarkRecord | string>;
  read_passages?: string[];
  installed_packs: InstalledPack[];
}
