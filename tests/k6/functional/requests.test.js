// Request lifecycle (FR08–FR10): a person asks for help, the Matching Service matches it, they see
// it in their list and can cancel it, which gives the stock back.
//
//   k6 run tests/k6/functional/requests.test.js

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS } from '../lib/config.js';
import {
  addResource, body, cancelRequest, createRequest, getRequest, getResource, listRequests, newNeighbourhood, register,
  waitFor, waitForStatus,
} from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

export default function () {
  const { place, org, vol, user } = newNeighbourhood();
  const water = body(addResource(org.token, { type: 'WATER', ...place, totalQuantity: 100, measuringMetric: 'L' })) || {};

  group('invalid requests are refused', () => {
    const cases = {
      'no type': { quantityRequired: 5, measuringMetric: 'L' },
      'unknown type': { type: 'GOLD', quantityRequired: 5, measuringMetric: 'kg' },
      'negative quantity': { type: 'WATER', quantityRequired: -1, measuringMetric: 'L' },
      'latitude out of range': { type: 'WATER', quantityRequired: 5, measuringMetric: 'L', lat: 123 },
    };
    for (const [name, fields] of Object.entries(cases)) {
      check(createRequest(user, fields), { [`${name}: 400`]: (r) => r.status === 400 });
    }
  });

  let request = null;
  group('a new request is matched', () => {
    const res = createRequest(user, { type: 'WATER', quantityRequired: 20, measuringMetric: 'L', details: [{ note: 'k6' }] });
    request = body(res) || {};
    check(res, {
      'created: 201': (r) => r.status === 201,
      'has an ID': () => typeof request.request_id === 'string',
      'the person gets a delivery code': () => /^\d{6}$/.test(request.delivery_otp || ''),
    });

    const matched = waitForStatus(user.token, request.request_id, ['MATCHED']);
    check(matched, {
      'status becomes MATCHED': (r) => r.status === 'MATCHED',
      'allocated from the nearby organisation': (r) => ((r.allocations || [])[0] || {}).resource_id === water.resource_id,
      'a volunteer is assigned': (r) => r.assigned_volunteer_id === vol.id,
      // who the volunteer is stays hidden until they accept
      'the person is not told who yet': (r) => r.volunteer === undefined || r.volunteer === null,
    });
    check(body(getResource(org.token, water.resource_id)), {
      'the stock is reserved (100 → 80 L)': (r) => r.quantityAvailable === 80,
    });
  });

  group('the person sees it, nobody unrelated does', () => {
    check(listRequests(user.token), {
      'listed under my requests': (r) => (r.json('requests') || []).some((x) => x.request_id === request.request_id),
    });
    const stranger = register('user', place);
    check(getRequest(stranger.token, request.request_id), { 'another person: 403': (r) => r.status === 403 });
    check(getRequest(vol.token, request.request_id), { 'the assigned volunteer may look: 200': (r) => r.status === 200 });
  });

  group('cancelling gives the stock back', () => {
    check(cancelRequest(user.token, request.request_id), { 'cancelled': (r) => r.json('status') === 'CANCELLED' });
    const restored = waitFor(() => body(getResource(org.token, water.resource_id)).quantityAvailable === 100);
    check(restored, { 'stock back to 100 L': (ok) => ok === true });
    check(cancelRequest(user.token, request.request_id), {
      'cancelling again is harmless (still CANCELLED)': (r) => r.status === 200 && r.json('status') === 'CANCELLED',
    });
  });
}
