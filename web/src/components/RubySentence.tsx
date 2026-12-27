import { tokenizeSentenceWithRuby } from '@/core/unicode';
import type { ContextPinyinItem } from '@/types/contracts';

interface RubySentenceProps {
  text: string;
  highlightSpan?: [number, number] | null;
  contextPinyin?: ContextPinyinItem[] | null;
  showPinyin?: boolean;
  className?: string;
}

export function RubySentence({
  text,
  highlightSpan,
  contextPinyin,
  showPinyin = true,
  className = '',
}: RubySentenceProps) {
  const tokens = tokenizeSentenceWithRuby(text, highlightSpan, contextPinyin);

  return (
    <span className={`font-reading ${className}`}>
      {tokens.map((tok) => {
        const highlightClasses = tok.isHighlighted
          ? 'text-[var(--sd-highlight-target)] font-semibold underline decoration-[var(--sd-highlight-target)] decoration-2 underline-offset-4 bg-[var(--sd-highlight-target-bg)]/70 rounded-[3px] px-[1px]'
          : '';

        if (tok.pinyin) {
          return (
            <ruby key={tok.index} className={highlightClasses} title={tok.pinyinNote}>
              {tok.char}
              <rt
                aria-hidden={!showPinyin}
                className={`transition-opacity duration-150 ${
                  showPinyin ? 'opacity-100' : 'opacity-0 select-none'
                }`}
              >
                {tok.pinyin}
              </rt>
            </ruby>
          );
        }

        if (tok.isHighlighted) {
          return (
            <span key={tok.index} className={highlightClasses}>
              {tok.char}
            </span>
          );
        }

        return <span key={tok.index}>{tok.char}</span>;
      })}
    </span>
  );
}
