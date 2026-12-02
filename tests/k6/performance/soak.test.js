// Soak: moderate traffic for a long time (2 h by default). Looks for what only shows up slowly:
// memory leaks, connections piling up, storage growing slower. Compare the first and last
// minutes, and watch memory in Grafana or `kubectl top pods` while it runs.
//
//   k6 run tests/k6/performance/soak.test.js
//   k6 run -e VUS=20 -e HOLD=4h tests/k6/performance/soak.test.js

import { PERFORMANCE_THRESHOLDS } from '../lib/config.js';
import { journey, setupPool } from '../lib/workload.js';

const VUS = Number(__ENV.VUS || 30);

export const options = {
  stages: [
    { duration: '2m', target: VUS },
    { duration: __ENV.HOLD || '2h', target: VUS },
    { duration: '2m', target: 0 },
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
