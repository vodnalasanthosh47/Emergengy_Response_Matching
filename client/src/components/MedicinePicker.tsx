import { Pill, X } from 'lucide-react';
import { useEffect, useId, useState, type KeyboardEvent } from 'react';
import { catalogueApi } from '../api/catalogueApi';
import { errorMessage } from '../api/http';
import { searchMedicines, type Medicine } from '../models/medicine';
import { cx } from './cx';

interface Props {
  label: string;
  value: Medicine | null;
  onChange: (m: Medicine | null) => void;
  error?: string | null;
}

/** Picks one entry from the fixed medicine list by typing part of its name or category. */
export function MedicinePicker({ label, value, onChange, error }: Props) {
  const id = useId();
  const listId = `${id}-list`;
  const [all, setAll] = useState<Medicine[]>([]);
  const [problem, setProblem] = useState<string | null>(null);
  const [text, setText] = useState(value?.name ?? '');
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);

  useEffect(() => {
    let live = true;
    catalogueApi.medicines().then((list) => live && setAll(list), (e: unknown) => live && setProblem(errorMessage(e)));
    return () => {
      live = false;
    };
  }, []);

  useEffect(() => setText(value?.name ?? ''), [value]);

  const results = open ? searchMedicines(all, text === value?.name ? '' : text) : [];

  const choose = (m: Medicine) => {
    onChange(m);
    setText(m.name);
    setOpen(false);
    setActive(-1);
  };

  const edit = (next: string) => {
    setText(next);
    setOpen(true);
    setActive(-1);
    if (value) onChange(null); // typing again un-picks the old choice
  };

  const onKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    const n = results.length;
    if (e.key === 'ArrowDown' && n) {
      e.preventDefault();
      setOpen(true);
      setActive((a) => (a + 1) % n);
    } else if (e.key === 'ArrowUp' && n) {
      e.preventDefault();
      setActive((a) => (a <= 0 ? n - 1 : a - 1));
    } else if (e.key === 'Enter' && open && n) {
      e.preventDefault(); // pick the medicine instead of submitting the form
      choose(results[Math.max(active, 0)]!);
    } else if (e.key === 'Escape') {
      setOpen(false);
    }
  };

  const status = !open ? null
    : problem ? problem
    : !all.length ? 'Loading the medicine list…'
    : results.length === 0 ? 'No medicine by that name. Try a shorter or different word.'
    : null;
  const showError = error && !value;

  return (
    <div>
      <label htmlFor={id} className="mb-1 block text-sm font-medium text-slate-800">{label}</label>
      <div className="relative">
        <Pill aria-hidden className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-500" />
        <input
          id={id}
          role="combobox"
          aria-expanded={open}
          aria-controls={listId}
          aria-autocomplete="list"
          aria-activedescendant={active >= 0 ? `${listId}-${active}` : undefined}
          aria-invalid={showError ? true : undefined}
          aria-describedby={showError ? `${id}-error` : undefined}
          autoComplete="off"
          value={text}
          placeholder="Search, e.g. paracetamol, insulin, ORS"
          onChange={(e) => edit(e.target.value)}
          onFocus={() => setOpen(true)}
          onBlur={() => setOpen(false)}
          onKeyDown={onKeyDown}
          className={cx(
            'block min-h-11 w-full rounded-lg border bg-white pl-9 pr-9 text-base text-slate-900 placeholder:text-slate-400 sm:text-sm',
            showError ? 'border-red-500' : 'border-slate-300',
          )}
        />
        {text && (
          <button type="button" aria-label="Clear" onClick={() => edit('')}
            className="absolute right-1 top-1/2 inline-flex size-9 -translate-y-1/2 items-center justify-center rounded-md text-slate-500 hover:text-slate-800">
            <X aria-hidden className="size-4" />
          </button>
        )}
        {open && (results.length > 0 || status) && (
          <ul id={listId} role="listbox" aria-label={`Choices for ${label}`}
            className="absolute inset-x-0 top-full z-30 mt-1 max-h-72 overflow-y-auto rounded-lg border border-slate-200 bg-white py-1 shadow-lg">
            {results.map((m, i) => (
              <li key={m.id} id={`${listId}-${i}`} role="option" aria-selected={i === active}
                onMouseDown={(e) => e.preventDefault()} // keep focus in the input so the click lands
                onClick={() => choose(m)}
                className={cx('cursor-pointer px-3 py-2', i === active ? 'bg-brand-50' : 'hover:bg-slate-50')}>
                <span className="block text-sm font-medium text-slate-900">{m.name}</span>
                <span className="block text-xs text-slate-600">{m.category}</span>
              </li>
            ))}
            {status && <li className="px-3 py-2 text-sm text-slate-600">{status}</li>}
          </ul>
        )}
      </div>
      <p aria-live="polite" className="sr-only">{status ?? ''}</p>
      {showError && <p id={`${id}-error`} className="mt-1 text-xs font-medium text-red-700">{error}</p>}
    </div>
  );
}
