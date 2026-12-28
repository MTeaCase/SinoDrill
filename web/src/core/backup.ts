import { DEFAULT_USER_SETTINGS, ensureDefaultSettings, type SinoDrillDB } from '@/db/schema';
import type {
  BackupV1,
  BookmarkRecord,
  DrillFsrsState,
  FsrsStateString,
  InstalledPack,
  ReviewLogExerciseMode,
  ReviewLogRecord,
  SenseFsrsState,
  UserSettings,
} from '@/types/contracts';
import { getReadPassageIds, setReadPassageIds } from './badges';
import { FSRS_CONFIG_VERSION } from './fsrs';

export type BackupImportMode = 'smart_merge' | 'replace_all';

const ACCEPTED_FSRS_VERSIONS = new Set([
  FSRS_CONFIG_VERSION,
  'fsrs-6-v1',
  'fsrs-6-v2-daily',
  'fsrs-6-default-v1',
]);

export interface ParsedBackupResult {
  backup: BackupV1;
  normalizedSenseStates: SenseFsrsState[];
  normalizedDrillStates: DrillFsrsState[];
  normalizedReviewLogs: ReviewLogRecord[];
  normalizedBookmarks: BookmarkRecord[];
  normalizedInstalledPacks: InstalledPack[];
  normalizedReadPassages?: string[];
}

const VALID_BOOKMARK_TYPES = new Set<BookmarkRecord['target_type']>([
  'entry',
  'sense',
  'sentence',
  'drill',
  'passage',
]);

const VALID_FSRS_STATES = new Set<FsrsStateString>(['New', 'Learning', 'Review', 'Relearning']);

const VALID_REVIEW_MODES = new Set<ReviewLogExerciseMode>([
  'context_choice',
  'same_char_compare',
  'grammar_drill',
  'punctuation_drill',
  'dictation_drill',
  'translation_drill',
  'culture_drill',
  'study_learn',
]);

const PACK_ID_RE = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value);
}

function isValidDateString(value: unknown): value is string {
  if (typeof value !== 'string' || !value.trim()) return false;
  return Number.isFinite(Date.parse(value));
}

function isNonNegativeNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0;
}

function isDifficultyNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0 && value <= 10;
}

function isNonNegativeInt(value: unknown): value is number {
  return typeof value === 'number' && Number.isInteger(value) && value >= 0;
}

function assertFsrsFields(record: Record<string, unknown>, label: string): void {
  if (typeof record.state !== 'string' || !VALID_FSRS_STATES.has(record.state as FsrsStateString)) {
    throw new Error(`备份文件中${label}复习状态无效`);
  }
  if (!isValidDateString(record.due)) {
    throw new Error(`备份文件中${label}到期时间格式无效`);
  }
  if (!isNonNegativeNumber(record.stability)) {
    throw new Error(`备份文件中${label}记忆稳定性数值无效`);
  }
  if (!isDifficultyNumber(record.difficulty)) {
    throw new Error(`备份文件中${label}难度数值无效`);
  }
  if (!isNonNegativeNumber(record.elapsed_days)) {
    throw new Error(`备份文件中${label}间隔天数无效`);
  }
  if (!isNonNegativeNumber(record.scheduled_days)) {
    throw new Error(`备份文件中${label}计划天数无效`);
  }
  if (record.learning_steps !== undefined && !isNonNegativeInt(record.learning_steps)) {
    throw new Error(`备份文件中${label}学习步数无效`);
  }
  if (!isNonNegativeInt(record.reps)) {
    throw new Error(`备份文件中${label}复习次数无效`);
  }
  if (!isNonNegativeInt(record.lapses)) {
    throw new Error(`备份文件中${label}遗忘次数无效`);
  }
  if (
    record.last_review !== undefined &&
    record.last_review !== null &&
    !isValidDateString(record.last_review)
  ) {
    throw new Error(`备份文件中${label}最近复习时间格式无效`);
  }
}

export function validateAndNormalizeBackup(raw: unknown): ParsedBackupResult {
  if (!isPlainObject(raw)) {
    throw new Error('备份文件格式无效，请选择正确的备份文件');
  }
  const data = raw as Partial<BackupV1>;
  if (data.schema_version !== 1) {
    throw new Error(`不支持的备份文件版本：${String(data.schema_version)}`);
  }
  if (data.exported_at !== undefined && !isValidDateString(data.exported_at)) {
    throw new Error('备份文件导出时间格式无效');
  }
  if (!data.fsrs_config_version || !ACCEPTED_FSRS_VERSIONS.has(data.fsrs_config_version)) {
    throw new Error(`不兼容的复习计划配置版本：${String(data.fsrs_config_version)}`);
  }
  if (!isPlainObject(data.settings)) {
    throw new Error('备份文件缺少设置信息');
  }
  if (data.settings.themeStyle !== undefined && data.settings.themeStyle !== 'paper' && data.settings.themeStyle !== 'minimal') {
    throw new Error('备份文件中的主题风格设置无效');
  }
  if (
    data.settings.colorMode !== undefined &&
    data.settings.colorMode !== 'light' &&
    data.settings.colorMode !== 'dark' &&
    data.settings.colorMode !== 'system'
  ) {
    throw new Error('备份文件中的明暗模式设置无效');
  }
  if (
    data.settings.ttsRate !== undefined &&
    (typeof data.settings.ttsRate !== 'number' ||
      !Number.isFinite(data.settings.ttsRate) ||
      data.settings.ttsRate < 0.5 ||
      data.settings.ttsRate > 1.5)
  ) {
    throw new Error('备份文件中的朗读语速设置无效');
  }
  if (
    data.settings.dailyNewLimit !== undefined &&
    (!isNonNegativeInt(data.settings.dailyNewLimit) || data.settings.dailyNewLimit > 200)
  ) {
    throw new Error('备份文件中的每日新学上限设置无效');
  }
  if (
    data.settings.dailyReviewLimit !== undefined &&
    (!isNonNegativeInt(data.settings.dailyReviewLimit) ||
      data.settings.dailyReviewLimit < 1 ||
      data.settings.dailyReviewLimit > 500)
  ) {
    throw new Error('备份文件中的每日复习上限设置无效');
  }
  if (!Array.isArray(data.sense_states) || !Array.isArray(data.drill_states) || !Array.isArray(data.review_logs)) {
    throw new Error('备份文件缺少学习进度记录');
  }
  if (data.bookmarks !== undefined && !Array.isArray(data.bookmarks)) {
    throw new Error('备份文件中的收藏记录格式无效');
  }
  if (data.read_passages !== undefined && !Array.isArray(data.read_passages)) {
    throw new Error('备份文件中的课文阅读记录格式无效');
  }
  if (data.installed_packs !== undefined && !Array.isArray(data.installed_packs)) {
    throw new Error('备份文件中的已安装资源包记录格式无效');
  }

  const fallbackCreatedAt =
    data.exported_at && isValidDateString(data.exported_at)
      ? data.exported_at
      : new Date().toISOString();

  const normalizedSenseStates: SenseFsrsState[] = data.sense_states.map((s, idx) => {
    if (!isPlainObject(s) || typeof s.sense_id !== 'string' || !s.sense_id.trim()) {
      throw new Error(`备份文件中第 ${idx + 1} 条义项进度格式无效`);
    }
    if (typeof s.state !== 'string' || typeof s.due !== 'string') {
      throw new Error(`备份文件中第 ${idx + 1} 条义项进度缺少状态或到期时间`);
    }
    assertFsrsFields(s, `第 ${idx + 1} 条义项进度`);
    if (s.recent_sentence_ids !== undefined && !Array.isArray(s.recent_sentence_ids)) {
      throw new Error(`备份文件中第 ${idx + 1} 条义项例句记录格式无效`);
    }
    const recentIds = Array.isArray(s.recent_sentence_ids)
      ? s.recent_sentence_ids.map((id) => {
          if (typeof id !== 'string' || !id.trim()) {
            throw new Error(`备份文件中第 ${idx + 1} 条义项例句记录包含无效编号`);
          }
          return id;
        })
      : [];
    return {
      sense_id: s.sense_id as string,
      state: s.state as FsrsStateString,
      due: s.due as string,
      stability: s.stability as number,
      difficulty: s.difficulty as number,
      elapsed_days: s.elapsed_days as number,
      scheduled_days: s.scheduled_days as number,
      learning_steps: (s.learning_steps as number | undefined) ?? 0,
      reps: s.reps as number,
      lapses: s.lapses as number,
      last_review: (s.last_review as string | null | undefined) ?? null,
      recent_sentence_ids: recentIds.slice(0, 10),
    };
  });

  const normalizedDrillStates: DrillFsrsState[] = data.drill_states.map((d, idx) => {
    if (!isPlainObject(d) || typeof d.drill_id !== 'string' || !d.drill_id.trim()) {
      throw new Error(`备份文件中第 ${idx + 1} 条专项题进度格式无效`);
    }
    if (typeof d.state !== 'string' || typeof d.due !== 'string') {
      throw new Error(`备份文件中第 ${idx + 1} 条专项题进度缺少状态或到期时间`);
    }
    assertFsrsFields(d, `第 ${idx + 1} 条专项题进度`);
    return {
      drill_id: d.drill_id as string,
      state: d.state as FsrsStateString,
      due: d.due as string,
      stability: d.stability as number,
      difficulty: d.difficulty as number,
      elapsed_days: d.elapsed_days as number,
      scheduled_days: d.scheduled_days as number,
      learning_steps: (d.learning_steps as number | undefined) ?? 0,
      reps: d.reps as number,
      lapses: d.lapses as number,
      last_review: (d.last_review as string | null | undefined) ?? null,
    };
  });

  const normalizedReviewLogs: ReviewLogRecord[] = data.review_logs.map((l, i) => {
    if (
      !isPlainObject(l) ||
      typeof l.log_id !== 'string' ||
      !l.log_id.trim() ||
      typeof l.target_id !== 'string' ||
      !l.target_id.trim() ||
      !isValidDateString(l.reviewed_at)
    ) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录格式无效`);
    }
    if (l.target_type !== undefined && l.target_type !== 'sense' && l.target_type !== 'drill') {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录目标类型无效`);
    }
    if (
      l.exercise_mode !== undefined &&
      (typeof l.exercise_mode !== 'string' ||
        !VALID_REVIEW_MODES.has(l.exercise_mode as ReviewLogExerciseMode))
    ) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录题型无效`);
    }
    if (l.rating !== undefined && l.rating !== 1 && l.rating !== 2 && l.rating !== 3 && l.rating !== 4) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录评分无效`);
    }
    if (
      l.state_before !== undefined &&
      (typeof l.state_before !== 'string' ||
        !VALID_FSRS_STATES.has(l.state_before as FsrsStateString))
    ) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录初始状态无效`);
    }
    if (l.due_before !== undefined && !isValidDateString(l.due_before)) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录原到期时间无效`);
    }
    if (l.stability_before !== undefined && !isNonNegativeNumber(l.stability_before)) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录稳定性数值无效`);
    }
    if (l.difficulty_before !== undefined && !isDifficultyNumber(l.difficulty_before)) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录难度数值无效`);
    }
    if (l.elapsed_days !== undefined && !isNonNegativeNumber(l.elapsed_days)) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录间隔天数无效`);
    }
    if (l.scheduled_days !== undefined && !isNonNegativeNumber(l.scheduled_days)) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录计划天数无效`);
    }
    if (l.response_ms !== undefined && !isNonNegativeNumber(l.response_ms)) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录作答耗时无效`);
    }
    return l as unknown as ReviewLogRecord;
  });

  const normalizedBookmarks: BookmarkRecord[] = (data.bookmarks ?? []).map((b, idx) => {
    if (typeof b === 'string') {
      if (!b.trim()) {
        throw new Error(`备份文件中第 ${idx + 1} 条收藏记录无效`);
      }
      const targetType = b.startsWith('s_')
        ? 'sense'
        : b.startsWith('sent_')
          ? 'sentence'
          : b.startsWith('d_')
            ? 'drill'
            : b.startsWith('p_')
              ? 'passage'
              : 'entry';
      return {
        target_type: targetType,
        target_id: b,
        created_at: fallbackCreatedAt,
      };
    }
    if (
      !isPlainObject(b) ||
      !VALID_BOOKMARK_TYPES.has(b.target_type as BookmarkRecord['target_type']) ||
      typeof b.target_id !== 'string' ||
      !b.target_id.trim()
    ) {
      throw new Error(`备份文件中第 ${idx + 1} 条收藏记录格式无效`);
    }
    if (b.created_at !== undefined && !isValidDateString(b.created_at)) {
      throw new Error(`备份文件中第 ${idx + 1} 条收藏记录时间格式无效`);
    }
    return {
      target_type: b.target_type as BookmarkRecord['target_type'],
      target_id: b.target_id as string,
      note: typeof b.note === 'string' ? b.note : undefined,
      created_at: (b.created_at as string | undefined) || fallbackCreatedAt,
    };
  });

  const normalizedInstalledPacks: InstalledPack[] = (data.installed_packs ?? []).map((p, idx) => {
    if (
      !isPlainObject(p) ||
      typeof p.pack_id !== 'string' ||
      !PACK_ID_RE.test(p.pack_id)
    ) {
      throw new Error(`备份文件中第 ${idx + 1} 条资源包记录缺少有效编号`);
    }
    if (typeof p.version !== 'string' || !p.version.trim()) {
      throw new Error(`备份文件中第 ${idx + 1} 条资源包记录版本号无效`);
    }
    if (!isValidDateString(p.installed_at)) {
      throw new Error(`备份文件中第 ${idx + 1} 条资源包记录安装时间格式无效`);
    }
    return {
      pack_id: p.pack_id,
      version: p.version.trim(),
      installed_at: p.installed_at,
    };
  });

  const normalizedReadPassages =
    data.read_passages !== undefined
      ? Array.from(
          new Set(
            data.read_passages.map((id, idx) => {
              if (typeof id !== 'string' || !id.trim()) {
                throw new Error(`备份文件中第 ${idx + 1} 条课文阅读记录无效`);
              }
              return id;
            })
          )
        )
      : undefined;

  return {
    backup: data as BackupV1,
    normalizedSenseStates,
    normalizedDrillStates,
    normalizedReviewLogs,
    normalizedBookmarks,
    normalizedInstalledPacks,
    normalizedReadPassages,
  };
}

/**
 * Deduplicates and lexicographically sorts `read_passages` IDs for deterministic union merge.
 */
export function mergeReadPassageIds(localIds: string[], remoteIds: string[]): string[] {
  return Array.from(new Set([...localIds, ...remoteIds])).sort();
}

export async function exportBackup(database: SinoDrillDB): Promise<BackupV1> {
  const settings = await ensureDefaultSettings(database);
  const [sense_states, drill_states, review_logs, bookmarks, installed_packs] = await Promise.all([
    database.sense_states.toArray(),
    database.drill_states.toArray(),
    database.review_logs.toArray(),
    database.bookmarks.toArray(),
    database.installed_packs.toArray(),
  ]);

  const readPassages = mergeReadPassageIds(getReadPassageIds(), []);
  return {
    schema_version: 1,
    exported_at: new Date().toISOString(),
    client_platform: 'web',
    client_version: typeof __APP_VERSION__ === 'string' ? __APP_VERSION__ : '1.3.8',
    fsrs_config_version: FSRS_CONFIG_VERSION,
    settings: {
      themeStyle: settings.themeStyle,
      colorMode: settings.colorMode,
      activeWordbookId: settings.activeWordbookId,
      ttsRate: settings.ttsRate,
      dailyNewLimit: settings.dailyNewLimit,
      dailyReviewLimit: settings.dailyReviewLimit,
      enableFuzz: settings.enableFuzz,
      autoPlayTts: settings.autoPlayTts,
      ...(settings.examGoal !== undefined ? { examGoal: settings.examGoal } : {}),
      ...(settings.showFsrsRatingBar !== undefined
        ? { showFsrsRatingBar: settings.showFsrsRatingBar }
        : {}),
      ...(settings.dailyMixedExamPerMode !== undefined
        ? { dailyMixedExamPerMode: settings.dailyMixedExamPerMode }
        : {}),
      ...(settings.mixedSessionModules !== undefined
        ? { mixedSessionModules: settings.mixedSessionModules }
        : {}),
      ...(settings.examScopes !== undefined ? { examScopes: settings.examScopes } : {}),
      ...(settings.privacyAcceptedVersion !== undefined
        ? { privacyAcceptedVersion: settings.privacyAcceptedVersion }
        : {}),
    },
    sense_states,
    drill_states,
    review_logs,
    bookmarks,
    ...(readPassages.length > 0 ? { read_passages: readPassages } : {}),
    installed_packs,
  };
}

function pickWinningRecord<
  T extends { last_review: string | null; reps: number }
>(local: T | undefined, incoming: T): { winner: T; loser?: T } {
  if (!local) return { winner: incoming };
  const rawLocal = local.last_review ? new Date(local.last_review).getTime() : 0;
  const rawIncoming = incoming.last_review ? new Date(incoming.last_review).getTime() : 0;
  const tLocal = Number.isFinite(rawLocal) ? rawLocal : 0;
  const tIncoming = Number.isFinite(rawIncoming) ? rawIncoming : 0;
  if (tIncoming > tLocal) return { winner: incoming, loser: local };
  if (tIncoming < tLocal) return { winner: local, loser: incoming };
  if (incoming.reps >= local.reps) return { winner: incoming, loser: local };
  return { winner: local, loser: incoming };
}

export interface ImportBackupSummary {
  senseStatesCount: number;
  drillStatesCount: number;
  reviewLogsCount: number;
  bookmarksCount: number;
  missingPackIds: string[];
}

export async function importBackup(
  database: SinoDrillDB,
  raw: unknown,
  options: {
    mode?: BackupImportMode;
    overwriteSettings?: boolean;
  } = {}
): Promise<ImportBackupSummary> {
  const mode = options.mode ?? 'smart_merge';
  const overwriteSettings = options.overwriteSettings ?? mode === 'replace_all';
  const parsed = validateAndNormalizeBackup(raw);
  const {
    backup,
    normalizedSenseStates,
    normalizedDrillStates,
    normalizedReviewLogs,
    normalizedBookmarks,
    normalizedInstalledPacks,
    normalizedReadPassages,
  } = parsed;

  // Compute missingPackIds BEFORE opening any write transaction so validation or read errors never mutate DB
  const localPacks: InstalledPack[] = await database.installed_packs.toArray();
  const localPackIds = new Set(localPacks.map((p) => p.pack_id));
  const missingPackIds = normalizedInstalledPacks
    .map((p) => p.pack_id)
    .filter((id) => !localPackIds.has(id));

  await database.transaction(
    'rw',
    [
      database.settings,
      database.sense_states,
      database.drill_states,
      database.review_logs,
      database.bookmarks,
    ],
    async () => {
      if (mode === 'replace_all') {
        await Promise.all([
          database.sense_states.clear(),
          database.drill_states.clear(),
          database.review_logs.clear(),
          database.bookmarks.clear(),
        ]);

        if (normalizedSenseStates.length) await database.sense_states.bulkPut(normalizedSenseStates);
        if (normalizedDrillStates.length) await database.drill_states.bulkPut(normalizedDrillStates);
        if (normalizedReviewLogs.length) await database.review_logs.bulkPut(normalizedReviewLogs);
        if (normalizedBookmarks.length) await database.bookmarks.bulkPut(normalizedBookmarks);
      } else {
        // Smart Merge
        const [existingSenses, existingDrills, existingBookmarks] = await Promise.all([
          database.sense_states.toArray(),
          database.drill_states.toArray(),
          database.bookmarks.toArray(),
        ]);

        const localSenseMap = new Map(existingSenses.map((s) => [s.sense_id, s]));
        const mergedSenses: SenseFsrsState[] = [];
        for (const inc of normalizedSenseStates) {
          const local = localSenseMap.get(inc.sense_id);
          const { winner, loser } = pickWinningRecord(local, inc);
          const mergedRecent = [...winner.recent_sentence_ids];
          if (loser) {
            for (const sid of loser.recent_sentence_ids) {
              if (mergedRecent.length >= 10) break;
              if (!mergedRecent.includes(sid)) mergedRecent.push(sid);
            }
          }
          mergedSenses.push({
            ...winner,
            recent_sentence_ids: mergedRecent.slice(0, 10),
          });
        }
        if (mergedSenses.length) await database.sense_states.bulkPut(mergedSenses);

        const localDrillMap = new Map(existingDrills.map((d) => [d.drill_id, d]));
        const mergedDrills: DrillFsrsState[] = [];
        for (const inc of normalizedDrillStates) {
          const { winner } = pickWinningRecord(localDrillMap.get(inc.drill_id), inc);
          mergedDrills.push(winner);
        }
        if (mergedDrills.length) await database.drill_states.bulkPut(mergedDrills);

        // Union review_logs by log_id
        if (normalizedReviewLogs.length) {
          await database.review_logs.bulkPut(normalizedReviewLogs);
        }

        // Deduplicate bookmarks by [target_type, target_id], keeping newer created_at
        const localBmMap = new Map(
          existingBookmarks.map((b) => [`${b.target_type}:${b.target_id}`, b])
        );
        const mergedBookmarks: BookmarkRecord[] = [];
        for (const inc of normalizedBookmarks) {
          const key = `${inc.target_type}:${inc.target_id}`;
          const local = localBmMap.get(key);
          if (!local || new Date(inc.created_at).getTime() >= new Date(local.created_at).getTime()) {
            mergedBookmarks.push(inc);
          }
        }
        if (mergedBookmarks.length) await database.bookmarks.bulkPut(mergedBookmarks);
      }

      const currentSettings = (await database.settings.get('user')) ?? { ...DEFAULT_USER_SETTINGS };
      if (overwriteSettings) {
        const nextSettings: UserSettings = {
          id: 'user',
          themeStyle: backup.settings.themeStyle,
          colorMode: backup.settings.colorMode,
          activeWordbookId: backup.settings.activeWordbookId,
          ttsRate: backup.settings.ttsRate,
          dailyNewLimit: backup.settings.dailyNewLimit,
          dailyReviewLimit: backup.settings.dailyReviewLimit,
          enableFuzz: backup.settings.enableFuzz ?? currentSettings.enableFuzz,
          autoPlayTts: backup.settings.autoPlayTts ?? currentSettings.autoPlayTts,
          ...(backup.settings.examGoal !== undefined
            ? { examGoal: backup.settings.examGoal }
            : currentSettings.examGoal !== undefined
              ? { examGoal: currentSettings.examGoal }
              : {}),
          showFsrsRatingBar:
            backup.settings.showFsrsRatingBar ?? currentSettings.showFsrsRatingBar ?? false,
          dailyMixedExamPerMode:
            backup.settings.dailyMixedExamPerMode ?? currentSettings.dailyMixedExamPerMode ?? 3,
          mixedSessionModules:
            backup.settings.mixedSessionModules ??
            currentSettings.mixedSessionModules ?? ['vocab_core'],
          examScopes: backup.settings.examScopes ?? currentSettings.examScopes ?? {},
          privacyAcceptedVersion:
            backup.settings.privacyAcceptedVersion ??
            currentSettings.privacyAcceptedVersion ??
            0,
        };
        await database.settings.put(nextSettings);
      } else {
        await database.settings.put(currentSettings);
      }
    }
  );

  // Only mutate localStorage read_passages after the IndexedDB transaction commits cleanly
  if (mode === 'replace_all') {
    setReadPassageIds(normalizedReadPassages ?? []);
  } else if (normalizedReadPassages !== undefined) {
    const merged = mergeReadPassageIds(getReadPassageIds(), normalizedReadPassages);
    setReadPassageIds(merged);
  }

  const [senseStatesCount, drillStatesCount, reviewLogsCount, bookmarksCount] = await Promise.all([
    database.sense_states.count(),
    database.drill_states.count(),
    database.review_logs.count(),
    database.bookmarks.count(),
  ]);

  return {
    senseStatesCount,
    drillStatesCount,
    reviewLogsCount,
    bookmarksCount,
    missingPackIds,
  };
}
