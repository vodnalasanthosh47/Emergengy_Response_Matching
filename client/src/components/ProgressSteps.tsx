import { Check } from 'lucide-react';
import type { ProgressStep } from '../models/emergencyRequest';
import { cx } from './cx';

/** A request's progress as an ordered list; the current step is marked for screen readers. */
export function ProgressSteps({ steps }: { steps: ProgressStep[] }) {
  return (
    <ol className="flex flex-wrap gap-x-1 gap-y-2 text-xs" aria-label="Progress">
      {steps.map((s, i) => (
        <li key={s.label} aria-current={s.state === 'current' ? 'step' : undefined} className="flex items-center gap-1">
          <span
            className={cx(
              'inline-flex items-center gap-1 rounded-full px-2 py-1',
              s.state === 'done' && 'bg-green-50 text-green-800',
              s.state === 'current' && 'bg-blue-600 font-medium text-white',
              s.state === 'todo' && 'bg-slate-100 text-slate-600',
            )}
          >
            {s.state === 'done' && <Check aria-hidden className="size-3" />}
            {s.label}
            {s.state === 'done' && <span className="sr-only">(done)</span>}
          </span>
          {i < steps.length - 1 && <span aria-hidden className="text-slate-400">›</span>}
        </li>
      ))}
    </ol>
  );
}
