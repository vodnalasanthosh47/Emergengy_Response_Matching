// Authorization: each role can reach only its own endpoints. Every call below must be refused with
// 403 (logged in, wrong role) or 401 (not logged in), before any work is done.
//
//   k6 run tests/k6/functional/authorization.test.js

import http from 'k6/http';
import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS, REQUEST_URL, RESOURCE_URL, authHeaders } from '../lib/config.js';
import { near, newPlace, register } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

const ID = 'request:k6-nonexistent';

/** [method, url, body] for every endpoint that belongs to one role only. */
const ENDPOINTS = {
  user: [
    ['POST', `${REQUEST_URL}/requests`, { type: 'WATER', quantityRequired: 1, measuringMetric: 'L', lat: 12, lng: 77 }],
    ['GET', `${REQUEST_URL}/requests`],
    ['POST', `${REQUEST_URL}/requests/${ID}/cancel`],
    ['POST', `${REQUEST_URL}/requests/${ID}/retry`],
  ],
  volunteer: [
    ['PUT', `${RESOURCE_URL}/me/duty`, { onDuty: true }],
    ['GET', `${REQUEST_URL}/tasks`],
    ['GET', `${REQUEST_URL}/tasks/history`],
    ['POST', `${REQUEST_URL}/requests/${ID}/respond`, { action: 'ACCEPT' }],
    ['POST', `${REQUEST_URL}/requests/${ID}/start`],
    ['POST', `${REQUEST_URL}/requests/${ID}/deliver`, { delivery_otp: '123456' }],
  ],
  organisation: [
    ['GET', `${RESOURCE_URL}/resources`],
    ['POST', `${RESOURCE_URL}/resources`, { type: 'WATER', is_mobile: false, lat: 12, lng: 77, totalQuantity: 1, measuringMetric: 'L' }],
    ['GET', `${REQUEST_URL}/handovers`],
    ['GET', `${REQUEST_URL}/handovers/history`],
    ['POST', `${REQUEST_URL}/requests/${ID}/pickup`, { resource_id: 'resource:x', pickup_otp: '123456' }],
    ['POST', `${REQUEST_URL}/requests/${ID}/checkin`, { delivery_otp: '123456' }],
  ],
};

function call(method, url, payload, token) {
  const params = token ? authHeaders(token) : { headers: { 'Content-Type': 'application/json' } };
  return http.request(method, url, payload ? JSON.stringify(payload) : null, params);
}

export default function () {
  const place = newPlace();
  const tokens = {
    user: register('user', place).token,
    volunteer: register('volunteer', near(place, 0.01, 0)).token,
    organisation: register('organisation', near(place, 0, 0.01)).token,
  };

  for (const [owner, endpoints] of Object.entries(ENDPOINTS)) {
    group(`${owner}-only endpoints refuse the other roles`, () => {
      for (const [method, url, payload] of endpoints) {
        const path = url.replace(/^https?:\/\/[^/]+/, '');
        for (const role of Object.keys(tokens).filter((r) => r !== owner)) {
          check(call(method, url, payload, tokens[role]), { [`${method} ${path} as ${role}: 403`]: (r) => r.status === 403 });
        }
        check(call(method, url, payload, null), { [`${method} ${path} without a token: 401`]: (r) => r.status === 401 });
      }
    });
  }

  group('a token from another signing key is refused everywhere', () => {
    // header.payload of a real token with a signature made by a different secret.
    const forged = `${tokens.user.split('.').slice(0, 2).join('.')}.c2lnbmVkLWJ5LXNvbWVvbmUtZWxzZQ`;
    check(call('GET', `${RESOURCE_URL}/me`, null, forged), { 'Resource Service: 401': (r) => r.status === 401 });
    check(call('GET', `${REQUEST_URL}/requests`, null, forged), { 'Request Service: 401': (r) => r.status === 401 });
  });
}
