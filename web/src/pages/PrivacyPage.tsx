import { useNavigate } from 'react-router-dom';
import { ArrowLeft, ShieldCheck } from 'lucide-react';
import privacyPolicy from '@shared/legal/privacy_policy.json';
import { AppShell } from '@/components/AppShell';

export function PrivacyPage() {
  const navigate = useNavigate();

  return (
    <AppShell>
      <header className="sticky top-0 z-20 bg-[var(--sd-background)]/95 backdrop-blur-sm px-4 pt-4 pb-3 border-b border-[var(--sd-divider)] flex items-center gap-2">
        <button
          type="button"
          onClick={() => navigate(-1)}
          aria-label="返回"
          className="w-9 h-9 flex items-center justify-center text-[var(--sd-text-secondary)] hover:bg-[var(--sd-surface-variant)] rounded-lg"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>
        <h1 className="text-base font-bold font-reading">隐私协议与数据说明</h1>
      </header>

      <main className="px-4 py-5 space-y-4">
        <section
          className="p-4 bg-[var(--sd-primary-container)]/50 border border-[var(--sd-primary)]/30 space-y-2"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <div className="flex items-center gap-2">
            <ShieldCheck className="w-5 h-5 text-[var(--sd-primary)] shrink-0" />
            <h2 className="text-base font-bold font-reading">{privacyPolicy.title}</h2>
          </div>
          <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
            {privacyPolicy.summary}
          </p>
          <div className="text-[11px] text-[var(--sd-text-muted)]">
            生效日期：{privacyPolicy.effective_date} · 版本 v{privacyPolicy.policy_version}
          </div>
        </section>

        <div className="space-y-3">
          {privacyPolicy.sections.map((section) => (
            <section
              key={section.heading}
              className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-2"
              style={{ borderRadius: 'var(--sd-radius-lg)' }}
            >
              <h3 className="text-sm font-bold">{section.heading}</h3>
              {section.paragraphs.map((p, idx) => (
                <p
                  key={idx}
                  className="text-xs sm:text-sm text-[var(--sd-text-secondary)] leading-relaxed"
                >
                  {p}
                </p>
              ))}
            </section>
          ))}
        </div>

        <section
          className="p-4 bg-[var(--sd-surface)] border border-[var(--sd-border)] space-y-1.5"
          style={{ borderRadius: 'var(--sd-radius-lg)' }}
        >
          <h3 className="text-sm font-bold">开源许可</h3>
          <p className="text-xs text-[var(--sd-text-secondary)] leading-relaxed">
            SinoDrill 基于 GNU General Public License v3.0（GPL-3.0）开源，源代码公开于{' '}
            <a
              href="https://github.com/MTeaCase/SinoDrill"
              target="_blank"
              rel="noreferrer"
              className="text-[var(--sd-primary)] underline"
            >
              github.com/MTeaCase/SinoDrill
            </a>
            。
          </p>
        </section>
      </main>
    </AppShell>
  );
}
