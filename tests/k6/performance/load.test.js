// Load: the expected number of users (50 by default) for 10 minutes. Response times (p95) and the
// error rate at normal traffic are the numbers to report.
//
//   k6 run tests/k6/performance/load.test.js
//   k6 run -e VUS=100 -e HOLD=20m tests/k6/performance/load.test.js

import { PERFORMANCE_THRESHOLDS } from '../lib/config.js';
import { journey, setupPool } from '../lib/workload.js';

const VUS = Number(__ENV.VUS || 50);

export const options = {
  stages: [
    { duration: '2m', target: VUS },          // ramp up
    { duration: __ENV.HOLD || '10m', target: VUS }, // hold
    { duration: '1m', target: 0 },            // ramp down
  ],
  thresholds: PERFORMANCE_THRESHOLDS,
  setupTimeout: '5m',
};

export function setup() {
  return setupPool();
}

export default function (pool) {
  journey(pool);
}
