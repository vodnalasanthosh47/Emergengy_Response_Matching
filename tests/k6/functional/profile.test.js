// Profile and address (FR02): change details and address, the volunteer's duty switch, and a
// password change that signs out every older session.
//
//   k6 run tests/k6/functional/profile.test.js

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS, PASSWORD } from '../lib/config.js';
import { body, login, me, near, newPlace, register, setDuty, updateMe } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

export default function () {
  const place = newPlace();
  const user = register('user', place);
  const vol = register('volunteer', near(place, 0.01, 0));

  group('details can be changed, one field at a time', () => {
    const res = updateMe(user.token, { name: 'Asha Rao', contact: '+91 98450 11111' });
    check(res, {
      'PUT /me: 200': (r) => r.status === 200,
      'name changed': (r) => r.json('name') === 'Asha Rao',
      'contact changed': (r) => r.json('contact') === '+91 98450 11111',
    });
    check(me(user.token), { 'the change is saved': (r) => r.json('name') === 'Asha Rao' });
  });

  group('the address can be changed later, and gets a new geohash', () => {
    const before = body(me(user.token)).location;
    const moved = near(place, 0.3, 0.3);
    const res = updateMe(user.token, moved);
    const after = body(res) || {};
    check(res, {
      'new address: 200': (r) => r.status === 200,
      'new address saved': () => after.location && Math.abs(after.location.lat - moved.lat) < 1e-9
        && Math.abs(after.location.lng - moved.lng) < 1e-9,
      'geohash follows the address': () => after.location && after.location.geoCell !== before.geoCell,
    });
    check(updateMe(user.token, { lat: moved.lat }), { 'lat without lng: 400': (r) => r.status === 400 });
    check(updateMe(user.token, { lat: 123, lng: 77 }), { 'latitude out of range: 400': (r) => r.status === 400 });
  });

  group('a volunteer can change capacity, seats and address too', () => {
    const res = updateMe(vol.token, { totalCapacity: 80, transportSeats: 4, ...near(place, 0.02, 0) });
    check(res, {
      'volunteer update: 200': (r) => r.status === 200,
      'capacity changed': (r) => r.json('totalCapacity') === 80,
      'seats changed': (r) => r.json('transportSeats') === 4,
    });
  });

  group('the duty switch', () => {
    check(setDuty(vol.token, true), { 'on duty: AVAILABLE': (r) => r.json('available_status') === 'AVAILABLE' });
    check(setDuty(vol.token, false), { 'off duty: not AVAILABLE': (r) => r.json('available_status') !== 'AVAILABLE' });
    check(setDuty(user.token, true), { 'users have no duty switch: 403': (r) => r.status === 403 });
  });

  group('a password change signs out older sessions', () => {
    const newPassword = 'a brand new pass';
    check(updateMe(user.token, { newPassword }), { 'without the old password: 400': (r) => r.status === 400 });
    check(updateMe(user.token, { oldPassword: 'not it at all', newPassword }), {
      'with a wrong old password: refused': (r) => r.status === 400 || r.status === 401 || r.status === 403,
    });

    const res = updateMe(user.token, { oldPassword: PASSWORD, newPassword });
    const fresh = (body(res) || {}).token;
    check(res, {
      'password changed: 200': (r) => r.status === 200,
      'a new token comes back': () => typeof fresh === 'string',
    });
    check(me(user.token), { 'the old token stops working: 401': (r) => r.status === 401 });
    check(me(fresh), { 'the new token works': (r) => r.status === 200 });
    check(login(user.email, PASSWORD), { 'the old password is refused': (r) => r.status === 401 });
    check(login(user.email, newPassword), { 'the new password logs in': (r) => r.status === 200 });
  });
}
