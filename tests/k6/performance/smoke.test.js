// Smoke: a couple of users for 30 s, to make sure the script and the system work before a big run.
//
//   k6 run tests/k6/performance/smoke.test.js

import { PERFORMANCE_THRESHOLDS } from '../lib/config.js';
import { journey, setupPool } from '../lib/workload.js';

export const options = {
  vus: 2,
  duration: __ENV.DURATION || '30s',
  thresholds: { ...PERFORMANCE_THRESHOLDS, checks: ['rate==1.0'] },
};

export function setup() {
  return setupPool();
}

export default function (pool) {
  journey(pool);
}
