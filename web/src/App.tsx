import { lazy, Suspense } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { PwaUpdateBanner } from '@/components/PwaUpdateBanner';
import { ThemeProvider } from '@/theme/ThemeProvider';
import { PackBootstrapProvider, usePackBootstrap } from '@/packs/PackBootstrapContext';
import { DashboardPage } from '@/pages/DashboardPage';

const LearnPage = lazy(() => import('@/pages/LearnPage').then((m) => ({ default: m.LearnPage })));
const StudyPage = lazy(() => import('@/pages/StudyPage').then((m) => ({ default: m.StudyPage })));
const LexiconPage = lazy(() => import('@/pages/LexiconPage').then((m) => ({ default: m.LexiconPage })));
const EntryDetailPage = lazy(() => import('@/pages/EntryDetailPage').then((m) => ({ default: m.EntryDetailPage })));
const PassagesPage = lazy(() => import('@/pages/PassagesPage').then((m) => ({ default: m.PassagesPage })));
const PassageReaderPage = lazy(() => import('@/pages/PassageReaderPage').then((m) => ({ default: m.PassageReaderPage })));
const WordbooksPacksPage = lazy(() => import('@/pages/WordbooksPacksPage').then((m) => ({ default: m.WordbooksPacksPage })));
const StatsPage = lazy(() => import('@/pages/StatsPage').then((m) => ({ default: m.StatsPage })));
const SettingsPage = lazy(() => import('@/pages/SettingsPage').then((m) => ({ default: m.SettingsPage })));
const BookmarksPage = lazy(() => import('@/pages/BookmarksPage').then((m) => ({ default: m.BookmarksPage })));
const PrivacyPage = lazy(() => import('@/pages/PrivacyPage').then((m) => ({ default: m.PrivacyPage })));

function RouteLoadingFallback() {
  return (
    <div className="min-h-screen flex items-center justify-center p-6 bg-[var(--sd-background)] text-[var(--sd-text-muted)] text-sm">
      正在打开页面…
    </div>
  );
}

function AppRoutes() {
  const { ready, seeding, error, progress } = usePackBootstrap();

  if (error) {
    return (
      <div className="min-h-screen flex items-center justify-center p-6 bg-[var(--sd-background)] text-[var(--sd-text-primary)]">
        <div className="max-w-md w-full bg-[var(--sd-surface)] border border-[var(--sd-error)] p-5 rounded-xl space-y-3">
          <h1 className="text-lg font-bold text-[var(--sd-error)]">离线数据包加载失败</h1>
          <p className="text-sm text-[var(--sd-text-secondary)]">{error}</p>
          <button
            type="button"
            onClick={() => window.location.reload()}
            className="px-4 py-2 bg-[var(--sd-primary)] text-[var(--sd-on-primary)] text-sm font-semibold rounded-lg"
          >
            重试加载
          </button>
        </div>
      </div>
    );
  }

  if (!ready || seeding) {
    return (
      <div className="min-h-screen flex flex-col items-center justify-center p-6 bg-[var(--sd-background)] text-[var(--sd-text-primary)] space-y-3">
        <div className="w-12 h-12 rounded-xl bg-[var(--sd-primary)] text-[var(--sd-on-primary)] font-reading text-2xl font-bold flex items-center justify-center">
          文
        </div>
        <div className="text-base font-semibold font-reading">正在准备离线文言词库…</div>
        <div className="text-xs text-[var(--sd-text-muted)] tabular-nums">
          {progress
            ? progress.phase === 'committing'
              ? '正在写入本地词库…'
              : `正在下载基础词库（${progress.completedShards}/${progress.totalShards}）`
            : '正在检查本地核心词库…'}
        </div>
      </div>
    );
  }

  return (
    <Suspense fallback={<RouteLoadingFallback />}>
      <Routes>
        <Route path="/" element={<DashboardPage />} />
        <Route path="/learn" element={<LearnPage />} />
        <Route path="/study" element={<StudyPage />} />
        <Route path="/lexicon" element={<LexiconPage />} />
        <Route path="/lexicon/:entryId" element={<EntryDetailPage />} />
        <Route path="/passages" element={<PassagesPage />} />
        <Route path="/passages/:passageId" element={<PassageReaderPage />} />
        <Route path="/packs" element={<WordbooksPacksPage />} />
        <Route path="/stats" element={<StatsPage />} />
        <Route path="/bookmarks" element={<BookmarksPage />} />
        <Route path="/me" element={<SettingsPage />} />
        <Route path="/settings" element={<SettingsPage />} />
        <Route path="/privacy" element={<PrivacyPage />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </Suspense>
  );
}

function resolveRouterBasename(): string {
  const envBase = import.meta.env.BASE_URL || '/';
  if (envBase === '/' || typeof window === 'undefined') {
    return '/';
  }
  const normalizedPrefix = envBase.replace(/\/+$/, '');
  return window.location.pathname === normalizedPrefix ||
    window.location.pathname.startsWith(`${normalizedPrefix}/`)
    ? envBase
    : '/';
}

export function App() {
  return (
    <ThemeProvider>
      <PackBootstrapProvider>
        <BrowserRouter basename={resolveRouterBasename()}>
          <AppRoutes />
        </BrowserRouter>
        <PwaUpdateBanner />
      </PackBootstrapProvider>
    </ThemeProvider>
  );
}

export default App;
