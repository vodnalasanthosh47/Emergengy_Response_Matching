import { configureAuth } from '../api/http';
import { isExpired, sessionFromToken, type Session } from '../models/session';

const STORAGE_KEY = 'relieflink.token';

type Listener = (session: Session | null) => void;

/**
 * Keeps the signed-in session: in memory, in sessionStorage (so a reload stays signed in), and
 * wired into the HTTP gateway. A 401 on a signed-in call ends the session.
 *
 * sessionStorage, not localStorage: each tab keeps its own login, so a volunteer and a user can be
 * signed in side by side in one browser (and one tab's login never silently replaces another's).
 */
class SessionService {
  private current: Session | null = null;
  private listeners = new Set<Listener>();

  constructor() {
    this.current = this.load();
    configureAuth({
      getToken: () => this.current?.token ?? null,
      onUnauthorized: () => this.signOut(),
    });
  }

  get session(): Session | null {
    if (this.current && isExpired(this.current)) this.signOut();
    return this.current;
  }

  /** Starts a session from a token the Resource Service issued. */
  signIn(token: string): Session {
    const session = sessionFromToken(token);
    if (!session) throw new Error('The server sent an unusable token');
    this.current = session;
    write(token);
    this.emit();
    return session;
  }

  signOut(): void {
    if (!this.current) return;
    this.current = null;
    write(null);
    this.emit();
  }

  subscribe(listener: Listener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  private load(): Session | null {
    const token = read();
    const session = token ? sessionFromToken(token) : null;
    return session && !isExpired(session) ? session : null;
  }

  private emit(): void {
    this.listeners.forEach((l) => l(this.current));
  }
}

/** Storage can be unavailable (private mode, blocked site data): the app still works for the tab. */
function read(): string | null {
  try {
    return sessionStorage.getItem(STORAGE_KEY);
  } catch {
    return null;
  }
}

function write(token: string | null): void {
  try {
    if (token) sessionStorage.setItem(STORAGE_KEY, token);
    else sessionStorage.removeItem(STORAGE_KEY);
  } catch {
    // ignore: the session still lives in memory
  }
}

export const sessionService = new SessionService();
