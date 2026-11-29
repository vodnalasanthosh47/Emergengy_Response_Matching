import { useId, useState } from 'react';
import { cx } from './cx';

interface Props {
  label: string;
  value: string;
  onChange: (value: string) => void;
  length?: number;
  error?: string | null;
  hint?: string;
  autoFocus?: boolean;
}

/**
 * A one-time code entry. It is one real input (so paste, autofill from SMS/email and screen
 * readers all work) drawn as separate boxes.
 */
export function OtpInput({ label, value, onChange, length = 6, error, hint, autoFocus }: Props) {
  const id = useId();
  const [focused, setFocused] = useState(false);
  const describedBy = [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ') || undefined;
  return (
    <div>
      <label htmlFor={id} className="mb-1 block text-sm font-medium text-slate-800">{label}</label>
      <div className="relative max-w-xs">
        <div aria-hidden className="grid gap-2" style={{ gridTemplateColumns: `repeat(${length}, minmax(0, 1fr))` }}>
          {Array.from({ length }, (_, i) => (
            <div
              key={i}
              className={cx(
                'flex h-12 items-center justify-center rounded-lg border bg-white font-mono text-xl text-slate-900',
                error ? 'border-red-500' : focused && i === Math.min(value.length, length - 1) ? 'border-slate-900 ring-2 ring-brand-600' : 'border-slate-300',
              )}
            >
              {value[i] ?? ''}
            </div>
          ))}
        </div>
        <input
          id={id}
          value={value}
          onChange={(e) => onChange(e.target.value.replace(/\D/g, '').slice(0, length))}
          onFocus={() => setFocused(true)}
          onBlur={() => setFocused(false)}
          inputMode="numeric"
          autoComplete="one-time-code"
          pattern="[0-9]*"
          maxLength={length}
          autoFocus={autoFocus}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          className="absolute inset-0 h-full w-full cursor-text opacity-0"
        />
      </div>
      {hint && !error && <p id={`${id}-hint`} className="mt-1 text-xs text-slate-600">{hint}</p>}
      {error && <p id={`${id}-error`} className="mt-1 text-xs font-medium text-red-700">{error}</p>}
    </div>
  );
}
