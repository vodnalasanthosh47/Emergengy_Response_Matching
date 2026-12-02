// Concurrent GPS connections: many volunteers keep the GPS socket open and send a position every
// few seconds, as they do on duty. How many live connections does the Notification Service hold,
// and how quickly do new ones open?
//
//   k6 run tests/k6/performance/gps-connections.test.js
//   k6 run -e VOLUNTEERS=300 tests/k6/performance/gps-connections.test.js

import ws from 'k6/ws';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import exec from 'k6/execution';
import { NOTIFY_WS_URL } from '../lib/config.js';
import { body, near, newPlace, register, setDuty, ticket } from '../lib/api.js';

const VOLUNTEERS = Number(__ENV.VOLUNTEERS || 100);
const framesSent = new Counter('gps_frames_sent');

export const options = {
  stages: [
    { duration: '1m', target: VOLUNTEERS },
    { duration: __ENV.HOLD || '3m', target: VOLUNTEERS },
    { duration: '30s', target: 0 },
  ],
  thresholds: {
    checks: ['rate>0.99'],          // sockets open
    ws_connecting: ['p(95)<1000'],  // handshake time
  },
  setupTimeout: '15m',
};

/** One account per virtual user: each socket belongs to a different volunteer. */
export function setup() {
  const place = newPlace();
  const vols = [];
  for (let i = 0; i < VOLUNTEERS; i++) {
    const v = register('volunteer', near(place, 0.05 * Math.random(), 0.05 * Math.random()));
    setDuty(v.token, true);
    vols.push(v);
  }
  return { vols };
}

export default function ({ vols }) {
  const vol = vols[(exec.vu.idInTest - 1) % vols.length];
  const t = body(ticket(vol.token, 'gps')) || {}; // tickets last 30 s: one per connection
  let lat = vol.place.lat;
  let lng = vol.place.lng;

  const res = ws.connect(`${NOTIFY_WS_URL}/tracking/ws?ticket=${encodeURIComponent(t.ticket || '')}`, {}, (socket) => {
    socket.on('open', () => {
      socket.setInterval(() => {
        lat += (Math.random() - 0.5) * 0.0005; // drifting along a road
        lng += (Math.random() - 0.5) * 0.0005;
        socket.send(JSON.stringify({ lat, lng }));
        framesSent.add(1);
      }, Number(__ENV.EVERY_MS || 3000));
      socket.setTimeout(() => socket.close(), Number(__ENV.SESSION_MS || 60000));
    });
  });
  check(res, { 'GPS socket opened': (r) => Boolean(r) && r.status === 101 });
}
