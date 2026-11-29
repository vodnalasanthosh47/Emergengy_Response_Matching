import { useId, type InputHTMLAttributes, type ReactNode } from 'react';
import { cx } from './cx';

interface Props extends Omit<InputHTMLAttributes<HTMLInputElement>, 'id'> {
  label: string;
  hint?: ReactNode;
  error?: string | null;
  /** Visually hide the label (it is still read out). */
  hideLabel?: boolean;
}

/** A labelled input; the hint and error are tied to it so screen readers announce them. */
export function TextField({ label, hint, error, hideLabel, className, ...input }: Props) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  return (
    <div className={className}>
      <label htmlFor={id} className={cx('mb-1 block text-sm font-medium text-slate-800', hideLabel && 'sr-only')}>
        {label}
      </label>
      <input
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={[hintId, errorId].filter(Boolean).join(' ') || undefined}
        className={cx(
          'block min-h-11 w-full rounded-lg border bg-white px-3 text-base text-slate-900 placeholder:text-slate-400 sm:text-sm',
          error ? 'border-red-500' : 'border-slate-300',
        )}
        {...input}
      />
      {hint && !error && <p id={hintId} className="mt-1 text-xs text-slate-600">{hint}</p>}
      {error && <p id={errorId} className="mt-1 text-xs font-medium text-red-700">{error}</p>}
    </div>
  );
}
