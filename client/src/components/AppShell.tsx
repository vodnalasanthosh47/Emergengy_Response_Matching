import type { ReactNode } from 'react';
import { NavLink } from 'react-router';
import { LifeBuoy, LogOut } from 'lucide-react';
import { cx } from './cx';

export interface NavItem {
  to: string;
  label: string;
  icon: ReactNode;
}

interface Props {
  nav: NavItem[];
  accountLabel: string;
  onSignOut: () => void;
  /** Wider content for desk work (the organisation's tables). */
  wide?: boolean;
  children: ReactNode;
}

/**
 * The signed-in frame. Phones get a top bar and a bottom tab bar within thumb reach; from the
 * md breakpoint the same links move to a sidebar.
 */
export function AppShell({ nav, accountLabel, onSignOut, wide, children }: Props) {
  const link = (item: NavItem, compact: boolean) => (
    <NavLink
      key={item.to}
      to={item.to}
      className={({ isActive }) =>
        cx(
          'flex items-center rounded-lg text-sm',
          compact ? 'min-h-14 flex-1 flex-col justify-center gap-0.5 text-xs' : 'min-h-11 gap-3 px-3',
          isActive ? 'font-semibold text-slate-900' : 'text-slate-600 hover:text-slate-900',
          isActive && !compact && 'bg-slate-200/70',
        )
      }
    >
      <span aria-hidden>{item.icon}</span>
      {item.label}
    </NavLink>
  );

  return (
    <div className="min-h-dvh bg-slate-50 md:flex">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-4 focus:z-50 focus:rounded focus:bg-white focus:px-3 focus:py-2">
        Skip to content
      </a>

      <aside className="hidden w-60 shrink-0 flex-col border-r border-slate-200 bg-slate-100 p-4 md:flex">
        <div className="mb-6 flex items-center gap-2">
          <LifeBuoy aria-hidden className="size-6 text-brand-600" />
          <span className="text-lg font-semibold">ReliefLink</span>
        </div>
        <nav aria-label="Main" className="flex flex-col gap-1">{nav.map((i) => link(i, false))}</nav>
        <div className="mt-auto border-t border-slate-200 pt-4">
          <p className="mb-2 truncate px-3 text-sm text-slate-600">{accountLabel}</p>
          <button type="button" onClick={onSignOut} className="flex min-h-11 w-full items-center gap-3 rounded-lg px-3 text-sm text-slate-700 hover:bg-slate-200/70">
            <LogOut aria-hidden className="size-4" /> Sign out
          </button>
        </div>
      </aside>

      <header className="sticky top-0 z-20 flex items-center justify-between border-b border-slate-200 bg-white/95 px-4 py-2 backdrop-blur md:hidden">
        <div className="flex items-center gap-2">
          <LifeBuoy aria-hidden className="size-5 text-brand-600" />
          <span className="font-semibold">ReliefLink</span>
        </div>
        <button type="button" onClick={onSignOut} className="inline-flex min-h-11 items-center gap-2 rounded-lg px-2 text-sm text-slate-700" aria-label={`Sign out (${accountLabel})`}>
          <LogOut aria-hidden className="size-4" />
        </button>
      </header>

      <main id="main" className="flex-1 px-4 pb-24 pt-4 md:px-8 md:pb-8 md:pt-8">
        <div className={cx('mx-auto', wide ? 'max-w-6xl' : 'max-w-3xl')}>{children}</div>
      </main>

      <nav aria-label="Main" className="fixed inset-x-0 bottom-0 z-20 flex border-t border-slate-200 bg-white pb-[env(safe-area-inset-bottom)] md:hidden">
        {nav.map((i) => link(i, true))}
      </nav>
    </div>
  );
}
