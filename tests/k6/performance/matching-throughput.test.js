// Matching throughput: requests arrive at a steady rate in one neighbourhood with plenty of stock
// and volunteers. Measures the time from creating a request to MATCHED, i.e. how fast the Matching
// Service works through its queue, and how many requests get matched at all.
//
//   k6 run tests/k6/performance/matching-throughput.test.js
//   k6 run -e RATE=5 -e DURATION=5m -e VOLUNTEERS=40 tests/k6/performance/matching-throughput.test.js
//
// Run several Matching Service replicas (or not) and compare time_to_match.

import http from 'k6/http';
import { check } from 'k6';
import { Rate, Trend } from 'k6/metrics';
import { REQUEST_URL } from '../lib/config.js';
import { addResource, body, createRequest, getRequest, near, newPlace, post, register, setDuty, waitFor } from '../lib/api.js';

const timeToMatch = new Trend('time_to_match', true);
const matched = new Rate('matched');

export const options = {
  scenarios: {
    requests: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 2),
      timeUnit: '1s',
      duration: __ENV.DURATION || '3m',
      preAllocatedVUs: 20,
      maxVUs: 200,
    },
  },
  thresholds: {
    matched: ['rate>0.95'],
    time_to_match: ['p(95)<5000'],
    http_req_failed: ['rate<0.01'],
  },
  setupTimeout: '10m',
};

export function setup() {
  const place = newPlace();
  const org = register('organisation', place);
  addResource(org.token, { type: 'WATER', ...place, totalQuantity: 1000000, measuringMetric: 'L' });
  const volunteers = Number(__ENV.VOLUNTEERS || 20);
  for (let i = 0; i < volunteers; i++) {
    const v = register('volunteer', near(place, 0.002 * Math.random(), 0.002 * Math.random()), { totalCapacity: 100000 });
    setDuty(v.token, true);
  }
  const users = [];
  for (let i = 0; i < 20; i++) users.push(register('user', near(place, 0.003 * Math.random(), 0.003 * Math.random())));
  return { users };
}

const CANCEL_PARAMS = { responseCallback: http.expectedStatuses(200, 409), tags: { name: 'POST /requests/{id}/cancel' } };

export default function ({ users }) {
  const user = users[Math.floor(Math.random() * users.length)];
  const start = Date.now();
  const res = createRequest(user, { type: 'WATER', quantityRequired: 1, measuringMetric: 'L' });
  check(res, { 'request created': (r) => r.status === 201 });
  const id = (body(res) || {}).request_id;
  if (!id) return;

  const done = waitFor(() => (body(getRequest(user.token, id)) || {}).status === 'MATCHED', 60, 0.2);
  matched.add(Boolean(done));
  if (done) timeToMatch.add(Date.now() - start);

  // Free the volunteer and the stock for the next request.
  post(`${REQUEST_URL}/requests/${encodeURIComponent(id)}/cancel`, user.token, undefined, CANCEL_PARAMS);
}
