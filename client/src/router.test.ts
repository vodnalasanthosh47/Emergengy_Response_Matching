import { describe, expect, it } from 'vitest';
import { routes } from './router';

const API_PREFIXES = ['/auth/', '/me', '/resources', '/catalogue', '/requests', '/tasks', '/handovers', '/events', '/tracking'];

type Route = { path?: string; children?: Route[] };
const paths = (rs: Route[]): string[] => rs.flatMap((r) => [...(r.path ? [r.path] : []), ...paths(r.children ?? [])]);

describe('routes', () => {
  /** The ingress sends API prefixes to the services: a screen there would break on reload. */
  it('never share a prefix with the API', () => {
    const clashes = paths(routes as Route[]).filter((p) => API_PREFIXES.some((api) => p === api || p.startsWith(api.endsWith('/') ? api : `${api}/`) || p === api.replace(/\/$/, '')));
    expect(clashes).toEqual([]);
  });
});
