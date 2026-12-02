// Steady everyday traffic for a fixed time, judged on how few requests fail. The resilience
// scripts in this folder run it while they break something (a storage node, a pod), so the result
// says whether users would have noticed.
//
//   k6 run tests/k6/resilience/steady-traffic.test.js          (normally started by a script)
//   k6 run -e VUS=40 -e DURATION=8m tests/k6/resilience/steady-traffic.test.js

import { journey, setupPool } from '../lib/workload.js';

export const options = {
  vus: Number(__ENV.VUS || 20),
  duration: __ENV.DURATION || '5m',
  thresholds: {
    // A failover takes a few seconds; a short burst of errors in that window is allowed, no more.
    http_req_failed: [`rate<${__ENV.MAX_ERROR_RATE || 0.02}`],
    checks: ['rate>0.98'],
    http_req_duration: ['p(95)<1500'],
  },
  setupTimeout: '5m',
};

export function setup() {
  return setupPool();
}

export default function (pool) {
  journey(pool);
}
