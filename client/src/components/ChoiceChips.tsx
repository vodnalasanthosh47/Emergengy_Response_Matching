import type { ReactNode } from 'react';
import { cx } from './cx';

interface Option<T extends string> {
  value: T;
  label: string;
  icon?: ReactNode;
  description?: string;
}

interface Props<T extends string> {
  legend: string;
  name: string;
  value: T | null;
  options: Option<T>[];
  onChange: (value: T) => void;
  /** "chips" for short choices in a grid, "cards" for choices with a description. */
  layout?: 'chips' | 'cards';
}

/** A radio group drawn as chips or cards: arrow keys move between options, as with any radio group. */
export function ChoiceChips<T extends string>({ legend, name, value, options, onChange, layout = 'chips' }: Props<T>) {
  return (
    <fieldset>
      <legend className="mb-2 text-sm font-medium text-slate-800">{legend}</legend>
      <div className={layout === 'chips' ? 'grid grid-cols-2 gap-2 sm:grid-cols-3' : 'grid gap-3'}>
        {options.map((o) => {
          const checked = o.value === value;
          return (
            <label
              key={o.value}
              className={cx(
                'relative flex min-h-11 cursor-pointer items-center gap-3 rounded-lg border bg-white px-3 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-brand-600',
                layout === 'cards' ? 'py-3' : 'justify-center py-2 text-sm',
                checked ? 'border-brand-600 bg-brand-50 ring-1 ring-brand-600' : 'border-slate-300 hover:border-slate-400',
              )}
            >
              <input type="radio" name={name} value={o.value} checked={checked} onChange={() => onChange(o.value)} className="sr-only" />
              {o.icon && <span aria-hidden className={checked ? 'text-brand-700' : 'text-slate-600'}>{o.icon}</span>}
              <span className={layout === 'cards' ? 'flex-1' : undefined}>
                <span className={cx('block font-medium', checked ? 'text-brand-700' : 'text-slate-900')}>{o.label}</span>
                {o.description && <span className="block text-sm text-slate-600">{o.description}</span>}
              </span>
            </label>
          );
        })}
      </div>
    </fieldset>
  );
}
