import type { ReactNode } from 'react';
import { CircleAlert, CircleCheck, Info, TriangleAlert } from 'lucide-react';
import type { Tone } from '../models/tone';
import { cx } from './cx';

const STYLES: Record<Tone, string> = {
  neutral: 'bg-slate-100 text-slate-800',
  info: 'bg-blue-50 text-blue-900',
  success: 'bg-green-50 text-green-900',
  warning: 'bg-amber-50 text-amber-900',
  danger: 'bg-red-50 text-red-900',
};

const ICONS: Record<Tone, ReactNode> = {
  neutral: <Info aria-hidden className="size-5 shrink-0" />,
  info: <Info aria-hidden className="size-5 shrink-0" />,
  success: <CircleCheck aria-hidden className="size-5 shrink-0" />,
  warning: <TriangleAlert aria-hidden className="size-5 shrink-0" />,
  danger: <CircleAlert aria-hidden className="size-5 shrink-0" />,
};

/** A message in the flow of the page. Errors interrupt screen readers; other tones wait their turn. */
export function Alert({ tone = 'info', children, action }: { tone?: Tone; children: ReactNode; action?: ReactNode }) {
  return (
    <div role={tone === 'danger' ? 'alert' : 'status'} className={cx('flex items-start gap-3 rounded-lg p-3 text-sm', STYLES[tone])}>
      {ICONS[tone]}
      <div className="flex-1">{children}</div>
      {action}
    </div>
  );
}
