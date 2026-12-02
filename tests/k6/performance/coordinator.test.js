// The storage Coordinator on its own: its internal API called directly (no Spring services in
// front), to find how many operations per second it can route, and whether it stays correct while
// doing so. Three modes:
//
//   k6 run tests/k6/performance/coordinator.test.js                     # mixed: ramp until it breaks
//   k6 run -e MODE=hot-shard tests/k6/performance/coordinator.test.js   # the same, every key on shard 0
//   k6 run -e MODE=contention tests/k6/performance/coordinator.test.js  # many writers, few keys
//
// mixed / hot-shard: arrivals rise to MAX_RATE operations/s over RAMP (500/s, 10m); 70% reads,
// 25% writes (half new records, half read-then-update), 5% queries to every shard. The run stops
// itself at 5% errors or p95 over 500 ms; the rate reached is the Coordinator's capacity on this
// setup. Comparing mixed and hot-shard shows how much spreading keys over shards helps.
//
// contention: VUS writers (50) increment a handful of counters with compare-and-set for DURATION
// (1m). Every counter must equal its version - 1: any lost or doubled update breaks that.
//
// Records are written under the collection "k6bench" with their own index fields, so the services'
// queries never see them. Needs COORDINATOR_URL and INTERNAL_TOKEN (see lib/config.js); on
// Kubernetes, port-forward the Coordinator first.

import http from 'k6/http';
import { check } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import { COORDINATOR_URL, INTERNAL_TOKEN } from '../lib/config.js';

const MODE = __ENV.MODE || 'mixed';
const SHARDS = Number(__ENV.SHARD_COUNT || 3);
const RUN = Date.now().toString(36);
const PARAMS = { headers: { 'Content-Type': 'application/json', 'X-Internal-Token': INTERNAL_TOKEN } };

const casConflicts = new Counter('cas_conflicts');
const casWins = new Counter('cas_wins');
const counterConsistent = new Rate('counter_consistent');
const queryDuration = new Trend('query_duration', true);

// ---------- shard routing (as the Coordinator does it: crc32(routingToken) mod SHARD_COUNT) ----------

const CRC_TABLE = (() => {
  const t = [];
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t.push(c >>> 0);
  }
  return t;
})();

function crc32(s) {
  let c = 0xffffffff;
  for (let i = 0; i < s.length; i++) c = CRC_TABLE[(c ^ s.charCodeAt(i)) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

const shardOf = (token) => crc32(token) % SHARDS;

/** A routing token; on hot-shard runs, only tokens that land on shard 0. */
function token() {
  for (;;) {
    const t = `t${Math.random().toString(36).slice(2, 8)}`;
    if (MODE !== 'hot-shard' || shardOf(t) === 0) return t;
  }
}

// ---------- calls ----------

const keyUrl = (key) => `${COORDINATOR_URL}/internal/data/${encodeURIComponent(key)}`;
const newKey = () => `k6bench:${token()}:${RUN}-${Math.random().toString(36).slice(2, 10)}`;

function read(key) {
  return http.get(keyUrl(key), { ...PARAMS, tags: { name: 'GET /internal/data' } });
}

function write(key, value, expectedVersion, bucket) {
  return http.put(keyUrl(key), JSON.stringify({ value, indexes: { benchRun: RUN, benchBucket: bucket }, expectedVersion }), {
    ...PARAMS,
    tags: { name: 'PUT /internal/data' },
    responseCallback: http.expectedStatuses(200, 409), // 409: someone else updated it first
  });
}

function query(bucket) {
  const res = http.post(`${COORDINATOR_URL}/internal/query`,
    JSON.stringify({ filter: { 'indexes.benchRun': RUN, 'indexes.benchBucket': bucket }, limit: 20 }),
    { ...PARAMS, tags: { name: 'POST /internal/query' } });
  queryDuration.add(res.timings.duration);
  return res;
}

function json(res) {
  try {
    return res.json();
  } catch (e) {
    return {};
  }
}

// ---------- options ----------

const LOAD = {
  scenarios: {
    coordinator: {
      executor: 'ramping-arrival-rate',
      startRate: 20,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: Number(__ENV.MAX_VUS || 1000),
      stages: [{ duration: __ENV.RAMP || '10m', target: Number(__ENV.MAX_RATE || 500) }],
    },
  },
  thresholds: {
    http_req_failed: [{ threshold: 'rate<0.05', abortOnFail: true, delayAbortEval: '20s' }],
    http_req_duration: [{ threshold: 'p(95)<500', abortOnFail: true, delayAbortEval: '20s' }],
    checks: ['rate>0.99'],
  },
};

const CONTENTION = {
  vus: Number(__ENV.VUS || 50),
  duration: __ENV.DURATION || '1m',
  thresholds: {
    counter_consistent: ['rate==1.0'], // no lost or doubled updates
    cas_wins: ['count>0'],
    http_req_failed: ['rate<0.01'],
  },
};

export const options = { ...(MODE === 'contention' ? CONTENTION : LOAD), setupTimeout: '5m' };

// ---------- setup: records to read and update ----------

const COUNTERS = Number(__ENV.COUNTERS || 5);
const PRELOAD = Number(__ENV.PRELOAD || 300);

export function setup() {
  const cluster = http.get(`${COORDINATOR_URL}/internal/cluster`, PARAMS);
  if (cluster.status !== 200) throw new Error(`Coordinator not reachable at ${COORDINATOR_URL} (status ${cluster.status})`);

  const keys = [];
  const count = MODE === 'contention' ? COUNTERS : PRELOAD;
  for (let i = 0; i < count; i++) {
    const key = newKey();
    const res = write(key, MODE === 'contention' ? { count: 0 } : { n: i, note: 'k6 benchmark record' }, 0, i % 10);
    if (res.status === 200) keys.push(key);
  }
  if (!keys.length) throw new Error('could not write any records through the Coordinator');
  return { keys };
}

// ---------- the work ----------

/** Read, then write back count + 1 at the version read. A 409 means another writer won: fine. */
function increment(key) {
  const doc = json(read(key));
  if (!doc.version) return;
  const count = (doc.value || {}).count;
  counterConsistent.add(count === doc.version - 1);
  const res = write(key, { count: count + 1 }, doc.version, 0);
  if (res.status === 200) {
    casWins.add(1);
    const saved = json(res);
    counterConsistent.add(saved.version === doc.version + 1 && (saved.value || {}).count === count + 1);
  } else if (res.status === 409) {
    casConflicts.add(1);
  }
}

function mixed(keys) {
  const roll = Math.random();
  const key = keys[Math.floor(Math.random() * keys.length)];
  if (roll < 0.7) {
    check(read(key), { 'read: 200': (r) => r.status === 200 });
  } else if (roll < 0.825) {
    check(write(newKey(), { note: 'k6 benchmark record' }, 0, Math.floor(Math.random() * 10)), {
      'create: 200': (r) => r.status === 200,
    });
  } else if (roll < 0.95) {
    const doc = json(read(key));
    check(write(key, { ...(doc.value || {}), touched: Date.now() }, doc.version || 0, 0), {
      'update: 200 or 409': (r) => r.status === 200 || r.status === 409,
    });
  } else {
    check(query(Math.floor(Math.random() * 10)), {
      'query: 200': (r) => r.status === 200,
      'query: every shard answered': (r) => json(r).partial === false,
    });
  }
}

export default function ({ keys }) {
  if (MODE === 'contention') {
    increment(keys[Math.floor(Math.random() * keys.length)]);
  } else {
    mixed(keys);
  }
}

/** On contention runs: print each counter, which must equal its version - 1. */
export function teardown({ keys }) {
  if (MODE !== 'contention') return;
  for (const key of keys) {
    const doc = json(read(key));
    console.log(`${key}: count ${(doc.value || {}).count}, version ${doc.version}`);
  }
}
