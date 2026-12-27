import { DEFAULT_USER_SETTINGS, ensureDefaultSettings, type SinoDrillDB } from '@/db/schema';
import type {
  BackupV1,
  BookmarkRecord,
  DrillFsrsState,
  InstalledPack,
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
  normalizedBookmarks: BookmarkRecord[];
  normalizedReadPassages?: string[];
}

const VALID_BOOKMARK_TYPES = new Set<BookmarkRecord['target_type']>([
  'entry',
  'sense',
  'sentence',
  'drill',
  'passage',
]);

export function validateAndNormalizeBackup(raw: unknown): ParsedBackupResult {
  if (!raw || typeof raw !== 'object') {
    throw new Error('备份文件格式无效，请选择正确的备份文件');
  }
  const data = raw as Partial<BackupV1>;
  if (data.schema_version !== 1) {
    throw new Error(`不支持的备份文件版本：${String(data.schema_version)}`);
  }
  if (!data.fsrs_config_version || !ACCEPTED_FSRS_VERSIONS.has(data.fsrs_config_version)) {
    throw new Error(`不兼容的复习计划配置版本：${String(data.fsrs_config_version)}`);
  }
  if (!data.settings || typeof data.settings !== 'object') {
    throw new Error('备份文件缺少设置信息');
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

  const fallbackCreatedAt = data.exported_at || new Date().toISOString();

  const normalizedSenseStates: SenseFsrsState[] = data.sense_states.map((s, idx) => {
    if (!s || typeof s !== 'object' || typeof s.sense_id !== 'string' || !s.sense_id.trim()) {
      throw new Error(`备份文件中第 ${idx + 1} 条义项进度格式无效`);
    }
    if (typeof s.state !== 'string' || typeof s.due !== 'string') {
      throw new Error(`备份文件中第 ${idx + 1} 条义项进度缺少状态或到期时间`);
    }
    return {
      sense_id: s.sense_id,
      state: s.state,
      due: s.due,
      stability: s.stability,
      difficulty: s.difficulty,
      elapsed_days: s.elapsed_days,
      scheduled_days: s.scheduled_days,
      learning_steps: s.learning_steps ?? 0,
      reps: s.reps,
      lapses: s.lapses,
      last_review: s.last_review ?? null,
      recent_sentence_ids: Array.isArray(s.recent_sentence_ids)
        ? s.recent_sentence_ids.filter((id): id is string => typeof id === 'string').slice(0, 10)
        : [],
    };
  });

  const normalizedDrillStates: DrillFsrsState[] = data.drill_states.map((d, idx) => {
    if (!d || typeof d !== 'object' || typeof d.drill_id !== 'string' || !d.drill_id.trim()) {
      throw new Error(`备份文件中第 ${idx + 1} 条专项题进度格式无效`);
    }
    if (typeof d.state !== 'string' || typeof d.due !== 'string') {
      throw new Error(`备份文件中第 ${idx + 1} 条专项题进度缺少状态或到期时间`);
    }
    return {
      drill_id: d.drill_id,
      state: d.state,
      due: d.due,
      stability: d.stability,
      difficulty: d.difficulty,
      elapsed_days: d.elapsed_days,
      scheduled_days: d.scheduled_days,
      learning_steps: d.learning_steps ?? 0,
      reps: d.reps,
      lapses: d.lapses,
      last_review: d.last_review ?? null,
    };
  });

  for (let i = 0; i < data.review_logs.length; i += 1) {
    const l = data.review_logs[i];
    if (
      !l ||
      typeof l !== 'object' ||
      typeof l.log_id !== 'string' ||
      !l.log_id.trim() ||
      typeof l.target_id !== 'string' ||
      !l.target_id.trim() ||
      typeof l.reviewed_at !== 'string'
    ) {
      throw new Error(`备份文件中第 ${i + 1} 条复习记录格式无效`);
    }
  }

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
      !b ||
      typeof b !== 'object' ||
      !VALID_BOOKMARK_TYPES.has(b.target_type) ||
      typeof b.target_id !== 'string' ||
      !b.target_id.trim()
    ) {
      throw new Error(`备份文件中第 ${idx + 1} 条收藏记录格式无效`);
    }
    return {
      target_type: b.target_type,
      target_id: b.target_id,
      note: b.note,
      created_at: b.created_at || fallbackCreatedAt,
    };
  });

  const normalizedReadPassages =
    data.read_passages !== undefined
      ? Array.from(
          new Set(
            data.read_passages.filter(
              (id): id is string => typeof id === 'string' && id.trim().length > 0
            )
          )
        )
      : undefined;

  return {
    backup: data as BackupV1,
    normalizedSenseStates,
    normalizedDrillStates,
    normalizedBookmarks,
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
    client_version: typeof __APP_VERSION__ === 'string' ? __APP_VERSION__ : '1.3.5',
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
    normalizedBookmarks,
    normalizedReadPassages,
  } = parsed;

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
        if (backup.review_logs.length) await database.review_logs.bulkPut(backup.review_logs);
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
        if (backup.review_logs.length) {
          const logs: ReviewLogRecord[] = backup.review_logs;
          await database.review_logs.bulkPut(logs);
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

  const localPacks: InstalledPack[] = await database.installed_packs.toArray();
  if (mode === 'replace_all') {
    setReadPassageIds(normalizedReadPassages ?? []);
  } else if (normalizedReadPassages !== undefined) {
    const merged = mergeReadPassageIds(getReadPassageIds(), normalizedReadPassages);
    setReadPassageIds(merged);
  }
  const localPackIds = new Set(localPacks.map((p) => p.pack_id));
  const missingPackIds = (backup.installed_packs ?? [])
    .map((p) => p.pack_id)
    .filter((id) => !localPackIds.has(id));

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
