// The volunteer's GPS socket (N5): opens with a gps ticket, takes {lat, lng} frames, and saves a
// position snapshot on the volunteer, which also moves where matching looks for them.
//
//   k6 run tests/k6/functional/gps.test.js

import ws from 'k6/ws';
import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS, NOTIFY_WS_URL } from '../lib/config.js';
import { body, me, near, newPlace, register, setDuty, ticket, waitFor } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

const enc = encodeURIComponent;

/** Opens the socket, sends `frames` one per 300 ms, closes. Returns the handshake status. */
function sendPositions(gpsTicket, frames) {
  const res = ws.connect(`${NOTIFY_WS_URL}/tracking/ws?ticket=${enc(gpsTicket || '')}`, {}, (socket) => {
    socket.on('open', () => {
      frames.forEach((f, i) => socket.setTimeout(() => socket.send(JSON.stringify(f)), 300 * (i + 1)));
      socket.setTimeout(() => socket.close(), 300 * (frames.length + 1) + 500);
    });
  });
  return res ? res.status : 0;
}

export default function () {
  const place = newPlace();
  const vol = register('volunteer', place);
  setDuty(vol.token, true);
  const user = register('user', near(place, 0.01, 0));

  group('a volunteer streams positions and a snapshot is saved', () => {
    const position = near(place, 0.002, 0.003);
    const status = sendPositions(body(ticket(vol.token, 'gps')).ticket, [position]);
    check(status, { 'socket opens (101 Switching Protocols)': (s) => s === 101 });

    const snap = waitFor(() => {
      const v = body(me(vol.token)) || {};
      return v.current_location && v.current_location.reportedAt ? v.current_location : null;
    }, 10);
    check(snap, {
      'position snapshot saved': (s) => Boolean(s),
      'it is the position sent': (s) => Boolean(s) && Math.abs(s.lat - position.lat) < 1e-6 && Math.abs(s.lng - position.lng) < 1e-6,
    });
  });

  group('the socket refuses anyone without a gps ticket', () => {
    check(sendPositions('garbage', []), { 'garbage ticket: refused': (s) => s !== 101 });
    check(sendPositions(body(ticket(vol.token, 'events')).ticket, []), { 'events ticket: refused': (s) => s !== 101 });
    check(ticket(user.token, 'gps'), { 'a user cannot get a gps ticket: 403': (r) => r.status === 403 });
  });
}
