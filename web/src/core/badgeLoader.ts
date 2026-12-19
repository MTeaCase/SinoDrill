import type { SinoDrillDB } from '@/db/schema';
import { computeMaxStreakDays, getReadPassageIds, type BadgeMetrics } from './badges';
import { isMastered } from './fsrs';
import { evaluateMistakeStatus } from './mistakesAndCountdown';
import type { ReviewLogRecord } from '@/types/contracts';

export type { BadgeMetrics };

/**
 * Computes all 7 deterministic offline badge metrics directly from Dexie tables
 * (`review_logs`, `sense_states`, `drill_states`, `bookmarks`, and local reading history).
 */
export async function computeBadgeMetricsFromState(
  database: SinoDrillDB
): Promise<BadgeMetrics> {
  const [reviewLogs, senseStates, drillStates, bookmarks, coreEntries] = await Promise.all([
    database.review_logs.toArray(),
    database.sense_states.toArray(),
    database.drill_states.toArray(),
    database.bookmarks.toArray(),
    database.entries.toArray(),
  ]);

  const max_streak_days = computeMaxStreakDays(reviewLogs);

  // Core curriculum sense IDs (wordbook_ids.length > 0)
  const coreSenseIdSet = new Set<string>();
  for (const e of coreEntries) {
    if (!e.wordbook_ids || e.wordbook_ids.length === 0) continue;
    for (const s of e.senses) {
      coreSenseIdSet.add(s.sense_id);
    }
  }

  let mastered_core_senses = 0;
  for (const st of senseStates) {
    if (coreSenseIdSet.has(st.sense_id) && isMastered(st.state, st.stability)) {
      mastered_core_senses += 1;
    }
  }

  const engagedPassageSet = new Set<string>(getReadPassageIds());
  for (const bm of bookmarks) {
    if (bm.target_type === 'passage') {
      engagedPassageSet.add(bm.target_id);
    }
  }
  const engaged_passages = engagedPassageSet.size;

  // Resolved mistakes excluding study_learn logs
  const logsByKey = new Map<string, ReviewLogRecord[]>();
  for (const log of reviewLogs) {
    if (log.exercise_mode === 'study_learn') continue;
    const key = `${log.target_type}:${log.target_id}`;
    const arr = logsByKey.get(key) ?? [];
    arr.push(log);
    logsByKey.set(key, arr);
  }
  const allKeys = new Set<string>(logsByKey.keys());
  const senseMap = new Map(senseStates.map((s) => [s.sense_id, s]));
  const drillMap = new Map(drillStates.map((d) => [d.drill_id, d]));
  for (const s of senseStates) allKeys.add(`sense:${s.sense_id}`);
  for (const d of drillStates) allKeys.add(`drill:${d.drill_id}`);

  let resolved_mistakes = 0;
  for (const key of allKeys) {
    const colonIdx = key.indexOf(':');
    const targetType = key.slice(0, colonIdx);
    const targetId = key.slice(colonIdx + 1);
    const lapses =
      targetType === 'sense'
        ? senseMap.get(targetId)?.lapses ?? 0
        : drillMap.get(targetId)?.lapses ?? 0;
    const res = evaluateMistakeStatus(lapses, logsByKey.get(key) ?? []);
    if (res.status === 'resolved') {
      resolved_mistakes += 1;
    }
  }

  let mastered_punctuation_drills = 0;
  let mastered_dictation_drills = 0;
  let mastered_translation_and_culture_drills = 0;

  for (const st of drillStates) {
    if (!isMastered(st.state, st.stability)) continue;
    if (st.drill_id.startsWith('d_punct_')) {
      mastered_punctuation_drills += 1;
    } else if (st.drill_id.startsWith('d_dict_')) {
      mastered_dictation_drills += 1;
    } else if (st.drill_id.startsWith('d_trans_') || st.drill_id.startsWith('d_cult_')) {
      mastered_translation_and_culture_drills += 1;
    }
  }

  return {
    max_streak_days,
    mastered_core_senses,
    engaged_passages,
    resolved_mistakes,
    mastered_punctuation_drills,
    mastered_dictation_drills,
    mastered_translation_and_culture_drills,
  };
}
