// Health: every service is up, and the storage cluster has elected a primary for each shard.
//
//   k6 run tests/k6/functional/health.test.js
//
// On Kubernetes, where only the ingress is reachable, run with -e SKIP_INTERNAL=1 to check the
// three public services only.

import http from 'k6/http';
import { check, group } from 'k6';
import {
  COORDINATOR_URL, FUNCTIONAL_OPTIONS, INTERNAL_TOKEN, MATCHING_URL, NOTIFY_URL, REQUEST_URL, RESOURCE_URL,
} from '../lib/config.js';

export const options = FUNCTIONAL_OPTIONS;

const SERVICES = {
  'Resource Service': RESOURCE_URL,
  'Request Service': REQUEST_URL,
  'Notification Service': NOTIFY_URL,
  ...(__ENV.SKIP_INTERNAL ? {} : { 'Matching Service': MATCHING_URL }),
};

export default function () {
  group('every Spring service reports UP', () => {
    for (const [name, url] of Object.entries(SERVICES)) {
      const res = http.get(`${url}/actuator/health`);
      check(res, {
        [`${name}: 200`]: (r) => r.status === 200,
        [`${name}: UP`]: (r) => r.json('status') === 'UP',
      });
    }
  });

  if (__ENV.SKIP_INTERNAL) return;

  group('the storage cluster is ready', () => {
    check(http.get(`${COORDINATOR_URL}/health`), { 'Coordinator: 200': (r) => r.status === 200 });

    const view = http.get(`${COORDINATOR_URL}/internal/cluster`, { headers: { 'X-Internal-Token': INTERNAL_TOKEN } });
    check(view, {
      'cluster view: 200 with the internal token': (r) => r.status === 200,
      'cluster view: 3 shards': (r) => r.json('shards').length === 3,
      'cluster view: every shard has a primary': (r) => r.json('shards').every((s) => Boolean(s.primary)),
      'cluster view: 6 storage nodes': (r) => r.json('nodes').length === 6,
    });

    const refused = http.get(`${COORDINATOR_URL}/internal/cluster`);
    check(refused, { 'cluster view: refused without the internal token': (r) => r.status === 401 || r.status === 403 });
  });
}
