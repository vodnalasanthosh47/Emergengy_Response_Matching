// A volunteer's tasks (FR11–FR15): accept an offer, collect with the pickup code, deliver with the
// person's code; turning an offer down; and a transport trip. Stock and capacity are settled after.
//
//   k6 run tests/k6/functional/delivery.test.js

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS } from '../lib/config.js';
import {
  addResource, body, cancelRequest, createRequest, deliver, getRequest, getResource, me, near, newNeighbourhood,
  pickup, register, respond, setDuty, startTrip, taskHistory, tasks, waitFor, waitForStatus, wrongCode,
} from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

export default function () {
  const { place, org, vol, user } = newNeighbourhood();
  const water = body(addResource(org.token, { type: 'WATER', ...place, totalQuantity: 100, measuringMetric: 'L' })) || {};

  group('a delivery from offer to doorstep', () => {
    const created = body(createRequest(user, { type: 'WATER', quantityRequired: 20, measuringMetric: 'L' })) || {};
    const id = created.request_id;
    check(waitForStatus(user.token, id, ['MATCHED']), { 'matched': (r) => r.status === 'MATCHED' });

    const task = (body(tasks(vol.token)) || []).find((t) => t.request_id === id) || {};
    check(task, {
      'the task is on the volunteer\'s list': (t) => t.request_id === id,
      'it has a pickup code': (t) => /^\d{6}$/.test(t.pickup_otp || ''),
      'it says where to collect': (t) => Boolean(((t.pickups || [])[0] || {}).organisation),
    });

    check(respond(vol.token, id, 'ACCEPT'), { 'accepted': (r) => r.json('status') === 'ACCEPTED' });
    check(respond(vol.token, id, 'ACCEPT'), {
      'accepting twice is harmless (still ACCEPTED)': (r) => r.status === 200 && r.json('status') === 'ACCEPTED',
    });

    check(pickup(org.token, id, water.resource_id, wrongCode(task.pickup_otp)), { 'wrong pickup code: 400': (r) => r.status === 400 });
    check(pickup(org.token, id, water.resource_id, task.pickup_otp), { 'collected: IN_TRANSIT': (r) => r.json('status') === 'IN_TRANSIT' });

    check(deliver(vol.token, id, wrongCode(created.delivery_otp)), { 'wrong delivery code: 400': (r) => r.status === 400 });
    check(deliver(vol.token, id, created.delivery_otp), { 'delivered: COMPLETED': (r) => r.json('status') === 'COMPLETED' });

    const settled = waitFor(() => {
      const v = body(me(vol.token)) || {};
      return v.currentCapacity === 50 && v.successfulRuns === 1 ? v : null;
    });
    check(settled, { 'volunteer capacity back and the run counted': (v) => Boolean(v) });
    const stock = body(getResource(org.token, water.resource_id)) || {};
    check(stock, {
      'stock stays deducted (80 L)': (r) => r.quantityAvailable === 80,
      'no reservation left behind': (r) => Object.keys(r.reservations || {}).length === 0,
    });
    check(body(taskHistory(vol.token)) || [], {
      'it shows in the volunteer\'s past tasks': (h) => (h[0] || {}).request_id === id && h[0].status === 'COMPLETED',
    });
  });

  group('a volunteer who turns an offer down is not offered it again', () => {
    const id = (body(createRequest(user, { type: 'WATER', quantityRequired: 5, measuringMetric: 'L' })) || {}).request_id;
    waitForStatus(user.token, id, ['MATCHED']);
    check(respond(vol.token, id, 'REJECT'), { 'rejected: 200': (r) => r.status === 200 });
    const after = waitFor(() => {
      const r = body(getRequest(user.token, id)) || {};
      return r.status !== 'MATCHED' || r.assigned_volunteer_id !== vol.id ? r : null;
    }, 10);
    check(after, { 'not given back to the same volunteer': (r) => Boolean(r) && r.assigned_volunteer_id !== vol.id });
    check(respond(vol.token, id, 'ACCEPT'), { 'cannot accept it after rejecting': (r) => r.status >= 400 });
    cancelRequest(user.token, id);
  });

  group('a transport trip', () => {
    // A fresh driver, so the earlier rejection does not matter. The first one goes off duty.
    setDuty(vol.token, false);
    const driver = register('volunteer', near(place, 0.004, 0.004));
    setDuty(driver.token, true);
    const created = body(createRequest(user, {
      type: 'TRANSPORT', quantityRequired: 2, measuringMetric: 'seats', destination: near(place, 0.05, 0.05),
    })) || {};
    const id = created.request_id;
    check(waitForStatus(user.token, id, ['MATCHED']), {
      'a driver is matched': (r) => r.status === 'MATCHED' && r.assigned_volunteer_id === driver.id,
    });
    respond(driver.token, id, 'ACCEPT');
    const pickupOtp = body(getRequest(user.token, id))?.pickup_otp;
    check(body(getRequest(driver.token, id)) || {}, { 'the driver never sees the pickup code': (r) => r.pickup_otp === undefined });
    check(startTrip(driver.token, id, pickupOtp), { 'trip started with the passenger\'s code: IN_TRANSIT': (r) => r.json('status') === 'IN_TRANSIT' });
    check(deliver(driver.token, id, created.delivery_otp), { 'arrived: COMPLETED': (r) => r.json('status') === 'COMPLETED' });
  });
}
