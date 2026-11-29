import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { Toaster, type Toast } from '../components/Toaster';
import { toNotification } from '../models/notification';
import { connectEvents } from '../services/eventStreamService';
import { useSession } from './SessionContext';

type Listener = () => void;

const LiveContext = createContext<{ subscribe: (l: Listener) => () => void; refreshAll: () => void } | null>(null);

/**
 * One event stream per signed-in tab. Screens subscribe to "something changed" and re-read
 * their data; each real event also shows a short toast.
 */
export function LiveUpdatesProvider({ children }: { children: ReactNode }) {
  const { session } = useSession();
  const listeners = useRef(new Set<Listener>());
  const [toasts, setToasts] = useState<Toast[]>([]);
  const nextId = useRef(1);

  const dismiss = useCallback((id: number) => setToasts((ts) => ts.filter((t) => t.id !== id)), []);

  useEffect(() => {
    if (!session) return;
    return connectEvents((e) => {
      listeners.current.forEach((l) => l());
      if (e.kind === 'event') {
        const id = nextId.current++;
        setToasts((ts) => [...ts.slice(-2), { id, message: toNotification(e.event).message }]);
        setTimeout(() => dismiss(id), 6000);
      }
    });
  }, [session, dismiss]);

  const subscribe = useCallback((l: Listener) => {
    listeners.current.add(l);
    return () => {
      listeners.current.delete(l);
    };
  }, []);

  /** Something changed here (not via an event): every subscriber re-reads. */
  const refreshAll = useCallback(() => listeners.current.forEach((l) => l()), []);

  return (
    <LiveContext.Provider value={{ subscribe, refreshAll }}>
      {children}
      <Toaster toasts={toasts} onDismiss={dismiss} />
    </LiveContext.Provider>
  );
}

/** Calls {@code refresh} whenever the backend says something changed. */
export function useLiveRefresh(refresh: () => void): void {
  const ctx = useContext(LiveContext);
  const latest = useRef(refresh);
  latest.current = refresh;
  useEffect(() => ctx?.subscribe(() => latest.current()), [ctx]);
}

/** For a screen that changed shared state itself, so the rest of the app re-reads it too. */
export function useRefreshAll(): () => void {
  const ctx = useContext(LiveContext);
  return ctx?.refreshAll ?? (() => {});
}
