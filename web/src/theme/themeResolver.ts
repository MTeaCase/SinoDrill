import tokens from '@shared/design/tokens.json';
import type { ColorMode, ResolvedThemeKey, ThemeStyle } from '@/types/contracts';

export interface ResolvedTheme {
  themeStyle: ThemeStyle;
  colorMode: ColorMode;
  resolvedMode: 'light' | 'dark';
  themeKey: ResolvedThemeKey;
  lightStatusBarIcons: boolean;
  webThemeColor: string;
}

export function resolveTheme(
  themeStyle: ThemeStyle,
  colorMode: ColorMode,
  systemIsDark: boolean
): ResolvedTheme {
  const safeStyle: ThemeStyle = themeStyle === 'minimal' ? 'minimal' : 'paper';
  const safeMode: ColorMode =
    colorMode === 'light' || colorMode === 'dark' || colorMode === 'system'
      ? colorMode
      : 'system';

  const resolvedMode: 'light' | 'dark' =
    safeMode === 'system' ? (systemIsDark ? 'dark' : 'light') : safeMode;

  const themeKey = `${safeStyle}-${resolvedMode}` as ResolvedThemeKey;
  const themeSpec = tokens.themes[themeKey];

  return {
    themeStyle: safeStyle,
    colorMode: safeMode,
    resolvedMode,
    themeKey,
    lightStatusBarIcons: themeSpec.statusBar.lightStatusBarIcons,
    webThemeColor: themeSpec.statusBar.webThemeColor,
  };
}

export function applyThemeToDocument(resolved: ResolvedTheme): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  root.dataset.theme = resolved.themeKey;
  root.dataset.style = resolved.themeStyle;
  root.style.colorScheme = resolved.resolvedMode;

  const meta = document.getElementById('meta-theme-color');
  if (meta) {
    meta.setAttribute('content', resolved.webThemeColor);
  }
}

export function getStoredThemePreferences(): {
  themeStyle: ThemeStyle;
  colorMode: ColorMode;
} {
  if (typeof window === 'undefined') {
    return { themeStyle: 'paper', colorMode: 'system' };
  }
  try {
    const rawStyle = window.localStorage.getItem('sinodrill:themeStyle');
    const rawMode = window.localStorage.getItem('sinodrill:colorMode');
    return {
      themeStyle: rawStyle === 'minimal' ? 'minimal' : 'paper',
      colorMode:
        rawMode === 'light' || rawMode === 'dark' || rawMode === 'system'
          ? rawMode
          : 'system',
    };
  } catch {
    return { themeStyle: 'paper', colorMode: 'system' };
  }
}

export function persistThemeToLocalStorage(
  themeStyle: ThemeStyle,
  colorMode: ColorMode
): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem('sinodrill:themeStyle', themeStyle);
    window.localStorage.setItem('sinodrill:colorMode', colorMode);
  } catch {
    // ignore storage quota errors
  }
}
