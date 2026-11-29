import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import type { Session } from '../models/session';
import { sessionService } from '../services/sessionService';

interface SessionState {
  session: Session | null;
  signIn: (token: string) => Session;
  signOut: () => void;
}

const SessionContext = createContext<SessionState | null>(null);

/** Makes the signed-in session available to every screen, and re-renders when it changes. */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState(() => sessionService.session);
  useEffect(() => sessionService.subscribe(setSession), []);
  const value: SessionState = {
    session,
    signIn: (token) => sessionService.signIn(token),
    signOut: () => sessionService.signOut(),
  };
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionState {
  const ctx = useContext(SessionContext);
  if (!ctx) throw new Error('useSession must be used inside SessionProvider');
  return ctx;
}
