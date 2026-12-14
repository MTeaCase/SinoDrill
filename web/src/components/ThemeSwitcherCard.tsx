import { useTheme } from '@/theme/ThemeProvider';
import type { ColorMode, ThemeStyle } from '@/types/contracts';

export function ThemeSwitcherCard() {
  const { themeStyle, colorMode, setThemeStyle, setColorMode } = useTheme();

  const styles: Array<{ key: ThemeStyle; label: string }> = [
    { key: 'paper', label: '素雅纸墨' },
    { key: 'minimal', label: '极简' },
  ];

  const modes: Array<{ key: ColorMode; label: string }> = [
    { key: 'light', label: '亮色' },
    { key: 'dark', label: '深色' },
    { key: 'system', label: '跟随系统' },
  ];

  return (
    <section
      className="bg-[var(--sd-surface)] border border-[var(--sd-border)] p-4 space-y-3"
      style={{ borderRadius: 'var(--sd-radius-lg)', boxShadow: 'var(--sd-shadow-sm)' }}
      aria-label="外观主题设置"
    >
      <div className="flex items-center justify-between">
        <span className="text-sm font-semibold text-[var(--sd-text-primary)]">外观主题设置</span>
        <span className="text-xs text-[var(--sd-text-muted)]">风格 × 明暗自适应</span>
      </div>

      <div className="flex items-center justify-between gap-3">
        <span className="text-xs text-[var(--sd-text-secondary)] shrink-0">风格</span>
        <div
          className="grid grid-cols-2 p-1 bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] w-48"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          {styles.map((s) => {
            const active = themeStyle === s.key;
            return (
              <button
                key={s.key}
                type="button"
                onClick={() => void setThemeStyle(s.key)}
                className={`py-1.5 px-2 text-xs font-medium transition-all ${
                  active
                    ? 'bg-[var(--sd-surface-elevated)] text-[var(--sd-primary)] border border-[var(--sd-border)] font-semibold'
                    : 'text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)] border border-transparent'
                }`}
                style={{
                  borderRadius: 'var(--sd-radius-sm)',
                  boxShadow: active ? 'var(--sd-shadow-sm)' : 'none',
                }}
              >
                {s.label}
              </button>
            );
          })}
        </div>
      </div>

      <div className="flex items-center justify-between gap-3">
        <span className="text-xs text-[var(--sd-text-secondary)] shrink-0">色彩模式</span>
        <div
          className="grid grid-cols-3 p-1 bg-[var(--sd-surface-variant)] border border-[var(--sd-border)] w-56"
          style={{ borderRadius: 'var(--sd-radius-md)' }}
        >
          {modes.map((m) => {
            const active = colorMode === m.key;
            return (
              <button
                key={m.key}
                type="button"
                onClick={() => void setColorMode(m.key)}
                className={`py-1.5 px-1.5 text-xs font-medium transition-all ${
                  active
                    ? 'bg-[var(--sd-surface-elevated)] text-[var(--sd-primary)] border border-[var(--sd-border)] font-semibold'
                    : 'text-[var(--sd-text-secondary)] hover:text-[var(--sd-text-primary)] border border-transparent'
                }`}
                style={{
                  borderRadius: 'var(--sd-radius-sm)',
                  boxShadow: active ? 'var(--sd-shadow-sm)' : 'none',
                }}
              >
                {m.label}
              </button>
            );
          })}
        </div>
      </div>
    </section>
  );
}
