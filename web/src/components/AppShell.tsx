import React from 'react';
import { NavLink } from 'react-router-dom';
import { BookOpen, FileText, GitFork, Library, BarChart3 } from 'lucide-react';

interface AppShellProps {
  children: React.ReactNode;
  hideBottomNav?: boolean;
}

const NAV_ITEMS = [
  { to: '/', label: '刷题', icon: BookOpen, end: true },
  { to: '/lexicon', label: '字源', icon: GitFork, end: false },
  { to: '/passages', label: '课文', icon: FileText, end: false },
  { to: '/packs', label: '词书', icon: Library, end: false },
  { to: '/stats', label: '统计', icon: BarChart3, end: false },
];

export function AppShell({ children, hideBottomNav = false }: AppShellProps) {
  return (
    <div className="min-h-screen bg-[var(--sd-background)] text-[var(--sd-text-primary)] flex flex-col">
      <div className={`w-full max-w-[760px] mx-auto flex-1 flex flex-col ${hideBottomNav ? '' : 'pb-20'}`}>
        {children}
      </div>

      {!hideBottomNav && (
        <nav
          aria-label="主导航"
          className="fixed bottom-0 left-0 right-0 z-40 bg-[var(--sd-surface)]/95 backdrop-blur-sm border-t border-[var(--sd-border)]"
        >
          <div className="max-w-[760px] mx-auto grid grid-cols-5 px-2 py-1.5">
            {NAV_ITEMS.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) =>
                  `min-h-[48px] flex flex-col items-center justify-center gap-0.5 px-2 py-1 text-xs transition-all ${
                    isActive
                      ? 'bg-[var(--sd-primary-container)] text-[var(--sd-primary)] font-semibold'
                      : 'text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)]/60 hover:text-[var(--sd-text-primary)]'
                  }`
                }
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <Icon className="w-5 h-5" strokeWidth={1.75} />
                <span>{label}</span>
              </NavLink>
            ))}
          </div>
        </nav>
      )}
    </div>
  );
}
