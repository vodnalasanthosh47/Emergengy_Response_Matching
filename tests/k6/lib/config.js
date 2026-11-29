// Shared settings for the k6 tests: where the services are, and small helpers every test uses.
// Override any URL with an environment variable, e.g. k6 run -e RESOURCE_URL=http://host:8082 ...

import encoding from 'k6/encoding';

export const RESOURCE_URL = __ENV.RESOURCE_URL || 'http://localhost:8082';
export const REQUEST_URL = __ENV.REQUEST_URL || 'http://localhost:8083';
export const NOTIFY_URL = __ENV.NOTIFY_URL || 'http://localhost:8085';

/** The password every test account uses. */
export const PASSWORD = 'correct horse';

/** A value no earlier run used, so tests can be repeated against the same data. */
export function unique(prefix) {
  return `${prefix}.${Date.now().toString(36)}.${__VU}.${__ITER}.${Math.random().toString(36).slice(2, 6)}`;
}

export const JSON_HEADERS = { headers: { 'Content-Type': 'application/json' } };

export function authHeaders(token) {
  return { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` } };
}

/** The claims inside a JWT (not verified: the services do that). */
export function jwtClaims(token) {
  return JSON.parse(encoding.b64decode(token.split('.')[1], 'rawurl', 's'));
}

/** Functional runs: one user, one pass, and any failed check fails the whole run. */
export const FUNCTIONAL_OPTIONS = {
  vus: 1,
  iterations: 1,
  thresholds: { checks: ['rate==1.0'] },
};
