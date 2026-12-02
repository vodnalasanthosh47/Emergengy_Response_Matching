// Spike: from a handful of users to 300 in ten seconds, as after a disaster announcement, then back.
// Does the system survive the rush, and does it recover once it passes?
//
//   k6 run tests/k6/performance/spike.test.js
//   k6 run -e PEAK=500 tests/k6/performance/spike.test.js

import exec from 'k6/execution';
import { journey, setupPool } from '../lib/workload.js';

const PEAK = Number(__ENV.PEAK || 300);

export const options = {
  stages: [
    { duration: '1m', target: 5 },     // quiet
    { duration: '10s', target: PEAK }, // the spike
    { duration: '1m', target: PEAK },  // hold the rush
    { duration: '10s', target: 5 },    // drop back
    { duration: '2m', target: 5 },     // recovery
  ],
  thresholds: {
    http_req_failed: ['rate<0.05'],
    http_req_duration: ['p(95)<3000'],
    // after the spike, quiet traffic should be fast again
    'http_req_duration{stage:recovery}': ['p(95)<800'],
  },
  setupTimeout: '5m',
};

export function setup() {
  return setupPool();
}

// Tags requests made in the last stage, so the recovery threshold above sees only those.
const RECOVERY_AFTER_MS = (60 + 10 + 60 + 10) * 1000;

export default function (pool) {
  if (Date.now() - exec.scenario.startTime > RECOVERY_AFTER_MS) {
    exec.vu.metrics.tags.stage = 'recovery';
  }
  journey(pool);
}
