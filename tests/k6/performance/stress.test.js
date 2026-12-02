// Stress: keep adding users past normal traffic (100 → 200 → 400) to see where the system slows
// down and what gives first. Watch the services' CPU and the Coordinator while it runs. The run
// stops early once more than 10% of requests fail.
//
//   k6 run tests/k6/performance/stress.test.js

import { journey, setupPool } from '../lib/workload.js';

const STEP = __ENV.STEP || '3m';

export const options = {
  stages: [
    { duration: '1m', target: 50 },
    { duration: STEP, target: 50 },
    { duration: '1m', target: 100 },
    { duration: STEP, target: 100 },
    { duration: '1m', target: 200 },
    { duration: STEP, target: 200 },
    { duration: '1m', target: 400 },
    { duration: STEP, target: 400 },
    { duration: '2m', target: 0 },  // recovery: does it come back down cleanly?
  ],
  thresholds: {
    http_req_failed: [{ threshold: 'rate<0.10', abortOnFail: true, delayAbortEval: '30s' }],
    http_req_duration: ['p(95)<2000'],
  },
  setupTimeout: '5m',
};

export function setup() {
  return setupPool();
}

export default function (pool) {
  journey(pool);
}
