interface SwitchProps {
  checked: boolean;
  onCheckedChange: (checked: boolean) => void;
  disabled?: boolean;
  ariaLabel?: string;
  id?: string;
}

/**
 * Accessible 44×24px pill toggle switch matching SinoDrill design tokens across all 4 themes.
 */
export function Switch({
  checked,
  onCheckedChange,
  disabled = false,
  ariaLabel,
  id,
}: SwitchProps) {
  return (
    <button
      id={id}
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={ariaLabel}
      disabled={disabled}
      onClick={() => {
        if (!disabled) onCheckedChange(!checked);
      }}
      className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full border transition-colors ${
        checked
          ? 'bg-[var(--sd-primary)] border-[var(--sd-primary)]'
          : 'bg-[var(--sd-surface-variant)] border-[var(--sd-border)]'
      } ${disabled ? 'cursor-not-allowed opacity-60' : 'cursor-pointer'}`}
      style={{ transitionDuration: 'var(--sd-motion-fast, 150ms)' }}
    >
      <span
        className={`pointer-events-none inline-block h-[18px] w-[18px] rounded-full shadow-xs transition-transform ${
          checked
            ? 'translate-x-[22px] bg-[var(--sd-on-primary)]'
            : 'translate-x-[2px] bg-[var(--sd-text-muted)]'
        }`}
        style={{ transitionDuration: 'var(--sd-motion-fast, 150ms)' }}
      />
    </button>
  );
}
