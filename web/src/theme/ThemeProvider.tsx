import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { ColorMode, ThemeStyle } from '@/types/contracts';
import {
  applyThemeToDocument,
  getStoredThemePreferences,
  persistThemeToLocalStorage,
  resolveTheme,
  type ResolvedTheme,
} from './themeResolver';
import { db } from '@/db/schema';

interface ThemeContextValue {
  themeStyle: ThemeStyle;
  colorMode: ColorMode;
  resolved: ResolvedTheme;
  setThemeStyle: (style: ThemeStyle) => Promise<void>;
  setColorMode: (mode: ColorMode) => Promise<void>;
  setThemePreferences: (style: ThemeStyle, mode: ColorMode) => Promise<void>;
}

const ThemeContext = createContext<ThemeContextValue | null>(null);

function getSystemDark(): boolean {
  if (typeof window === 'undefined' || !window.matchMedia) return false;
  return window.matchMedia('(prefers-color-scheme: dark)').matches;
}

export function ThemeProvider({ children }: { children: React.ReactNode }) {
  const initial = useMemo(() => getStoredThemePreferences(), []);
  const [themeStyle, setThemeStyleState] = useState<ThemeStyle>(initial.themeStyle);
  const [colorMode, setColorModeState] = useState<ColorMode>(initial.colorMode);
  const [systemIsDark, setSystemIsDark] = useState<boolean>(() => getSystemDark());

  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) return;
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const onChange = (e: MediaQueryListEvent) => setSystemIsDark(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  // Sync from Dexie settings once loaded
  useEffect(() => {
    let active = true;
    db.settings
      .get('user')
      .then((s) => {
        if (!active || !s) return;
        setThemeStyleState(s.themeStyle);
        setColorModeState(s.colorMode);
        persistThemeToLocalStorage(s.themeStyle, s.colorMode);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const resolved = useMemo(
    () => resolveTheme(themeStyle, colorMode, systemIsDark),
    [themeStyle, colorMode, systemIsDark]
  );

  useEffect(() => {
    applyThemeToDocument(resolved);
  }, [resolved]);

  const setThemePreferences = useCallback(async (style: ThemeStyle, mode: ColorMode) => {
    setThemeStyleState(style);
    setColorModeState(mode);
    persistThemeToLocalStorage(style, mode);
    applyThemeToDocument(resolveTheme(style, mode, getSystemDark()));
    try {
      const existing = await db.settings.get('user');
      if (existing) {
        await db.settings.update('user', { themeStyle: style, colorMode: mode });
      }
    } catch {
      // ignore if DB not yet initialized
    }
  }, []);

  const setThemeStyle = useCallback(
    async (style: ThemeStyle) => {
      await setThemePreferences(style, colorMode);
    },
    [colorMode, setThemePreferences]
  );

  const setColorMode = useCallback(
    async (mode: ColorMode) => {
      await setThemePreferences(themeStyle, mode);
    },
    [themeStyle, setThemePreferences]
  );

  const value = useMemo(
    () => ({
      themeStyle,
      colorMode,
      resolved,
      setThemeStyle,
      setColorMode,
      setThemePreferences,
    }),
    [themeStyle, colorMode, resolved, setThemeStyle, setColorMode, setThemePreferences]
  );

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme(): ThemeContextValue {
  const ctx = useContext(ThemeContext);
  if (!ctx) throw new Error('useTheme must be used inside ThemeProvider');
  return ctx;
}
