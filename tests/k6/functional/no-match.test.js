// No match (FR10): with nothing nearby, a request keeps searching (attempt counted, retry
// scheduled) instead of failing. After MATCH_WINDOW it becomes UNFULFILLED, and the person can retry.
//
//   k6 run tests/k6/functional/no-match.test.js
//
// The UNFULFILLED part needs the Matching Service started with a short window, e.g. MATCH_WINDOW=20s,
// and then: k6 run -e SHORT_MATCH_WINDOW=1 tests/k6/functional/no-match.test.js
// (the second attempt comes from the 30 s retry queue, so allow about a minute).

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS } from '../lib/config.js';
import { body, cancelRequest, createRequest, getRequest, newPlace, register, retryRequest, waitFor, waitForStatus } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

export default function () {
  // A place with no organisations or volunteers at all.
  const user = register('user', newPlace());
  const id = (body(createRequest(user, { type: 'FOOD', quantityRequired: 5, measuringMetric: 'kg' })) || {}).request_id;

  group('with nothing nearby the request keeps searching', () => {
    const tried = waitFor(() => {
      const r = body(getRequest(user.token, id)) || {};
      return r.matchAttempts >= 1 ? r : null;
    });
    check(tried, {
      'an attempt is counted': (r) => Boolean(r),
      'still PENDING (a retry is scheduled)': (r) => Boolean(r) && r.status === 'PENDING',
      'no volunteer assigned': (r) => Boolean(r) && !r.assigned_volunteer_id,
    });
    check(retryRequest(user.token, id), {
      'retry while still searching changes nothing': (r) => r.status === 200 && r.json('status') === 'PENDING',
    });
  });

  if (__ENV.SHORT_MATCH_WINDOW) {
    group('after the match window it gives up, and the person can try again', () => {
      check(waitForStatus(user.token, id, ['UNFULFILLED'], 90), { 'becomes UNFULFILLED': (r) => r.status === 'UNFULFILLED' });
      check(retryRequest(user.token, id), { 'retry: searching again': (r) => r.status === 200 && r.json('status') === 'PENDING' });
    });
  }

  group('a finished request cannot be retried', () => {
    cancelRequest(user.token, id);
    check(retryRequest(user.token, id), { 'retry a cancelled request: 409': (r) => r.status === 409 });
  });
}
