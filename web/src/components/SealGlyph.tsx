import { useLiveQuery } from 'dexie-react-hooks';
import { db } from '@/db/schema';

interface SealGlyphProps {
  sealGlyphKey: string | null | undefined;
  tradForm: string;
  size?: 'sm' | 'md' | 'lg';
}

export function SealGlyph({ sealGlyphKey, tradForm, size = 'lg' }: SealGlyphProps) {
  const glyph = useLiveQuery(
    async () => (sealGlyphKey ? db.seal_glyphs.get(sealGlyphKey) : undefined),
    [sealGlyphKey]
  );

  const boxSize =
    size === 'sm' ? 'w-11 h-11' : size === 'md' ? 'w-14 h-14' : 'w-18 h-18';
  const svgSize =
    size === 'sm' ? 'w-8 h-8' : size === 'md' ? 'w-10 h-10' : 'w-14 h-14';

  return (
    <div
      className={`${boxSize} shrink-0 flex items-center justify-center border border-[var(--sd-accent-seal)]/35 bg-[var(--sd-primary-container)]/65 relative overflow-hidden`}
      style={{
        borderRadius: 'var(--sd-radius-md)',
        boxShadow: 'inset 0 0 0 1px color-mix(in srgb, var(--sd-accent-seal) 22%, transparent)',
      }}
      title={`小篆：${tradForm}`}
    >
      {glyph?.path_d ? (
        <svg
          viewBox="0 0 1000 1000"
          className={svgSize}
          aria-label={`小篆 ${tradForm}`}
          role="img"
        >
          <path d={glyph.path_d} fill="var(--sd-seal-glyph-fill)" />
        </svg>
      ) : (
        <span
          className="font-reading font-bold text-2xl select-none"
          style={{ color: 'var(--sd-seal-glyph-fill)' }}
          aria-label={tradForm}
        >
          {tradForm}
        </span>
      )}
    </div>
  );
}
