import { useState } from 'react';
import { render, screen, fireEvent } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { TranslationDrillCard } from '@/components/TranslationDrillCard';
import type { TranslationDrill } from '@/types/contracts';

const mockDrill: TranslationDrill = {
  drill_id: 'd_trans_loop_test',
  pack_id: 'extra-exam-v2',
  source_text: '学而时习之，不亦说乎？',
  reference_translation: '学习并且按时温习它，不也很愉快吗？',
  scoring_points: [
    {
      point_id: 'p1',
      span: [4, 5],
      term: '习',
      point_type: 'shici',
      correct_translation: '温习',
      distractors: ['习惯', '学习', '练习'],
      note: '温习。',
    },
  ],
  source: { work: '论语', is_textbook: true, textbook_volume: 'g7a' },
  stage_tags: ['junior'],
  difficulty: 1,
  context_pinyin: [],
  tts_text: '学而时习之，不亦说乎？',
  audio_key: 'a_trans_1',
  verified: true,
};

describe('TranslationDrillCard render stability', () => {
  it('does not infinitely re-render when parent passes an inline onSubmitMetaChange creating a fresh object', () => {
    const metaCalls: Array<{ label: string; disabled: boolean }> = [];

    function Wrapper() {
      const [subMode, setSubMode] = useState<'blanks' | 'self_eval'>('blanks');
      const [, setMeta] = useState({ canSubmit: false, label: '提交核对' });
      const [renderCount, setRenderCount] = useState(0);

      // Simulate parent switching state and passing unstable inline callback
      return (
        <div>
          <span data-testid="renders">{renderCount}</span>
          <button type="button" onClick={() => setRenderCount((c) => c + 1)}>
            触发重绘
          </button>
          <TranslationDrillCard
            drill={mockDrill}
            subMode={subMode}
            onSubModeChange={setSubMode}
            showPinyin={false}
            onTogglePinyin={vi.fn()}
            onSpeak={vi.fn()}
            ttsUnavailable={false}
            bookmarked={false}
            onToggleBookmark={vi.fn()}
            onSubmit={vi.fn()}
            hideInternalSubmit
            onSubmitMetaChange={(m) => {
              metaCalls.push(m);
              setMeta({ canSubmit: !m.disabled, label: m.label });
            }}
          />
        </div>
      );
    }

    render(<Wrapper />);
    const initialCalls = metaCalls.length;
    expect(initialCalls).toBe(1);

    // Parent re-renders with new inline callback reference -> must NOT re-fire effect or loop
    fireEvent.click(screen.getByText('触发重绘'));
    expect(metaCalls.length).toBe(1);

    // Switching sub-mode updates meta once cleanly
    fireEvent.click(screen.getByText('整句自译核对'));
    expect(metaCalls.length).toBe(2);
    expect(metaCalls[1].label).toBe('核对采分点');
  });
});
