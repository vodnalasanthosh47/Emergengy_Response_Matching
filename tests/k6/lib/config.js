// Shared settings for the k6 tests: where the services are, and small helpers every test uses.
// Override any URL with an environment variable, e.g. k6 run -e RESOURCE_URL=http://host:8082 ...
// Behind the Kubernetes ingress, point all three service URLs at the ingress (-e BASE_URL=...).

import encoding from 'k6/encoding';

const BASE_URL = __ENV.BASE_URL;

export const RESOURCE_URL = __ENV.RESOURCE_URL || BASE_URL || 'http://localhost:8082';
export const REQUEST_URL = __ENV.REQUEST_URL || BASE_URL || 'http://localhost:8083';
export const NOTIFY_URL = __ENV.NOTIFY_URL || BASE_URL || 'http://localhost:8085';
export const MATCHING_URL = __ENV.MATCHING_URL || 'http://localhost:8084';
export const COORDINATOR_URL = __ENV.COORDINATOR_URL || 'http://localhost:8091';
export const MAILPIT_URL = __ENV.MAILPIT_URL || 'http://localhost:8025';
export const INTERNAL_TOKEN = __ENV.INTERNAL_TOKEN || 'local-dev-token';

/** The WebSocket form of the Notification Service's URL. */
export const NOTIFY_WS_URL = NOTIFY_URL.replace(/^http/, 'ws');

/** The password every test account uses. */
export const PASSWORD = 'correct horse';

let counter = 0;

/**
 * A value no earlier run used, so tests can be repeated against the same data. Works in setup()
 * too, where k6 has no iteration number.
 */
export function unique(prefix) {
  const iter = typeof __ITER === 'undefined' ? 's' : __ITER;
  counter += 1;
  return `${prefix}.${Date.now().toString(36)}.${__VU}.${iter}.${counter}.${Math.random().toString(36).slice(2, 6)}`;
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

/** What every performance test must meet, whatever its shape. */
export const PERFORMANCE_THRESHOLDS = {
  http_req_failed: ['rate<0.01'],
  http_req_duration: ['p(95)<800'],
  checks: ['rate>0.99'],
};
