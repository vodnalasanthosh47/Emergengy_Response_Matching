import { LoaderCircle } from 'lucide-react';

/** A loading placeholder that tells screen readers what is happening. */
export function Spinner({ label = 'Loading' }: { label?: string }) {
  return (
    <div role="status" className="flex items-center justify-center gap-2 py-10 text-sm text-slate-600">
      <LoaderCircle aria-hidden className="size-5 animate-spin" />
      <span>{label}…</span>
    </div>
  );
}
