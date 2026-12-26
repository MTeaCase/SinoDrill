import Dexie, { type Table } from 'dexie';
import type {
  BookmarkRecord,
  CultureDrill,
  DictationDrill,
  DrillFsrsState,
  Entry,
  GrammarDrill,
  InstalledPack,
  InstalledShard,
  LexiconIndexRecord,
  Passage,
  PunctuationDrill,
  ReviewLogRecord,
  SealGlyph,
  Sense,
  SenseFsrsState,
  Sentence,
  TranslationDrill,
  UserSettings,
  Wordbook,
} from '@/types/contracts';

export const DEFAULT_USER_SETTINGS: UserSettings = {
  id: 'user',
  themeStyle: 'paper',
  colorMode: 'system',
  activeWordbookId: 'wb_gk_120_shici',
  ttsRate: 0.88,
  dailyNewLimit: 15,
  dailyReviewLimit: 80,
  enableFuzz: false,
  autoPlayTts: false,
  showFsrsRatingBar: false,
  dailyMixedExamPerMode: 3,
  mixedSessionModules: ['vocab_core'],
  examScopes: {},
  privacyAcceptedVersion: 0,
};

export class SinoDrillDB extends Dexie {
  // Content tables (pack-owned, wiped/updated per pack_id)
  wordbooks!: Table<Wordbook, string>;
  entries!: Table<Entry, string>;
  senses!: Table<Sense, string>;
  sentences!: Table<Sentence, string>;
  grammar_drills!: Table<GrammarDrill, string>;
  passages!: Table<Passage, string>;
  seal_glyphs!: Table<SealGlyph, string>;
  punctuation_drills!: Table<PunctuationDrill, string>;
  dictation_drills!: Table<DictationDrill, string>;
  translation_drills!: Table<TranslationDrill, string>;
  culture_drills!: Table<CultureDrill, string>;
  lexicon_index!: Table<LexiconIndexRecord, string>;
  installed_packs!: Table<InstalledPack, string>;
  installed_shards!: Table<InstalledShard, [string, string]>;

  // User state tables (NO foreign keys to content tables so orphan progress is preserved)
  sense_states!: Table<SenseFsrsState, string>;
  drill_states!: Table<DrillFsrsState, string>;
  review_logs!: Table<ReviewLogRecord, string>;
  bookmarks!: Table<BookmarkRecord, [BookmarkRecord['target_type'], string]>;
  settings!: Table<UserSettings, string>;

  constructor(name = 'sinodrill-db') {
    super(name);
    this.version(1).stores({
      wordbooks: 'wordbook_id, pack_id, stage, kind, textbook_volume, order',
      entries: 'entry_id, pack_id, char, category, *stage_tags, *wordbook_ids',
      senses: 'sense_id, entry_id, branch_id, pack_id, pos, conflict_group, *stage_tags',
      sentences: 'sentence_id, sense_id, entry_id, pack_id, [sense_id+verified], *stage_tags',
      grammar_drills: 'drill_id, pack_id, drill_type, sub_type, entry_id, *stage_tags',
      passages: 'passage_id, pack_id, textbook_volume, stage',
      seal_glyphs: 'glyph_key, pack_id, char, trad_form',
      installed_packs: 'pack_id',
      installed_shards: '[pack_id+file], pack_id, sha256',

      sense_states: 'sense_id, state, due, [state+due]',
      drill_states: 'drill_id, state, due, [state+due]',
      review_logs: 'log_id, target_id, target_type, reviewed_at',
      bookmarks: '[target_type+target_id], target_type, created_at',
      settings: 'id',
    });

    this.version(2).stores({
      wordbooks: 'wordbook_id, pack_id, stage, kind, textbook_volume, order',
      entries: 'entry_id, pack_id, char, category, *stage_tags, *wordbook_ids',
      senses: 'sense_id, entry_id, branch_id, pack_id, pos, conflict_group, *stage_tags',
      sentences: 'sentence_id, sense_id, entry_id, pack_id, [sense_id+verified], *stage_tags',
      grammar_drills: 'drill_id, pack_id, drill_type, sub_type, entry_id, *stage_tags',
      passages: 'passage_id, pack_id, textbook_volume, stage',
      seal_glyphs: 'glyph_key, pack_id, char, trad_form',
      lexicon_index:
        'entry_id, pack_id, char, category, source_tier, has_textbook_align, *trad_forms, *pinyin_norm_tokens',
      installed_packs: 'pack_id',
      installed_shards: '[pack_id+file], pack_id, sha256',

      sense_states: 'sense_id, state, due, [state+due]',
      drill_states: 'drill_id, state, due, [state+due]',
      review_logs: 'log_id, target_id, target_type, reviewed_at',
      bookmarks: '[target_type+target_id], target_type, created_at',
      settings: 'id',
    });

    this.version(3).stores({
      wordbooks: 'wordbook_id, pack_id, stage, kind, textbook_volume, order',
      entries: 'entry_id, pack_id, char, category, *stage_tags, *wordbook_ids',
      senses: 'sense_id, entry_id, branch_id, pack_id, pos, conflict_group, *stage_tags',
      sentences: 'sentence_id, sense_id, entry_id, pack_id, [sense_id+verified], *stage_tags',
      grammar_drills: 'drill_id, pack_id, drill_type, sub_type, entry_id, *stage_tags',
      passages: 'passage_id, pack_id, textbook_volume, stage',
      seal_glyphs: 'glyph_key, pack_id, char, trad_form',
      punctuation_drills: 'drill_id, pack_id, difficulty, *stage_tags',
      dictation_drills: 'drill_id, pack_id, genre, difficulty, *stage_tags',
      lexicon_index:
        'entry_id, pack_id, char, category, source_tier, has_textbook_align, *trad_forms, *pinyin_norm_tokens',
      installed_packs: 'pack_id',
      installed_shards: '[pack_id+file], pack_id, sha256',

      sense_states: 'sense_id, state, due, [state+due]',
      drill_states: 'drill_id, state, due, [state+due]',
      review_logs: 'log_id, target_id, target_type, reviewed_at',
      bookmarks: '[target_type+target_id], target_type, created_at',
      settings: 'id',
    });

    this.version(4).stores({
      wordbooks: 'wordbook_id, pack_id, stage, kind, textbook_volume, order',
      entries: 'entry_id, pack_id, char, category, *stage_tags, *wordbook_ids',
      senses: 'sense_id, entry_id, branch_id, pack_id, pos, conflict_group, *stage_tags',
      sentences: 'sentence_id, sense_id, entry_id, pack_id, [sense_id+verified], *stage_tags',
      grammar_drills: 'drill_id, pack_id, drill_type, sub_type, entry_id, *stage_tags',
      passages: 'passage_id, pack_id, textbook_volume, stage',
      seal_glyphs: 'glyph_key, pack_id, char, trad_form',
      punctuation_drills: 'drill_id, pack_id, difficulty, *stage_tags',
      dictation_drills: 'drill_id, pack_id, genre, difficulty, *stage_tags',
      translation_drills: 'drill_id, pack_id, difficulty, *stage_tags',
      culture_drills: 'drill_id, pack_id, category, subtype, difficulty, *stage_tags',
      lexicon_index:
        'entry_id, pack_id, char, category, source_tier, has_textbook_align, *trad_forms, *pinyin_norm_tokens',
      installed_packs: 'pack_id',
      installed_shards: '[pack_id+file], pack_id, sha256',

      sense_states: 'sense_id, state, due, [state+due]',
      drill_states: 'drill_id, state, due, [state+due]',
      review_logs: 'log_id, target_id, target_type, reviewed_at',
      bookmarks: '[target_type+target_id], target_type, created_at',
      settings: 'id',
    });
  }
}

export const db = new SinoDrillDB();

export async function ensureDefaultSettings(database: SinoDrillDB = db): Promise<UserSettings> {
  const existing = await database.settings.get('user');
  if (existing) {
    return {
      ...DEFAULT_USER_SETTINGS,
      ...existing,
      examScopes: existing.examScopes ?? {},
      mixedSessionModules: existing.mixedSessionModules ?? [...DEFAULT_USER_SETTINGS.mixedSessionModules!],
    };
  }
  await database.settings.put({ ...DEFAULT_USER_SETTINGS });
  return { ...DEFAULT_USER_SETTINGS };
}

/**
 * Safely merges a partial patch into the `'user'` settings record, initializing defaults first
 * if the record does not yet exist (avoiding silent no-ops from `db.settings.update`).
 */
export async function updateUserSettings(
  patch: Partial<Omit<UserSettings, 'id'>>,
  database: SinoDrillDB = db
): Promise<UserSettings> {
  const current = await ensureDefaultSettings(database);
  const next: UserSettings = {
    ...current,
    ...patch,
    id: 'user',
  };
  await database.settings.put(next);
  return next;
}
