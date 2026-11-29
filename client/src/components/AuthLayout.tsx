import type { ReactNode } from 'react';
import { LifeBuoy } from 'lucide-react';

/** The signed-out frame: brand on top, one narrow column that reads well on any screen. */
export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col items-center bg-slate-50 px-4 py-8 sm:justify-center">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-4 focus:rounded focus:bg-white focus:px-3 focus:py-2">
        Skip to content
      </a>
      <div className="mb-6 flex items-center gap-2 text-slate-900">
        <LifeBuoy aria-hidden className="size-7 text-brand-600" />
        <span className="text-xl font-semibold">ReliefLink</span>
      </div>
      <main id="main" className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-5 sm:p-8">
        {children}
      </main>
    </div>
  );
}
