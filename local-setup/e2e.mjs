// End-to-end check of a running local system (local/run-all.sh): every feature, through the
// same APIs the app uses (HTTP via the services, SSE streams, the GPS WebSocket), plus the
// Coordinator's cluster view and Mailpit's inbox. Prints one line per check and a summary.
//
//   node --experimental-websocket local/e2e.mjs
//
// Each run registers fresh accounts, so it can be repeated against the same data.

// Defaults are the local run; tests/run-cluster-tests.sh points them at the cluster.
const env = process.env;
const RESOURCE = env.RESOURCE_URL ?? 'http://localhost:8082';
const REQUEST = env.REQUEST_URL ?? 'http://localhost:8083';
const NOTIFY = env.NOTIFY_URL ?? 'http://localhost:8085';
const COORD = env.COORDINATOR_URL ?? 'http://localhost:8091';
const MAILPIT = env.MAILPIT_URL ?? 'http://localhost:8025';
const INTERNAL_TOKEN = env.INTERNAL_TOKEN ?? 'local-dev-token';

// Each run happens in its own random place (somewhere in India), so the stock and volunteers
// left by earlier runs are never the nearest match. Everything in a run is within a couple of km.
const HOME = { lat: 10 + Math.random() * 15, lng: 74 + Math.random() * 10 };
const near = (dLat, dLng) => ({ lat: HOME.lat + dLat, lng: HOME.lng + dLng });
const RUN = Date.now().toString(36);

// ---------- reporting ----------
let passed = 0;
const failures = [];
function check(name, ok, detail = '') {
  if (ok) {
    passed++;
    console.log(`  ok    ${name}`);
  } else {
    failures.push(name);
    console.log(`  FAIL  ${name}${detail ? `  (${detail})` : ''}`);
  }
  return ok;
}
const section = (title) => console.log(`\n${title}`);

// ---------- HTTP ----------
async function call(base, method, path, { token, body, headers = {} } = {}) {
  const res = await fetch(base + path, {
    method,
    headers: {
      ...(body !== undefined && { 'Content-Type': 'application/json' }),
      ...(token && { Authorization: `Bearer ${token}` }),
      ...headers,
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  let data;
  try {
    data = text ? JSON.parse(text) : undefined;
  } catch {
    data = text;
  }
  return { status: res.status, data };
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Polls until fn() returns something truthy, or gives up and returns the last value. */
async function waitFor(fn, { timeoutMs = 20000, everyMs = 500 } = {}) {
  const end = Date.now() + timeoutMs;
  let last;
  while (Date.now() < end) {
    last = await fn();
    if (last) return last;
    await sleep(everyMs);
  }
  return last;
}

// ---------- SSE (fetch streaming; Node 20 has no EventSource) ----------
function openStream(url) {
  const events = [];
  const controller = new AbortController();
  const ready = fetch(url, { headers: { Accept: 'text/event-stream' }, signal: controller.signal }).then(async (res) => {
    if (res.status !== 200) return res.status;
    (async () => {
      const decoder = new TextDecoder();
      let buf = '';
      try {
        for await (const chunk of res.body) {
          buf += decoder.decode(chunk, { stream: true });
          let i;
          while ((i = buf.indexOf('\n\n')) >= 0) {
            const raw = buf.slice(0, i);
            buf = buf.slice(i + 2);
            let name = 'message';
            let data = null;
            for (const line of raw.split('\n')) {
              if (line.startsWith('event:')) name = line.slice(6).trim();
              if (line.startsWith('data:')) data = line.slice(5).trim();
            }
            if (data !== null) events.push({ name, data: JSON.parse(data) });
          }
        }
      } catch {
        // aborted
      }
    })();
    return 200;
  });
  return {
    events,
    ready,
    close: () => controller.abort(),
    /** Waits for an event matching pred. */
    waitFor: (pred, timeoutMs = 15000) => waitFor(() => events.find(pred), { timeoutMs, everyMs: 200 }),
  };
}

async function ticket(token, scope) {
  const res = await call(NOTIFY, 'POST', '/events/ticket', { token, body: { scope } });
  return res.status === 200 ? res.data.ticket : null;
}

// ---------- accounts ----------
async function register(role, name, location, extra = {}) {
  const email = `${role}.${RUN}@example.com`;
  const res = await call(RESOURCE, 'POST', '/auth/register', {
    body: { userType: role, name, email, contact: '+91 90000 00000', password: 'correct horse', ...location, ...extra },
  });
  check(`register ${role}`, res.status === 201, `status ${res.status} ${JSON.stringify(res.data)}`);
  return { id: res.data?.id, token: res.data?.token, email };
}

const getRequest = (user, id) => call(REQUEST, 'GET', `/requests/${encodeURIComponent(id)}`, { token: user.token });

async function waitStatus(user, id, statuses, timeoutMs = 25000) {
  const res = await waitFor(async () => {
    const r = await getRequest(user, id);
    return statuses.includes(r.data?.status) ? r : null;
  }, { timeoutMs });
  return res ?? (await getRequest(user, id));
}

async function newRequest(user, body) {
  const res = await call(REQUEST, 'POST', '/requests', { token: user.token, body: { ...HOME, ...body } });
  return res;
}

// =====================================================================================

async function cluster() {
  section('Storage cluster');
  const view = await waitFor(async () => {
    const r = await call(COORD, 'GET', '/internal/cluster', { headers: { 'X-Internal-Token': INTERNAL_TOKEN } });
    return r.data?.shards?.length === 3 && r.data.shards.every((s) => s.primary) ? r.data : null;
  }, { timeoutMs: 90000, everyMs: 2000 });
  check('3 shards, each with a primary', Boolean(view), 'elections may still be open');
  if (view) {
    check('6 storage nodes registered', view.nodes.length === 6, `${view.nodes?.length} nodes`);
    console.log('        ' + view.shards.map((s) => `shard ${s.shardId}: ${s.primary}`).join(', '));
  }
  return Boolean(view);
}

async function accountsAndProfiles() {
  section('Accounts, login, profile');
  const org = await register('organisation', 'Relief Trust', near(0.009, 0));
  const vol = await register('volunteer', 'Ravi Kumar', near(0.01, 0.002), { totalCapacity: 50, transportSeats: 3 });
  const user = await register('user', 'Asha Rao', HOME);

  const dup = await call(RESOURCE, 'POST', '/auth/register', {
    body: { userType: 'user', name: 'X', email: user.email, contact: '1', password: 'correct horse', ...HOME },
  });
  check('duplicate email refused (409)', dup.status === 409, `status ${dup.status}`);

  const login = await call(RESOURCE, 'POST', '/auth/login', { body: { email: vol.email, password: 'correct horse' } });
  check('login', login.status === 200 && login.data.id === vol.id);
  const bad = await call(RESOURCE, 'POST', '/auth/login', { body: { email: vol.email, password: 'wrong pass!' } });
  check('wrong password refused (401)', bad.status === 401);

  const me = await call(RESOURCE, 'GET', '/me', { token: vol.token });
  check('GET /me', me.status === 200 && me.data.name === 'Ravi Kumar' && !('passwordHash' in me.data));
  const upd = await call(RESOURCE, 'PUT', '/me', { token: user.token, body: { contact: '+91 98450 11111' } });
  check('PUT /me', upd.status === 200 && upd.data.contact === '+91 98450 11111');
  const duty = await call(RESOURCE, 'PUT', '/me/duty', { token: vol.token, body: { onDuty: true } });
  check('volunteer on duty', duty.status === 200 && duty.data.available_status === 'AVAILABLE');
  const notVol = await call(RESOURCE, 'PUT', '/me/duty', { token: user.token, body: { onDuty: true } });
  check('duty switch is volunteers only (403)', notVol.status === 403);
  return { org, vol, user };
}

async function inventory(org) {
  section('Inventory');
  const water = await call(RESOURCE, 'POST', '/resources', {
    token: org.token,
    body: { type: 'WATER', is_mobile: false, ...near(0.009, 0), totalQuantity: 100, measuringMetric: 'L' },
  });
  check('add water resource', water.status === 201 && water.data.quantityAvailable === 100);
  const shelter = await call(RESOURCE, 'POST', '/resources', {
    token: org.token,
    body: { type: 'SHELTER', is_mobile: false, ...near(-0.005, 0.004), totalQuantity: 10, measuringMetric: 'beds' },
  });
  check('add shelter resource', shelter.status === 201);
  const list = await call(RESOURCE, 'GET', '/resources', { token: org.token });
  check('list own resources', list.status === 200 && list.data.resources.length === 2 && list.data.partial === false,
    JSON.stringify(list.data).slice(0, 200));
  return { waterId: water.data?.resource_id, shelterId: shelter.data?.resource_id };
}

async function streamsAndTickets(people) {
  section('Stream tickets and event streams');
  const { org, vol, user } = people;
  check('gps ticket refused for a user (403)', (await call(NOTIFY, 'POST', '/events/ticket', { token: user.token, body: { scope: 'gps' } })).status === 403);
  const streams = {};
  for (const [name, p] of Object.entries({ org, vol, user })) {
    const t = await ticket(p.token, 'events');
    const s = openStream(`${NOTIFY}/events?ticket=${encodeURIComponent(t)}`);
    check(`${name} event stream opens`, (await s.ready) === 200);
    check(`${name} stream starts with resync`, Boolean(await s.waitFor((e) => e.name === 'resync', 5000)));
    streams[name] = s;
  }
  const replay = openStream(`${NOTIFY}/events?ticket=garbage`);
  check('bad ticket refused (401)', (await replay.ready) === 401);
  return streams;
}

async function gpsSocket(vol) {
  section('Volunteer GPS socket and position snapshot');
  const t = await ticket(vol.token, 'gps');
  const ws = new WebSocket(`${NOTIFY.replace(/^http/, 'ws')}/tracking/ws?ticket=${encodeURIComponent(t)}`);
  const opened = await new Promise((resolve) => {
    ws.onopen = () => resolve(true);
    ws.onerror = () => resolve(false);
  });
  check('GPS socket opens', opened);
  ws.send(JSON.stringify(near(0.0095, 0.001)));
  const me = await waitFor(async () => {
    const r = await call(RESOURCE, 'GET', '/me', { token: vol.token });
    return r.data?.current_location ? r : null;
  }, { timeoutMs: 10000 });
  check('position snapshot saved on the volunteer', Boolean(me?.data?.current_location?.reportedAt));
  return ws;
}

async function deliveryFlow(people, streams, ws, res) {
  section('Delivery: request → match → accept → pickup → deliver');
  const { org, vol, user } = people;
  const created = await newRequest(user, { type: 'WATER', quantityRequired: 20, measuringMetric: 'L', details: [{ note: 'e2e' }] });
  check('create request (201)', created.status === 201, `status ${created.status} ${JSON.stringify(created.data)}`);
  const id = created.data?.request_id;
  const deliveryOtp = created.data?.delivery_otp;

  const matched = await waitStatus(user, id, ['MATCHED']);
  check('matched by the Matching Service', matched.data?.status === 'MATCHED', `status ${matched.data?.status}, attempts ${matched.data?.matchAttempts}`);
  check('allocated from the organisation', matched.data?.allocations?.[0]?.resource_id === res.waterId);
  check('user is not told who until the volunteer accepts', matched.data?.volunteer == null);

  check('volunteer notified TASK_ASSIGNED', Boolean(await streams.vol.waitFor((e) => e.data.event === 'TASK_ASSIGNED')));
  check('organisation notified PICKUP_SCHEDULED', Boolean(await streams.org.waitFor((e) => e.data.event === 'PICKUP_SCHEDULED')));
  check('user notified MATCHED', Boolean(await streams.user.waitFor((e) => e.data.event === 'MATCHED')));

  const resource = await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.waterId)}`, { token: org.token });
  check('stock reserved (100 → 80 L)', resource.data?.quantityAvailable === 80, `available ${resource.data?.quantityAvailable}`);

  let hand = await call(REQUEST, 'GET', '/handovers', { token: org.token });
  const pending = hand.data?.handovers?.find((h) => h.request_id === id);
  check('handover listed, waiting for acceptance', pending?.kind === 'PICKUP' && pending.ready === false);
  check('organisation is not told who until the volunteer accepts', pending != null && pending.volunteer == null);

  const tasks = await call(REQUEST, 'GET', '/tasks', { token: vol.token });
  const task = tasks.data?.find((t) => t.request_id === id);
  check('volunteer task has the pickup code and pickup details', Boolean(task?.pickup_otp && task.pickups?.[0]?.organisation?.name));

  const accept = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/respond`, { token: vol.token, body: { action: 'ACCEPT' } });
  check('volunteer accepts', accept.data?.status === 'ACCEPTED');
  check('user notified ACCEPTED', Boolean(await streams.user.waitFor((e) => e.data.event === 'ACCEPTED')));
  const seen = await call(REQUEST, 'GET', `/requests/${encodeURIComponent(id)}`, { token: user.token });
  check('user sees the volunteer once accepted', seen.data?.volunteer?.name === 'Ravi Kumar');
  hand = await call(REQUEST, 'GET', '/handovers', { token: org.token });
  check('handover now ready', hand.data?.handovers?.find((h) => h.request_id === id)?.ready === true);
  check('organisation sees the volunteer once accepted',
    hand.data?.handovers?.find((h) => h.request_id === id)?.volunteer?.name === 'Ravi Kumar');

  // live tracking: the user follows, the volunteer's frame reaches them
  const tt = await ticket(user.token, `tracking:${id}`);
  check('tracking ticket for the owner', Boolean(tt));
  const track = openStream(`${NOTIFY}/tracking/${encodeURIComponent(id)}/stream?ticket=${encodeURIComponent(tt)}`);
  check('tracking stream opens', (await track.ready) === 200);
  await sleep(500); // binding in place
  ws.send(JSON.stringify({ request_id: id, ...near(0.008, 0.001) }));
  const frame = await track.waitFor((e) => e.name === 'message' && typeof e.data.lat === 'number', 8000);
  check('user sees the volunteer live', Boolean(frame));
  track.close();

  const wrong = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/pickup`, {
    token: org.token, body: { resource_id: res.waterId, pickup_otp: task?.pickup_otp === '000000' ? '111111' : '000000' },
  });
  check('wrong pickup code refused (400)', wrong.status === 400);
  const pickup = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/pickup`, {
    token: org.token, body: { resource_id: res.waterId, pickup_otp: task?.pickup_otp },
  });
  check('pickup confirmed → IN_TRANSIT', pickup.data?.status === 'IN_TRANSIT', JSON.stringify(pickup.data));

  const deliver = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/deliver`, { token: vol.token, body: { delivery_otp: deliveryOtp } });
  check('delivered with the user\'s code → COMPLETED', deliver.data?.status === 'COMPLETED', JSON.stringify(deliver.data));
  check('user notified COMPLETED', Boolean(await streams.user.waitFor((e) => e.data.event === 'COMPLETED')));

  const me = await waitFor(async () => {
    const r = await call(RESOURCE, 'GET', '/me', { token: vol.token });
    return r.data?.currentCapacity === 50 ? r : null;
  });
  check('volunteer capacity back, run counted', me?.data?.successfulRuns === 1, JSON.stringify(me?.data ?? {}).slice(0, 200));
  const after = await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.waterId)}`, { token: org.token });
  check('stock stays deducted, reservation gone', after.data?.quantityAvailable === 80 && Object.keys(after.data?.reservations ?? {}).length === 0);

  const done = await call(REQUEST, 'GET', '/handovers/history', { token: org.token });
  const handed = done.data?.handovers?.filter((h) => h.request_id === id) ?? [];
  check('organisation sees the pickup in its past handovers', handed.length === 1 && handed[0].kind === 'PICKUP'
    && handed[0].status === 'COMPLETED' && handed[0].volunteer?.name === 'Ravi Kumar', JSON.stringify(done.data).slice(0, 200));
  const past = await call(REQUEST, 'GET', '/tasks/history', { token: vol.token });
  check('volunteer sees the delivery in their past tasks', past.data?.[0]?.request_id === id && past.data[0].status === 'COMPLETED');
}

async function shelterFlow(people, streams, res) {
  section('Shelter: booking, check-in and check-out');
  const { org, user } = people;
  const created = await newRequest(user, { type: 'SHELTER', quantityRequired: 2, measuringMetric: 'beds' });
  const id = created.data?.request_id;
  const matched = await waitStatus(user, id, ['MATCHED']);
  check('shelter booked', matched.data?.status === 'MATCHED' && matched.data?.allocations?.[0]?.resource_id === res.shelterId);
  check('organisation notified BOOKING_HELD', Boolean(await streams.org.waitFor((e) => e.data.event === 'BOOKING_HELD')));
  const hand = await call(REQUEST, 'GET', '/handovers', { token: org.token });
  check('check-in listed', hand.data?.handovers?.some((h) => h.request_id === id && h.kind === 'CHECKIN'));
  const checkin = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/checkin`, { token: org.token, body: { delivery_otp: created.data?.delivery_otp } });
  check('checked in → COMPLETED', checkin.data?.status === 'COMPLETED', JSON.stringify(checkin.data));
  const bedsIn = (await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.shelterId)}`, { token: org.token })).data?.quantityAvailable;
  const out = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/checkout`, { token: user.token });
  const bedsOut = (await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.shelterId)}`, { token: org.token })).data?.quantityAvailable;
  check('guest checks out → both beds back', out.status === 200 && bedsOut === bedsIn + 2, `beds ${bedsIn} → ${bedsOut}`);
  check('organisation notified GUEST_CHECKED_OUT', Boolean(await streams.org.waitFor((e) => e.data.event === 'GUEST_CHECKED_OUT')));

  // A second guest leaves without checking out: the shelter does it for them.
  const again = await newRequest(user, { type: 'SHELTER', quantityRequired: 1, measuringMetric: 'beds' });
  const gid = again.data?.request_id;
  await waitStatus(user, gid, ['MATCHED']);
  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(gid)}/checkin`, { token: org.token, body: { delivery_otp: again.data?.delivery_otp } });
  const guests = await call(REQUEST, 'GET', '/handovers/guests', { token: org.token });
  check('shelter sees the guest among its current guests', guests.data?.guests?.some((g) => g.request_id === gid && g.beds === 1));
  const byShelter = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(gid)}/checkout`, { token: org.token });
  const gone = await call(REQUEST, 'GET', '/handovers/guests', { token: org.token });
  check('shelter checks out a guest who left → bed back, guest notified',
    byShelter.status === 200 && !gone.data?.guests?.some((g) => g.request_id === gid)
      && Boolean(await streams.user.waitFor((e) => e.data.event === 'CHECKED_OUT_BY_SHELTER')));
}

async function cancelAndReject(people, res) {
  section('Cancel, reject, no match');
  const { org, vol, user } = people;

  const c = await newRequest(user, { type: 'WATER', quantityRequired: 5, measuringMetric: 'L' });
  const cid = c.data?.request_id;
  await waitStatus(user, cid, ['MATCHED']);
  const cancel = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(cid)}/cancel`, { token: user.token });
  check('cancel a matched request', cancel.data?.status === 'CANCELLED', JSON.stringify(cancel.data));
  const restored = await waitFor(async () => {
    const r = await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.waterId)}`, { token: org.token });
    return r.data?.quantityAvailable === 80 ? r : null;
  });
  check('cancelled stock returned (75 → 80 L)', Boolean(restored));

  const r = await newRequest(user, { type: 'WATER', quantityRequired: 5, measuringMetric: 'L' });
  const rid = r.data?.request_id;
  await waitStatus(user, rid, ['MATCHED']);
  const reject = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(rid)}/respond`, { token: vol.token, body: { action: 'REJECT' } });
  check('volunteer rejects', reject.status === 200, JSON.stringify(reject.data));
  await sleep(3000);
  const after = await getRequest(user, rid);
  check('rejected volunteer not offered it again', after.data?.assigned_volunteer_id !== vol.id && after.data?.status !== 'MATCHED',
    `status ${after.data?.status}`);
  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(rid)}/cancel`, { token: user.token });

  const f = await newRequest(user, { type: 'FOOD', quantityRequired: 5, measuringMetric: 'kg' });
  const fid = f.data?.request_id;
  const tried = await waitFor(async () => {
    const x = await getRequest(user, fid);
    return x.data?.matchAttempts >= 1 ? x : null;
  });
  check('no stock nearby → searching, attempt counted, retry scheduled', tried?.data?.status === 'PENDING', `status ${tried?.data?.status}`);
  const list = await call(REQUEST, 'GET', '/requests', { token: user.token });
  check('user lists their requests', list.status === 200 && list.data.requests.length >= 5);
  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(fid)}/cancel`, { token: user.token });
}

async function transportFlow(people) {
  section('Transport: driver, trip, arrival');
  const { vol, user } = people;
  const created = await newRequest(user, { type: 'TRANSPORT', quantityRequired: 2, measuringMetric: 'seats', destination: near(0.05, 0.05) });
  const id = created.data?.request_id;
  const matched = await waitStatus(user, id, ['MATCHED']);
  check('driver matched', matched.data?.status === 'MATCHED' && matched.data?.assigned_volunteer_id === vol.id,
    `status ${matched.data?.status}`);
  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/respond`, { token: vol.token, body: { action: 'ACCEPT' } });
  // The passenger reads the pickup code from their app and gives it to the driver.
  const seen = await call(REQUEST, 'GET', `/requests/${encodeURIComponent(id)}`, { token: user.token });
  const driverView = await call(REQUEST, 'GET', `/requests/${encodeURIComponent(id)}`, { token: vol.token });
  check('only the passenger sees the pickup code', /^\d{6}$/.test(seen.data?.pickup_otp ?? '') && driverView.data?.pickup_otp === undefined);
  const wrong = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/start`, { token: vol.token, body: { pickup_otp: '000000' } });
  check('a wrong pickup code is refused', wrong.status === 400 || seen.data?.pickup_otp === '000000');
  const start = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/start`, { token: vol.token, body: { pickup_otp: seen.data?.pickup_otp } });
  check('trip started with the pickup code → IN_TRANSIT', start.data?.status === 'IN_TRANSIT', JSON.stringify(start.data));
  const done = await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/deliver`, { token: vol.token, body: { delivery_otp: created.data?.delivery_otp } });
  check('arrived → COMPLETED', done.data?.status === 'COMPLETED');
}

async function supplyWatch(people) {
  section('New supply: a waiting request matches at once, by medicine');
  const { org, user } = people;
  const asked = await newRequest(user, { type: 'MEDICINE', item: 'ors-sachet-who-low-osmolarity', quantityRequired: 10, measuringMetric: 'units' });
  const id = asked.data?.request_id;
  check('medicine request names the medicine', asked.status === 201 && (await getRequest(user, id)).data?.itemName === 'ORS sachet (WHO low-osmolarity)');
  const waiting = await waitFor(async () => {
    const x = await getRequest(user, id);
    return x.data?.matchAttempts >= 1 ? x : null;
  });
  check('no stock yet → waiting', waiting?.data?.status === 'PENDING', `status ${waiting?.data?.status}`);
  const failedAt = Date.now();

  const addMedicine = (item) => call(RESOURCE, 'POST', '/resources', {
    token: org.token,
    body: { type: 'MEDICINE', item, is_mobile: false, ...near(0.009, 0.001), totalQuantity: 200, measuringMetric: 'units' },
  });
  await addMedicine('paracetamol-500-mg-tablet');
  await sleep(7000); // more than one supply-watch pass
  check('another medicine is not offered', (await getRequest(user, id)).data?.status === 'PENDING');

  const ors = await addMedicine('ors-sachet-who-low-osmolarity');
  const added = Date.now();
  const matched = await waitStatus(user, id, ['MATCHED'], 25000);
  const tookS = Math.round((Date.now() - added) / 100) / 10;
  check('the same medicine is matched within seconds of being added',
    matched.data?.status === 'MATCHED' && matched.data?.allocations?.[0]?.resource_id === ors.data?.resource_id,
    `status ${matched.data?.status} after ${tookS} s`);
  check('…before the 30 s retry would have come', matched.data?.status === 'MATCHED' && Date.now() - failedAt < 30000,
    `${Math.round((Date.now() - failedAt) / 1000)} s after the failed try`);
  console.log(`        matched ${tookS} s after the stock was added`);
  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/cancel`, { token: user.token });
}

async function shelterRide(people, res) {
  section('Shelter with a ride: bed first, then a linked ride there');
  const { org, vol, user } = people;
  const before = (await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.shelterId)}`, { token: org.token })).data;
  const booked = await newRequest(user, { type: 'SHELTER', quantityRequired: 2, measuringMetric: 'beds', needsRide: true, place: 'My street' });
  const id = booked.data?.request_id;
  const held = await waitStatus(user, id, ['MATCHED']);
  check('bed held', held.data?.status === 'MATCHED');
  const linked = await waitFor(async () => {
    const b = await getRequest(user, id);
    return b.data?.ride_request_id ? b : null;
  }, { timeoutMs: 15000 });
  const rideId = linked?.data?.ride_request_id;
  check('a linked ride is created', Boolean(rideId));
  const ride = rideId ? await getRequest(user, rideId) : null;
  check('the ride goes from the guest to the shelter, one seat per bed',
    ride?.data?.type === 'TRANSPORT' && ride.data.booking_request_id === id && ride.data.quantityRequired === 2
      && ride.data.destination?.lat === before?.location?.lat && ride.data.destination?.lng === before?.location?.lng,
    JSON.stringify(ride?.data?.destination));
  const driven = rideId ? await waitStatus(user, rideId, ['MATCHED'], 25000) : null;
  check('a driver is matched for the ride', driven?.data?.status === 'MATCHED' && driven.data.assigned_volunteer_id === vol.id,
    `status ${driven?.data?.status}`);

  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(id)}/cancel`, { token: user.token });
  const rideAfter = rideId ? await waitStatus(user, rideId, ['CANCELLED'], 10000) : null;
  check('cancelling the booking cancels the ride', rideAfter?.data?.status === 'CANCELLED', `status ${rideAfter?.data?.status}`);
  const after = (await call(RESOURCE, 'GET', `/resources/${encodeURIComponent(res.shelterId)}`, { token: org.token })).data;
  check('the beds are back', after?.quantityAvailable === before?.quantityAvailable, `${before?.quantityAvailable} → ${after?.quantityAvailable}`);
}

async function removeResources(people) {
  section('Removing resources');
  const { org, user } = people;
  const add = (body) => call(RESOURCE, 'POST', '/resources', { token: org.token, body: { is_mobile: false, ...near(0.009, 0.002), ...body } });
  const spare = await add({ type: 'FOOD', totalQuantity: 40, measuringMetric: 'kg' });
  const used = await add({ type: 'FOOD', totalQuantity: 40, measuringMetric: 'kg' });
  const asked = await newRequest(user, { type: 'FOOD', quantityRequired: 5, measuringMetric: 'kg' });
  await waitStatus(user, asked.data?.request_id, ['MATCHED'], 25000);
  const reserved = (await call(RESOURCE, 'GET', '/resources', { token: org.token })).data?.resources
    ?.find((r) => [spare.data?.resource_id, used.data?.resource_id].includes(r.resource_id) && Object.keys(r.reservations ?? {}).length);
  const idle = reserved?.resource_id === spare.data?.resource_id ? used.data?.resource_id : spare.data?.resource_id;

  const refused = reserved ? await call(RESOURCE, 'DELETE', `/resources/${encodeURIComponent(reserved.resource_id)}`, { token: org.token }) : null;
  check('stock promised to a request cannot be removed (409)', refused?.status === 409, `status ${refused?.status}`);
  const removed = await call(RESOURCE, 'DELETE', `/resources/${encodeURIComponent(idle)}`, { token: org.token });
  const list = (await call(RESOURCE, 'GET', '/resources', { token: org.token })).data?.resources ?? [];
  check('unused stock is removed and gone from the inventory', removed.status === 204 && !list.some((r) => r.resource_id === idle));
  await call(REQUEST, 'POST', `/requests/${encodeURIComponent(asked.data?.request_id)}/cancel`, { token: user.token });
}

async function forgotPassword(user) {
  section('Forgot password (email code via Mailpit)');
  await call(MAILPIT, 'DELETE', '/api/v1/messages');
  const forgot = await call(RESOURCE, 'POST', '/auth/password/forgot', { body: { email: user.email } });
  check('code requested (202)', forgot.status === 202, `status ${forgot.status} ${JSON.stringify(forgot.data)}`);
  const msg = await waitFor(async () => {
    const r = await call(MAILPIT, 'GET', '/api/v1/messages');
    return r.data?.messages?.find((m) => m.To?.some((t) => t.Address === user.email));
  }, { timeoutMs: 10000 });
  check('email arrived', Boolean(msg));
  const full = msg ? await call(MAILPIT, 'GET', `/api/v1/message/${msg.ID}`) : null;
  const code = full?.data?.Text?.match(/\b(\d{6})\b/)?.[1];
  check('email holds a 6-digit code', Boolean(code));
  const wrong = await call(RESOURCE, 'POST', '/auth/password/verify', { body: { email: user.email, code: code === '000000' ? '111111' : '000000' } });
  check('wrong code refused (400)', wrong.status === 400);
  const verify = await call(RESOURCE, 'POST', '/auth/password/verify', { body: { email: user.email, code } });
  check('right code gives a reset token', verify.status === 200 && Boolean(verify.data?.resetToken));
  const reset = await call(RESOURCE, 'POST', '/auth/password/reset', { body: { resetToken: verify.data?.resetToken, newPassword: 'brand new pass' } });
  check('new password set', reset.status === 200 && Boolean(reset.data?.token));
  const old = await call(RESOURCE, 'GET', '/me', { token: user.token });
  check('old session signed out (401)', old.status === 401);
  const login = await call(RESOURCE, 'POST', '/auth/login', { body: { email: user.email, password: 'brand new pass' } });
  check('login with the new password', login.status === 200);
}

async function main() {
  console.log(`ReliefLink end-to-end check (run ${RUN})`);
  if (!(await cluster())) return finish();
  const people = await accountsAndProfiles();
  const res = await inventory(people.org);
  const streams = await streamsAndTickets(people);
  const ws = await gpsSocket(people.vol);
  await deliveryFlow(people, streams, ws, res);
  await shelterFlow(people, streams, res);
  await cancelAndReject(people, res);
  await transportFlow(people);
  await supplyWatch(people);
  await shelterRide(people, res);
  await removeResources(people);
  await forgotPassword(people.user);
  ws.close();
  Object.values(streams).forEach((s) => s.close());
  finish();
}

function finish() {
  console.log(`\n${passed} passed, ${failures.length} failed`);
  if (failures.length) console.log('Failed:\n  ' + failures.join('\n  '));
  process.exit(failures.length ? 1 : 0);
}

main().catch((e) => {
  console.error(e);
  process.exit(2);
});
