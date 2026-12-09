import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { RubySentence } from '@/components/RubySentence';
import { SenseGraphSvg } from '@/components/SenseGraphSvg';
import { ThemeProvider } from '@/theme/ThemeProvider';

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
});
