import { isRole, type Role } from './role';

/** Who is signed in, read from the login token (HS256 JWT {sub, role, tv, exp}). */
export interface Session {
  accountId: string;
  role: Role;
  token: string;
  expiresAt: Date;
}

/**
 * Reads the token's claims without checking the signature: the services check it on every call.
 * Returns null for anything that is not a usable login token.
 */
export function sessionFromToken(token: string): Session | null {
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  try {
    const json = atob(parts[1]!.replace(/-/g, '+').replace(/_/g, '/'));
    const claims = JSON.parse(json) as { sub?: unknown; role?: unknown; exp?: unknown };
    if (typeof claims.sub !== 'string' || !isRole(claims.role) || typeof claims.exp !== 'number') return null;
    return { accountId: claims.sub, role: claims.role, token, expiresAt: new Date(claims.exp * 1000) };
  } catch {
    return null;
  }
}

export function isExpired(session: Session, now = new Date()): boolean {
  return session.expiresAt.getTime() <= now.getTime();
}
