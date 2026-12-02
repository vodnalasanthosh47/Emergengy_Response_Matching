// Stream tickets (N8): short-lived tickets that open exactly one event stream. Who may get which
// scope, and the ways a stream refuses to open.
//
//   k6 run tests/k6/functional/tickets.test.js
//
// Takes about 35 s: one ticket is left to expire. Plain k6 has no SSE client, so this checks only
// the refusals (an accepted stream never ends); local/e2e.mjs checks what flows over an open one.

import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { FUNCTIONAL_OPTIONS, NOTIFY_URL, RESOURCE_URL, authHeaders, jwtClaims } from '../lib/config.js';
import { addResource, body, createRequest, newNeighbourhood, post, register, ticket } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

const enc = encodeURIComponent;
// A stream that is (wrongly) accepted would stay open; give up on it quickly.
const openStream = (path) => http.get(`${NOTIFY_URL}${path}`, { timeout: '3s', headers: { Accept: 'text/event-stream' } });

export default function () {
  const { place, org, vol, user } = newNeighbourhood();
  addResource(org.token, { type: 'WATER', ...place, totalQuantity: 50, measuringMetric: 'L' });
  const requestId = (body(createRequest(user, { type: 'WATER', quantityRequired: 5, measuringMetric: 'L' })) || {}).request_id;
  const stranger = register('user', place);

  group('every role gets an events ticket', () => {
    for (const [role, who] of Object.entries({ user, volunteer: vol, organisation: org })) {
      const res = ticket(who.token, 'events');
      check(res, {
        [`${role}: 200`]: (r) => r.status === 200,
        [`${role}: lasts 30 s`]: (r) => r.json('expiresIn') === 30,
        [`${role}: a stream ticket for the events scope`]: (r) => {
          const claims = jwtClaims(r.json('ticket'));
          return claims.aud === 'stream' || (Array.isArray(claims.aud) && claims.aud.includes('stream'));
        },
      });
    }
  });

  group('scopes are limited by role and ownership', () => {
    check(ticket(vol.token, 'gps'), { 'gps for a volunteer: 200': (r) => r.status === 200 });
    check(ticket(user.token, 'gps'), { 'gps for a user: 403': (r) => r.status === 403 });
    check(ticket(org.token, 'gps'), { 'gps for an organisation: 403': (r) => r.status === 403 });
    check(ticket(user.token, `tracking:${requestId}`), { 'tracking my own request: 200': (r) => r.status === 200 });
    check(ticket(stranger.token, `tracking:${requestId}`), { 'tracking someone else\'s request: 403': (r) => r.status === 403 });
    check(ticket(user.token, 'tracking:request:does-not-exist'), { 'tracking an unknown request: 404': (r) => r.status === 404 });
    check(ticket(user.token, 'everything'), { 'unknown scope: 400': (r) => r.status === 400 });
    check(post(`${NOTIFY_URL}/events/ticket`, null, { scope: 'events' }), { 'no login token: 401': (r) => r.status === 401 });
  });

  group('streams refuse bad tickets', () => {
    check(openStream('/events?ticket=garbage'), { 'events stream, garbage ticket: 401': (r) => r.status === 401 });
    check(openStream('/events'), { 'events stream, no ticket: 401': (r) => r.status === 401 });
    const gps = body(ticket(vol.token, 'gps')).ticket;
    check(openStream(`/events?ticket=${enc(gps)}`), { 'events stream with a gps ticket: refused': (r) => r.status === 401 || r.status === 403 });
    const tracking = body(ticket(user.token, `tracking:${requestId}`)).ticket;
    check(openStream(`/tracking/${enc('request:other')}/stream?ticket=${enc(tracking)}`), {
      'tracking ticket for another request: refused': (r) => r.status === 401 || r.status === 403,
    });
  });

  group('a ticket is not a login token', () => {
    const t = body(ticket(user.token, 'events')).ticket;
    check(http.get(`${RESOURCE_URL}/me`, authHeaders(t)), { 'GET /me with a ticket: 401': (r) => r.status === 401 });
  });

  group('a ticket expires after 30 s', () => {
    const t = body(ticket(user.token, 'events')).ticket;
    sleep(32);
    check(openStream(`/events?ticket=${enc(t)}`), { 'expired ticket: 401': (r) => r.status === 401 });
  });
}
