import { useRegisterSW } from 'virtual:pwa-register/react';
import { RefreshCw, X } from 'lucide-react';

/**
 * Non-intrusive update banner shown only when a new app version is waiting in the background.
 * Avoids silent mid-session auto-reload mixing old and new chunks.
 */
export function PwaUpdateBanner() {
  const {
    needRefresh: [needRefresh, setNeedRefresh],
    updateServiceWorker,
  } = useRegisterSW();

  if (!needRefresh) {
    return null;
  }

  return (
    <div
      role="status"
      aria-live="polite"
      className="fixed bottom-20 lg:bottom-5 left-1/2 -translate-x-1/2 z-50 w-max max-w-[calc(100vw-2rem)] flex items-center gap-3 px-4 py-2.5 bg-[var(--sd-surface-elevated)] border border-[var(--sd-border)] text-[var(--sd-text-primary)]"
      style={{
        borderRadius: 'var(--sd-radius-pill)',
        boxShadow: 'var(--sd-shadow-lg)',
      }}
    >
      <span className="text-xs sm:text-sm font-medium min-w-0">
        发现新版本，点击刷新
      </span>
      <button
        type="button"
        onClick={() => {
          void updateServiceWorker(true);
        }}
        className="shrink-0 inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-semibold bg-[var(--sd-primary)] text-[var(--sd-on-primary)] hover:opacity-95 transition-opacity"
        style={{ borderRadius: 'var(--sd-radius-pill)' }}
      >
        <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
        <span>立即刷新</span>
      </button>
      <button
        type="button"
        onClick={() => setNeedRefresh(false)}
        aria-label="稍后提醒"
        className="shrink-0 p-1 text-[var(--sd-text-muted)] hover:text-[var(--sd-text-primary)] transition-colors"
      >
        <X className="w-4 h-4" aria-hidden="true" />
      </button>
    </div>
  );
}
