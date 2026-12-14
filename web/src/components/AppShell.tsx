import React from 'react';
import { NavLink } from 'react-router-dom';
import {
  BarChart3,
  Bookmark,
  BookOpen,
  FileText,
  GitFork,
  Library,
  Settings,
} from 'lucide-react';

interface AppShellProps {
  children: React.ReactNode;
  hideBottomNav?: boolean;
  viewportLocked?: boolean;
  wideDesktop?: boolean;
}

const NAV_ITEMS = [
  { to: '/', label: '刷题', desktopLabel: '刷题看板', icon: BookOpen, end: true },
  { to: '/lexicon', label: '字源', desktopLabel: '说文字源库', icon: GitFork, end: false },
  { to: '/passages', label: '课文', desktopLabel: '课文精读', icon: FileText, end: false },
  { to: '/packs', label: '词书', desktopLabel: '词书与分册', icon: Library, end: false },
  { to: '/stats', label: '统计', desktopLabel: '统计与错题', icon: BarChart3, end: false },
];

const SECONDARY_DESKTOP_NAV = [
  { to: '/bookmarks', desktopLabel: '生词收藏夹', icon: Bookmark, end: false },
  { to: '/settings', desktopLabel: '设置与云同步', icon: Settings, end: false },
];

export function AppShell({
  children,
  hideBottomNav = false,
  viewportLocked = false,
  wideDesktop = false,
}: AppShellProps) {
  const showDesktopSidebar = !viewportLocked;
  const maxWidthClass =
    wideDesktop && !viewportLocked ? 'max-w-[1120px]' : 'max-w-[760px]';

  return (
    <div
      className={`${
        viewportLocked ? 'h-dvh overflow-hidden' : 'min-h-screen'
      } bg-[var(--sd-background)] text-[var(--sd-text-primary)] flex flex-col lg:flex-row`}
    >
      {/* Desktop Left Sidebar (>= 1024px) */}
      {showDesktopSidebar && (
        <aside
          aria-label="桌面侧边导航"
          className="hidden lg:flex lg:flex-col lg:w-[232px] lg:shrink-0 lg:sticky lg:top-0 lg:h-dvh lg:border-r lg:border-[var(--sd-border)] lg:bg-[var(--sd-surface)] px-3 py-5 justify-between"
        >
          <div className="space-y-6">
            <div className="px-2 flex items-center gap-2.5">
              <div
                className="w-8 h-8 flex items-center justify-center bg-[var(--sd-primary)] text-[var(--sd-on-primary)] font-reading font-bold text-base shrink-0"
                style={{ borderRadius: 'var(--sd-radius-sm)' }}
              >
                文
              </div>
              <div className="min-w-0">
                <div className="text-sm font-bold tracking-tight truncate">SinoDrill 文言精练</div>
                <div className="text-[11px] text-[var(--sd-text-muted)] truncate">
                  初高中一体化工作台
                </div>
              </div>
            </div>

            <nav className="space-y-1" aria-label="桌面主导航">
              {NAV_ITEMS.map(({ to, desktopLabel, icon: Icon, end }) => (
                <NavLink
                  key={to}
                  to={to}
                  end={end}
                  className={({ isActive }) =>
                    `flex items-center gap-3 px-3 py-2.5 text-sm transition-all ${
                      isActive
                        ? 'bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] font-semibold'
                        : 'text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)]/70 hover:text-[var(--sd-text-primary)]'
                    }`
                  }
                  style={{ borderRadius: 'var(--sd-radius-md)' }}
                >
                  <Icon className="w-4 h-4 shrink-0" strokeWidth={1.8} />
                  <span>{desktopLabel}</span>
                </NavLink>
              ))}
            </nav>
          </div>

          <nav
            className="pt-4 border-t border-[var(--sd-divider)] space-y-1"
            aria-label="桌面工具导航"
          >
            {SECONDARY_DESKTOP_NAV.map(({ to, desktopLabel, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) =>
                  `flex items-center gap-3 px-3 py-2 text-xs font-medium transition-all ${
                    isActive
                      ? 'bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] font-semibold'
                      : 'text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)]/70 hover:text-[var(--sd-text-primary)]'
                  }`
                }
                style={{ borderRadius: 'var(--sd-radius-md)' }}
              >
                <Icon className="w-4 h-4 shrink-0" strokeWidth={1.8} />
                <span>{desktopLabel}</span>
              </NavLink>
            ))}
          </nav>
        </aside>
      )}

      {/* Main Content Container */}
      <div className="flex-1 min-w-0 flex flex-col">
        <div
          className={`w-full ${maxWidthClass} mx-auto flex-1 flex flex-col ${
            viewportLocked ? 'min-h-0' : ''
          } ${hideBottomNav ? '' : 'pb-20 lg:pb-6'}`}
        >
          {children}
        </div>
      </div>

      {/* Mobile Bottom Nav (< 1024px) */}
      {!hideBottomNav && (
        <nav
          aria-label="主导航"
          className="lg:hidden fixed bottom-0 left-0 right-0 z-40 bg-[var(--sd-surface)]/95 backdrop-blur-sm border-t border-[var(--sd-border)]"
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
                      ? 'bg-[var(--sd-primary-container)] text-[var(--sd-on-primary-container)] font-semibold'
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
