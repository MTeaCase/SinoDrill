import 'fake-indexeddb/auto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { CultureDrillCard } from '@/components/CultureDrillCard';
import { exportBackup, importBackup, validateAndNormalizeBackup } from '@/core/backup';
import { getReadPassageIds, setReadPassageIds } from '@/core/badges';
import {
  generateSyncKey,
  saveSyncKey,
  syncWithCloud,
  type SyncStorage,
} from '@/core/cloudSync';
import { commitStudyLearnAction, loadComprehensiveSessionQueue } from '@/db/queries';
import { ensureDefaultSettings, SinoDrillDB } from '@/db/schema';
import { runPackBootstrapFlow } from '@/packs/PackBootstrapContext';
import { computeSha256Hex, fetchVerifiedJson } from '@/packs/packManager';
import type { BackupV1, CultureDrill, PackRegistry } from '@/types/contracts';

function createMemoryStorage(): SyncStorage {
  const map = new Map<string, string>();
  return {
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => {
      map.set(k, v);
    },
    removeItem: (k) => {
      map.delete(k);
    },
  };
}

const sampleCultureDrill: CultureDrill = {
  drill_id: 'd_cult_retry_test',
  pack_id: 'extra-exam-v2',
  category: 'official',
  subtype: 'concept_choice',
  term: '左迁',
  summary: '古代指降低官职。',
  prompt: '下列关于「左迁」的说法正确的一项是：',
  options: [
    { key: 'A', text: '降低官职', is_correct: true, item_note: '右尊左卑，左迁即贬官。' },
    { key: 'B', text: '升任官职', is_correct: false, item_note: '右迁或擢升指升官。' },
    { key: 'C', text: '调往京城', is_correct: false, item_note: '征辟或迁京指入朝。' },
    { key: 'D', text: '退休返乡', is_correct: false, item_note: '致仕指退休返乡。' },
  ],
  explanation: '古代以右为尊，左迁指降职。',
  source: { work: '汉书', is_textbook: true, textbook_volume: 'hs_req1' },
  stage_tags: ['senior'],
  difficulty: 1,
  context_sentence: null,
  mnemonic_tip: '',
  context_pinyin: [],
  tts_text: '左迁',
  audio_key: 'a_cult_1',
  verified: true,
};

describe('v1.3.2 audit regression suite', () => {
  it('W-01: remounting CultureDrillCard with `${cursor}:${drill_id}` key fully resets retry state', () => {
    const { rerender } = render(
      <CultureDrillCard
        key={`0:${sampleCultureDrill.drill_id}`}
        drill={sampleCultureDrill}
        showPinyin={false}
        onTogglePinyin={vi.fn()}
        onSpeak={vi.fn()}
        ttsUnavailable={false}
        bookmarked={false}
        onToggleBookmark={vi.fn()}
        onSubmit={vi.fn()}
      />
    );

    // Choose wrong option B -> locks buttons & reveals explanation
    fireEvent.click(screen.getByText('升任官职'));
    expect(screen.getByText('解析')).toBeTruthy();
    expect((screen.getByText('降低官职').closest('button') as HTMLButtonElement).disabled).toBe(true);

    // Same drill_id re-queued at cursor=1 (`isRetry: true`) -> MUST reset cleanly and be clickable!
    rerender(
      <CultureDrillCard
        key={`1:${sampleCultureDrill.drill_id}`}
        drill={sampleCultureDrill}
        showPinyin={false}
        onTogglePinyin={vi.fn()}
        onSpeak={vi.fn()}
        ttsUnavailable={false}
        bookmarked={false}
        onToggleBookmark={vi.fn()}
        onSubmit={vi.fn()}
      />
    );
    expect(screen.queryByText('解析')).toBeNull();
    expect((screen.getByText('降低官职').closest('button') as HTMLButtonElement).disabled).toBe(false);
  });

  it('W-02: boots offline-first immediately when core-exam-v1 is already installed locally', async () => {
    const testDb = new SinoDrillDB(`test-w02-${Date.now()}`);
    await testDb.open();
    await testDb.installed_packs.put({
      pack_id: 'core-exam-v1',
      version: '1.1.0',
      installed_at: '2026-12-20T00:00:00.000Z',
    });
    await testDb.entries.put({
      entry_id: 'e_test',
      pack_id: 'core-exam-v1',
      char: '兵',
      category: 'shici',
      stage_tags: ['senior'],
      wordbook_ids: ['wb_gk_120_shici'],
      radical: '八',
      ids_decomposition: '⿱丘八',
      etymology_branches: [],
      senses: [],
    });

    let readyCalled = false;
    const fetchRegistryFn = vi.fn(async (): Promise<PackRegistry> => {
      throw new Error('OFFLINE');
    });
    const res = await runPackBootstrapFlow({
      database: testDb,
      fetchRegistryFn,
      installPackFn: vi.fn(),
      rebuildIndexFn: vi.fn(async () => 1),
      onReady: () => {
        readyCalled = true;
      },
      onRegistry: vi.fn(),
      onProgress: vi.fn(),
    });

    expect(res.startedOfflineFirst).toBe(true);
    expect(readyCalled).toBe(true);
    // Allow background task promise rejection to settle silently
    await new Promise((r) => setTimeout(r, 10));
    testDb.close();
  });

  it('W-03: verifies SHA-256 checksums before parsing JSON and rejects corrupted payloads', async () => {
    const payload = JSON.stringify({ hello: 'sinodrill' });
    const bytes = new TextEncoder().encode(payload);
    const validSha = await computeSha256Hex(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));

    const okFetch = vi.fn(
      async () => new Response(payload, { status: 200 })
    ) as unknown as typeof fetch;
    const parsed = await fetchVerifiedJson<{ hello: string }>(
      'https://example.com/ok.json',
      validSha,
      okFetch
    );
    expect(parsed.hello).toBe('sinodrill');

    const badSha = '0'.repeat(64);
    await expect(
      fetchVerifiedJson('https://example.com/bad.json', badSha, okFetch)
    ).rejects.toThrow('文件完整性校验未通过');
  });

  it('W-04: protects mastered drill_states under onlyIfNew and records real *_before values otherwise', async () => {
    const testDb = new SinoDrillDB(`test-w04-${Date.now()}`);
    await testDb.open();
    const priorDue = '2027-02-01T20:00:00.000Z';
    await testDb.drill_states.put({
      drill_id: 'd_cult_1',
      state: 'Review',
      due: priorDue,
      stability: 25,
      difficulty: 4.5,
      elapsed_days: 5,
      scheduled_days: 25,
      learning_steps: 0,
      reps: 5,
      lapses: 0,
      last_review: '2026-12-10T00:00:00.000Z',
    });

    // Guarded call must NOT overwrite mastered drill
    const skipped = await commitStudyLearnAction({
      targetType: 'drill',
      targetId: 'd_cult_1',
      action: 'learn_tomorrow',
      onlyIfNew: true,
      database: testDb,
    });
    expect(skipped).toBe(false);
    expect((await testDb.drill_states.get('d_cult_1'))?.stability).toBe(25);
    expect(await testDb.review_logs.count()).toBe(0);

    // Unguarded call records authentic *_before fields from existing state
    const updated = await commitStudyLearnAction({
      targetType: 'drill',
      targetId: 'd_cult_1',
      action: 'skip_familiar',
      database: testDb,
    });
    expect(updated).toBe(true);
    const logs = await testDb.review_logs.toArray();
    expect(logs).toHaveLength(1);
    expect(logs[0].state_before).toBe('Review');
    expect(logs[0].due_before).toBe(priorDue);
    expect(logs[0].stability_before).toBe(25);
    expect(logs[0].difficulty_before).toBe(4.5);
    testDb.close();
  });

  it('W-06: gates 1-4 rating keyboard shortcuts behind showFsrsRatingBar', () => {
    const studySource = readFileSync(
      resolve(process.cwd(), 'src/pages/StudyPage.tsx'),
      'utf-8'
    );
    expect(studySource).toContain("if (showFsrsRatingBar && key >= '1' && key <= '4')");
    expect(studySource).toMatch(/key=\{\`\$\{cursor\}:\$\{question\.drill\.drill_id\}\`\}/);
  });

  it('W-12: validates malformed backup fields and round-trips read_passages across backup & cloudSync', async () => {
    // Reject non-array bookmarks
    expect(() =>
      validateAndNormalizeBackup({
        schema_version: 1,
        fsrs_config_version: 'fsrs-6-v2-daily',
        settings: {},
        sense_states: [],
        drill_states: [],
        review_logs: [],
        bookmarks: 'not-an-array',
      })
    ).toThrow('收藏记录格式无效');

    // Reject malformed sense_state missing sense_id
    expect(() =>
      validateAndNormalizeBackup({
        schema_version: 1,
        fsrs_config_version: 'fsrs-6-v2-daily',
        settings: {},
        sense_states: [{ state: 'Review', due: '2026-12-20T00:00:00Z' }],
        drill_states: [],
        review_logs: [],
      })
    ).toThrow('义项进度格式无效');

    // Ensure window.localStorage works in Node 26 / jsdom
    if (typeof window.localStorage?.setItem !== 'function') {
      const mem = createMemoryStorage();
      Object.defineProperty(window, 'localStorage', { value: mem, configurable: true });
    }

    // Round-trip read_passages
    const testDb = new SinoDrillDB(`test-w12-${Date.now()}`);
    await testDb.open();
    await ensureDefaultSettings(testDb);
    setReadPassageIds(['p_g7a_01', 'p_hs_req1_01']);

    const exported = await exportBackup(testDb);
    expect(exported.read_passages).toEqual(['p_g7a_01', 'p_hs_req1_01']);

    setReadPassageIds(['p_g7b_01']);
    await importBackup(testDb, exported, { mode: 'smart_merge' });
    expect(getReadPassageIds()).toEqual(['p_g7b_01', 'p_g7a_01', 'p_hs_req1_01']);

    await importBackup(testDb, exported, { mode: 'replace_all' });
    expect(getReadPassageIds()).toEqual(['p_g7a_01', 'p_hs_req1_01']);

    // Observation #1: cloudSync pushes when merged progress matches remote but local settings differ
    const storage = createMemoryStorage();
    const syncKey = generateSyncKey(32);
    saveSyncKey(syncKey, storage);
    await testDb.settings.update('user', { dailyNewLimit: 25 });

    const remoteBackup: BackupV1 = {
      ...exported,
      settings: {
        ...exported.settings,
        dailyNewLimit: 15,
      },
    };
    const pushedBodies: BackupV1[] = [];
    const mockFetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/api/sync/pull')) {
        return new Response(JSON.stringify(remoteBackup), {
          status: 200,
          headers: {
            'Content-Type': 'application/json',
            ETag: '"etag-1"',
            'X-Sync-Updated-At': remoteBackup.exported_at,
          },
        });
      }
      pushedBodies.push(JSON.parse(String(init?.body)) as BackupV1);
      return new Response(
        JSON.stringify({ ok: true, etag: '"etag-2"', updated_at: new Date().toISOString() }),
        { status: 200, headers: { 'Content-Type': 'application/json', ETag: '"etag-2"' } }
      );
    }) as unknown as typeof fetch;

    const syncRes = await syncWithCloud(testDb, {
      syncKey,
      apiBaseUrl: 'https://sinodrill-edge.mteacase.dpdns.org',
      storage,
      fetchImpl: mockFetch,
    });
    expect(syncRes.action).toBe('merged_and_pushed');
    expect(pushedBodies[0]?.settings.dailyNewLimit).toBe(25);

    // W-13 sanity: comprehensive queue accumulates examItems stats when vocab_core is enabled
    await testDb.wordbooks.put({
      wordbook_id: 'wb_comp',
      pack_id: 'core-exam-v1',
      title: '测试',
      description: '',
      stage: 'senior',
      kind: 'exam_core',
      order: 1,
      entry_ids: [],
      drill_ids: [],
    });
    await testDb.culture_drills.put(sampleCultureDrill);
    const compRes = await loadComprehensiveSessionQueue({
      wordbookId: 'wb_comp',
      modules: ['vocab_core', 'culture_drill'],
      perModeLimit: 3,
      database: testDb,
    });
    expect(compRes.stats.newRemaining).toBe(1);
    testDb.close();
  });
});
