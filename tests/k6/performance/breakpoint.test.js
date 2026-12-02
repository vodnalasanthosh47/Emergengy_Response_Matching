// Breakpoint: raise the arrival rate steadily (visits per second, not users) until the system
// fails, then stop. The rate at which it stopped is the system's capacity on this setup.
//
//   k6 run tests/k6/performance/breakpoint.test.js
//   k6 run -e MAX_RATE=1000 -e RAMP=30m tests/k6/performance/breakpoint.test.js

import { journey, setupPool } from '../lib/workload.js';

export const options = {
  scenarios: {
    breakpoint: {
      executor: 'ramping-arrival-rate',
      startRate: 5,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: Number(__ENV.MAX_VUS || 2000),
      stages: [{ duration: __ENV.RAMP || '20m', target: Number(__ENV.MAX_RATE || 500) }],
    },
  },
  thresholds: {
    // abortOnFail stops the run the moment the system is past its limit
    http_req_failed: [{ threshold: 'rate<0.05', abortOnFail: true, delayAbortEval: '30s' }],
    http_req_duration: [{ threshold: 'p(95)<2000', abortOnFail: true, delayAbortEval: '30s' }],
  },
  setupTimeout: '5m',
};

export function setup() {
  return setupPool();
}

export default function (pool) {
  journey(pool);
}
