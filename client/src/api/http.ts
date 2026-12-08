/**
 * The one gateway to the backend. Every call goes to the app's own origin (the ingress, or the
 * Vite proxy in development), carries the login token when there is one, and turns any failure
 * into an ApiError with a message that can be shown to a person.
 */

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }

  get isNetwork(): boolean {
    return this.status === 0;
  }
}

type AuthHooks = {
  getToken: () => string | null;
  onUnauthorized: () => void;
};

let auth: AuthHooks = { getToken: () => null, onUnauthorized: () => {} };

/** Called once by the session service, so this layer never imports it (no cycle). */
export function configureAuth(hooks: AuthHooks): void {
  auth = hooks;
}

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE';

async function request<T>(method: Method, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  const token = auth.getToken();
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers['Content-Type'] = 'application/json';

  let res: Response;
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError(0, "Can't reach the server. Check your connection and try again.");
  }

  const text = await res.text();
  const data: unknown = text ? safeJson(text) : undefined;
  if (res.ok) return data as T;

  // A rejected token on a logged-in call means the session is over (expired or revoked).
  if (res.status === 401 && token) auth.onUnauthorized();
  throw new ApiError(res.status, messageFor(res.status, data));
}

function safeJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

/**
 * The services answer {"code": "...", "error": "<a finished sentence>"} (PublicError on the server).
 * A 4xx message is written for people and shown as is. Anything server-side (5xx, or a proxy or
 * ingress page with no JSON) only ever gets a fixed message, whatever the body says.
 */
function messageFor(status: number, data: unknown): string {
  const error = (data as { error?: unknown } | undefined)?.error;
  if (status < 500 && typeof error === 'string' && error) return error;
  if (status === 502 || status === 503 || status === 504) return UNAVAILABLE;
  if (status >= 500) return 'Something went wrong on our side. Please try again.';
  if (status === 429) return 'Too many attempts. Wait a few minutes and try again.';
  if (status === 404) return "We couldn't find what you were looking for.";
  return "That request couldn't be completed.";
}

const UNAVAILABLE = 'ReliefLink is temporarily unavailable. Please try again in a moment.';

/** What to show a person for any failure: an ApiError's message, never a raw JavaScript error. */
export function errorMessage(e: unknown): string {
  return e instanceof ApiError ? e.message : 'Something went wrong. Please try again.';
}

export const http = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body ?? {}),
  put: <T>(path: string, body: unknown) => request<T>('PUT', path, body),
  delete: <T>(path: string) => request<T>('DELETE', path),
};

/** Builds "path?a=1&b=2", leaving out empty values. */
export function withQuery(path: string, params: Record<string, string | undefined>): string {
  const q = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v) q.set(k, v);
  });
  const s = q.toString();
  return s ? `${path}?${s}` : path;
}
