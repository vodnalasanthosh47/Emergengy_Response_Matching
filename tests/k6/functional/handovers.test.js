// Organisation handovers (FR16): pickups waiting to be confirmed, a shelter booking with check-in,
// and the history of past handovers.
//
//   k6 run tests/k6/functional/handovers.test.js

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS } from '../lib/config.js';
import {
  addResource, body, checkin, createRequest, deliver, handoverHistory, handovers, newNeighbourhood, pickup, respond,
  tasks, waitFor, waitForStatus, wrongCode,
} from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

const find = (list, id, kind) => ((list || {}).handovers || []).find((h) => h.request_id === id && (!kind || h.kind === kind));

export default function () {
  const { place, org, vol, user } = newNeighbourhood();
  const water = body(addResource(org.token, { type: 'WATER', ...place, totalQuantity: 100, measuringMetric: 'L' })) || {};
  const shelter = body(addResource(org.token, { type: 'SHELTER', ...place, totalQuantity: 10, measuringMetric: 'beds' })) || {};

  group('a pickup waits for the volunteer, then can be confirmed', () => {
    const created = body(createRequest(user, { type: 'WATER', quantityRequired: 10, measuringMetric: 'L' })) || {};
    const id = created.request_id;
    waitForStatus(user.token, id, ['MATCHED']);

    check(find(body(handovers(org.token)), id, 'PICKUP'), {
      'the pickup is listed': (h) => Boolean(h),
      'not ready until the volunteer accepts': (h) => Boolean(h) && h.ready === false,
    });
    respond(vol.token, id, 'ACCEPT');
    check(find(body(handovers(org.token)), id, 'PICKUP'), { 'ready once accepted': (h) => Boolean(h) && h.ready === true });

    const task = (body(tasks(vol.token)) || []).find((t) => t.request_id === id) || {};
    pickup(org.token, id, water.resource_id, task.pickup_otp);
    deliver(vol.token, id, created.delivery_otp);

    const past = waitFor(() => find(body(handoverHistory(org.token)), id, 'PICKUP'));
    check(past, {
      'it moves to past handovers': (h) => Boolean(h),
      'marked COMPLETED': (h) => Boolean(h) && h.status === 'COMPLETED',
      'with the volunteer who collected': (h) => Boolean(h && h.volunteer && h.volunteer.name),
    });
    check(find(body(handovers(org.token)), id), { 'and leaves the waiting list': (h) => !h });
  });

  group('a shelter booking and check-in', () => {
    const created = body(createRequest(user, { type: 'SHELTER', quantityRequired: 2, measuringMetric: 'beds' })) || {};
    const id = created.request_id;
    check(waitForStatus(user.token, id, ['MATCHED']), {
      'beds booked at the shelter': (r) => r.status === 'MATCHED' && ((r.allocations || [])[0] || {}).resource_id === shelter.resource_id,
    });
    check(find(body(handovers(org.token)), id, 'CHECKIN'), { 'the check-in is listed': (h) => Boolean(h) });
    check(checkin(org.token, id, wrongCode(created.delivery_otp)), { 'wrong code at check-in: 400': (r) => r.status === 400 });
    check(checkin(org.token, id, created.delivery_otp), { 'checked in: COMPLETED': (r) => r.json('status') === 'COMPLETED' });
    check(waitFor(() => find(body(handoverHistory(org.token)), id, 'CHECKIN')), { 'the check-in is in the history': (h) => Boolean(h) });
  });
}
