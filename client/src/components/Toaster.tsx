import { X } from 'lucide-react';

export interface Toast {
  id: number;
  message: string;
}

/** Short notices for live events, read out politely. Above the phone tab bar, top-right on desktop. */
export function Toaster({ toasts, onDismiss }: { toasts: Toast[]; onDismiss: (id: number) => void }) {
  return (
    <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-20 z-40 flex flex-col items-center gap-2 px-4 md:bottom-auto md:left-auto md:right-6 md:top-6 md:items-end">
      {toasts.map((t) => (
        <div key={t.id} className="pointer-events-auto flex w-full max-w-sm items-center gap-3 rounded-lg bg-slate-900 px-4 py-3 text-sm text-white shadow-lg">
          <span className="flex-1">{t.message}</span>
          <button type="button" onClick={() => onDismiss(t.id)} aria-label="Dismiss" className="inline-flex size-8 items-center justify-center rounded text-slate-300 hover:text-white">
            <X aria-hidden className="size-4" />
          </button>
        </div>
      ))}
    </div>
  );
}
