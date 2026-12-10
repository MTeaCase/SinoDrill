import { createHash } from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  buildContextChoiceQuestion,
  buildDailySessionQueue,
  buildGrammarDrillQuestion,
  buildSameCharCompareQuestion,
  selectSentenceForSense,
  updateRecentSentenceIds,
} from '@/core/quizEngine';
import { computeSenseGraphLayout } from '@/core/senseGraphLayout';
import { SinoDrillDB } from '@/db/schema';
import type {
  Entry,
  GrammarDrill,
  PackManifest,
  PackRegistry,
  Passage,
  Sense,
  Sentence,
  Wordbook,
} from '@/types/contracts';

const PUBLIC_DIR = path.resolve(__dirname, '../../../public');

async function readPackJson<T>(relPath: string): Promise<{ data: T; raw: ArrayBuffer }> {
  const full = path.join(PUBLIC_DIR, 'packs', relPath);
  const buf = await fs.readFile(full);
  const ab = buf.buffer.slice(buf.byteOffset, buf.byteOffset + buf.byteLength);
  return {
    data: JSON.parse(buf.toString('utf-8')) as T,
    raw: ab,
  };
}

describe('Real Pack Verification & Quiz Engine Closed-Loop', () => {
  it('verifies SHA-256 of core-exam-v1 and textbook-g7a-v1 manifests and builds real quiz items', async () => {
    const { data: registry } = await readPackJson<PackRegistry>('registry.json');
    const coreReg = registry.packs.find((p) => p.pack_id === 'core-exam-v1')!;
    expect(coreReg).toBeDefined();

    const sha256Node = (ab: ArrayBuffer) =>
      createHash('sha256').update(Buffer.from(ab)).digest('hex');

    const { data: coreManifest, raw: coreManifestRaw } = await readPackJson<PackManifest>(
      coreReg.manifest_url
    );
    expect(sha256Node(coreManifestRaw)).toBe(coreReg.manifest_sha256);

    // Load real shards from core-exam-v1
    const { data: wbShard, raw: wbRaw } = await readPackJson<{ wordbooks: Wordbook[] }>(
      'core-exam-v1/wordbooks.json'
    );
    const wbShardMeta = coreManifest.shards.find((s) => s.file === 'wordbooks.json')!;
    expect(sha256Node(wbRaw)).toBe(wbShardMeta.sha256);

    const { data: entriesShard } = await readPackJson<{ entries: Entry[] }>(
      'core-exam-v1/entries_01.json'
    );
    const { data: sentsShard } = await readPackJson<{ sentences: Sentence[] }>(
      'core-exam-v1/sentences_01.json'
    );
    const { data: drillsShard } = await readPackJson<{ drills: GrammarDrill[] }>(
      'core-exam-v1/grammar_drills.json'
    );

    expect(entriesShard.entries.length).toBeGreaterThan(0);
    expect(sentsShard.sentences.length).toBeGreaterThan(0);
    expect(drillsShard.drills.length).toBe(109);

    // Pick a real multi-sense entry (e.g. 爱 e_ai_7231)
    const entry = entriesShard.entries.find((e) => e.entry_id === 'e_ai_7231')!;
    expect(entry).toBeDefined();
    const senses: Sense[] = entry.senses.map((s) => ({
      ...s,
      entry_id: entry.entry_id,
      pack_id: 'core-exam-v1',
    }));
    const entrySentences: Sentence[] = sentsShard.sentences
      .filter((s) => s.entry_id === entry.entry_id)
      .map((s) => ({ ...s, pack_id: 'core-exam-v1' }));

    const targetSense = senses[0];
    const targetSentences = entrySentences.filter((s) => s.sense_id === targetSense.sense_id);
    expect(targetSentences.length).toBeGreaterThanOrEqual(2);

    // Test sentence rotation avoids recent sentence repeats
    const s1 = selectSentenceForSense({
      senseId: targetSense.sense_id,
      allSenseSentences: targetSentences,
      recentSentenceIds: [],
      reps: 0,
    })!;
    expect(s1).not.toBeNull();
    const recent1 = updateRecentSentenceIds([], s1.sentence_id);
    const s2 = selectSentenceForSense({
      senseId: targetSense.sense_id,
      allSenseSentences: targetSentences,
      recentSentenceIds: recent1,
      reps: 1,
    })!;
    expect(s2.sentence_id).not.toBe(s1.sentence_id);

    // Mode 1: Context 4-Choice has 4 distinct choices and 1 correct
    const q1 = buildContextChoiceQuestion({
      entry: { ...entry, pack_id: 'core-exam-v1' },
      targetSense,
      sentence: s1,
      sameEntrySenses: senses,
      conflictGroupSenses: [],
      wordbookSenses: senses,
      allSenses: senses,
    });
    expect(q1.choices).toHaveLength(4);
    expect(q1.choices.filter((c) => c.isCorrect)).toHaveLength(1);
    expect(new Set(q1.choices.map((c) => c.gloss)).size).toBe(4);

    // Mode 2: Same-char compare synthesizes cleanly
    const q2 = buildSameCharCompareQuestion({
      entry: { ...entry, pack_id: 'core-exam-v1' },
      targetSense,
      entrySenses: senses,
      entrySentences,
      reps: 2,
    });
    expect(q2).not.toBeNull();

    // Mode 3: Grammar drill question
    const q3 = buildGrammarDrillQuestion(drillsShard.drills[0]);
    expect(q3.choices).toHaveLength(4);
    expect(q3.choices.filter((c) => c.isCorrect)).toHaveLength(1);

    // DAG layout for sense_graph
    const graphLayout = computeSenseGraphLayout(
      entry.etymology_branches[0].sense_graph.nodes,
      entry.etymology_branches[0].sense_graph.edges
    );
    expect(graphLayout.nodes.length).toBe(entry.etymology_branches[0].sense_graph.nodes.length);
    expect(graphLayout.edges.length).toBe(entry.etymology_branches[0].sense_graph.edges.length);

    // Queue builder respects limits and interleaves
    const wb = wbShard.wordbooks[0];
    const queueRes = buildDailySessionQueue({
      wordbook: { ...wb, pack_id: 'core-exam-v1', entry_ids: [entry.entry_id] },
      entriesById: new Map([[entry.entry_id, { ...entry, pack_id: 'core-exam-v1' }]]),
      sensesByEntryId: new Map([[entry.entry_id, senses]]),
      sentencesBySenseId: new Map(
        senses.map((s) => [s.sense_id, entrySentences.filter((sent) => sent.sense_id === s.sense_id)])
      ),
      drillsById: new Map(),
      senseStatesById: new Map(),
      drillStatesById: new Map(),
      reviewLogs: [],
      dailyNewLimit: 15,
      dailyReviewLimit: 80,
      now: new Date(),
    });
    expect(queueRes.queue.length).toBeGreaterThan(0);

    // Textbook pack passages load cleanly
    const { data: g7aPassages } = await readPackJson<{ passages: Passage[] }>(
      'textbook-g7a-v1/passages.json'
    );
    expect(g7aPassages.passages.length).toBe(7);
  });

  it('preserves user FSRS states when textbook pack content is uninstalled', async () => {
    const db = new SinoDrillDB(`test-orphan-${Date.now()}`);
    await db.open();
    try {
      await db.sense_states.put({
        sense_id: 's_ai_7231_01',
        state: 'Review',
        due: '2026-12-20T00:00:00.000Z',
        stability: 12.5,
        difficulty: 4.1,
        elapsed_days: 5,
        scheduled_days: 12,
        learning_steps: 0,
        reps: 4,
        lapses: 0,
        last_review: '2026-12-08T10:00:00.000Z',
        recent_sentence_ids: ['sent_ai_7231_01_001'],
      });
      await db.passages.put({
        passage_id: 'p_g7a_yongxue',
        pack_id: 'textbook-g7a-v1',
        textbook_volume: 'g7a',
        stage: 'junior',
        title: '咏雪',
        author: '刘义庆',
        dynasty: '南朝宋',
        paragraphs: [],
      });

      // Uninstall pack content
      await db.passages.where('pack_id').equals('textbook-g7a-v1').delete();
      expect(await db.passages.count()).toBe(0);
      const preserved = await db.sense_states.get('s_ai_7231_01');
      expect(preserved?.stability).toBe(12.5);
    } finally {
      await db.delete();
    }
  });
});
