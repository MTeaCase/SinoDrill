import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { DictationDrillCard } from '@/components/DictationDrillCard';
import { PunctuationDrillCard } from '@/components/PunctuationDrillCard';
import { RubySentence } from '@/components/RubySentence';
import { SenseGraphSvg } from '@/components/SenseGraphSvg';
import { ThemeProvider } from '@/theme/ThemeProvider';
import type { DictationDrill, PunctuationDrill } from '@/types/contracts';

describe('Core UI Components', () => {
  it('renders RubySentence with codepoint-safe highlight and ruby pinyin', () => {
    const { container } = render(
      <RubySentence
        text="𠀀之谓也，不亦说乎？"
        highlightSpan={[1, 2]}
        contextPinyin={[{ index: 7, char: '说', pinyin: 'yuè' }]}
        showPinyin
      />
    );

    expect(container.textContent).toContain('𠀀之谓也，不亦说yuè乎？');
    const rt = container.querySelector('rt');
    expect(rt?.textContent).toBe('yuè');
  });

  it('renders SenseGraphSvg with tiered nodes and edge labels', () => {
    render(
      <SenseGraphSvg
        nodes={[
          { id: 'n0', label: '兵器', sense_id: 's_bing_5175_01', node_type: 'root', tier: 0 },
          { id: 'n1', label: '士兵', sense_id: 's_bing_5175_02', node_type: 'extended', tier: 1 },
        ]}
        edges={[{ from: 'n0', to: 'n1', relation: 'metonymy', label: '借代' }]}
        activeSenseId="s_bing_5175_01"
      />
    );

    expect(screen.getByText('兵器')).toBeTruthy();
    expect(screen.getByText('士兵')).toBeTruthy();
    expect(screen.getByText('借代')).toBeTruthy();
  });

  it('initializes ThemeProvider without error and sets data-theme', () => {
    render(
      <ThemeProvider>
        <div>themed</div>
      </ThemeProvider>
    );
    expect(document.documentElement.dataset.theme).toMatch(/^(paper|minimal)-(light|dark)$/);
  });

  it('renders PunctuationDrillCard in free-slash mode, toggles gap breaks, and grades correctly', () => {
    const drill: PunctuationDrill = {
      drill_id: 'd_punct_test_001',
      pack_id: 'extra-exam-v1',
      raw_text: '子曰学而时习之不亦说乎',
      punctuated_text: '子曰：“学而时习之，不亦说乎？”',
      break_indices: [2, 7],
      acceptable_extra_breaks: [],
      candidate_slots: [2, 5, 7, 9],
      clue_spans: [{ span: [1, 2], label: '对话标志', explanation: '“曰”后断开' }],
      translation: '孔子说：学习并按时温习，不是很愉快吗？',
      source: { work: '论语', author: null, dynasty: null, textbook_volume: 'g7a', is_textbook: true },
      stage_tags: ['junior'],
      difficulty: 1,
      context_pinyin: [{ index: 9, char: '说', pinyin: 'yuè' }],
      tts_text: '子曰：学而时习之，不亦悦乎？',
      audio_key: 'd_punct_test_001',
      verified: true,
    };

    const onSubmitGrade = vi.fn();
    render(
      <PunctuationDrillCard
        drill={drill}
        subMode="free"
        onSubModeChange={() => {}}
        showPinyin
        onTogglePinyin={() => {}}
        isSpeaking={false}
        onPlayTts={() => {}}
        hasSubmitted={false}
        getElapsedMs={() => 5000}
        onHintUsed={() => {}}
        onSubmitGrade={onSubmitGrade}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: '字缝 2' }));
    fireEvent.click(screen.getByRole('button', { name: '字缝 7' }));
    fireEvent.click(screen.getByRole('button', { name: /提交断句答案/ }));

    expect(onSubmitGrade).toHaveBeenCalledWith({
      isCorrect: true,
      rating: 4,
      usedHint: false,
    });
  });

  it('renders DictationDrillCard in blind-write mode and flags missed error-prone blanks', () => {
    const drill: DictationDrill = {
      drill_id: 'd_dict_test_001',
      pack_id: 'extra-exam-v1',
      genre: 'prose',
      scenario_prompt: '《劝学》中强调君子善借助外物的是“______，______”。',
      quote_text: '君子生非异也，善假于物也。',
      error_prone_blanks: [
        { span: [2, 3], char: '生', distractors: ['性', '身'], tip: '通“性”，天性。' },
      ],
      translation: '君子的本性跟一般人没有不同。',
      source: { work: '劝学', author: '荀子', dynasty: '战国', textbook_volume: 'hs_req1', is_textbook: true },
      stage_tags: ['senior'],
      difficulty: 2,
      context_pinyin: [{ index: 2, char: '生', pinyin: 'xìng' }],
      tts_text: '君子性非异也，善假于物也。',
      audio_key: 'd_dict_test_001',
      verified: true,
    };

    const onSubmitGrade = vi.fn();
    render(
      <DictationDrillCard
        drill={drill}
        subMode="blind_write"
        onSubModeChange={() => {}}
        showPinyin
        onTogglePinyin={() => {}}
        isSpeaking={false}
        onPlayTts={() => {}}
        hasSubmitted={false}
        getElapsedMs={() => 12000}
        onHintUsed={() => {}}
        onSubmitGrade={onSubmitGrade}
      />
    );

    fireEvent.change(screen.getByLabelText('全句默写输入框'), {
      target: { value: '君子性非异也，善假于物也。' },
    });
    fireEvent.click(screen.getByRole('button', { name: '提交默写核对' }));

    expect(onSubmitGrade).toHaveBeenCalledWith({
      isCorrect: false,
      rating: 1,
      usedHint: false,
    });
  });
});
