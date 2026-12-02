// The everyday traffic every performance test replays: people checking and creating requests,
// organisations watching stock and handovers, volunteers watching tasks, and some logins.
// Only the load shape (options) differs between smoke, load, stress, spike, soak and breakpoint.

import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { REQUEST_URL } from './config.js';
import {
  addResource, body, createRequest, handoverHistory, handovers, listRequests, listResources, login, me, near, newPlace,
  post, register, setDuty, taskHistory, tasks,
} from './api.js';

const POOL_SIZE = Number(__ENV.POOL_SIZE || 10);

/**
 * Accounts shared by every virtual user, made once in setup(). Users live in empty places, so their
 * requests go through matching without using up anyone's stock.
 */
export function setupPool() {
  const pool = { users: [], orgs: [], volunteers: [] };
  for (let i = 0; i < POOL_SIZE; i++) {
    pool.users.push(register('user', newPlace()));
    const base = newPlace();
    const org = register('organisation', base);
    addResource(org.token, { type: 'WATER', ...base, totalQuantity: 1000, measuringMetric: 'L' });
    pool.orgs.push(org);
    const vol = register('volunteer', near(base, 0.01, 0));
    setDuty(vol.token, true);
    pool.volunteers.push(vol);
  }
  return pool;
}

const pick = (list) => list[Math.floor(Math.random() * list.length)];

// A cancel can meet the Matching Service mid-claim and get 409 "busy, retry shortly": expected.
const CANCEL_PARAMS = { responseCallback: http.expectedStatuses(200, 409), tags: { name: 'POST /requests/{id}/cancel' } };

function personJourney(user) {
  check(me(user.token), { 'person: profile': (r) => r.status === 200 });
  check(listRequests(user.token), { 'person: my requests': (r) => r.status === 200 });
  if (Math.random() < 0.3) {
    const res = createRequest(user, { type: 'FOOD', quantityRequired: 2, measuringMetric: 'kg' });
    check(res, { 'person: request created': (r) => r.status === 201 });
    const id = (body(res) || {}).request_id;
    if (id) {
      sleep(1);
      post(`${REQUEST_URL}/requests/${encodeURIComponent(id)}/cancel`, user.token, undefined, CANCEL_PARAMS);
    }
  }
}

function organisationJourney(org) {
  check(listResources(org.token), { 'organisation: inventory': (r) => r.status === 200 });
  check(handovers(org.token), { 'organisation: handovers': (r) => r.status === 200 });
  if (Math.random() < 0.2) check(handoverHistory(org.token), { 'organisation: history': (r) => r.status === 200 });
}

function volunteerJourney(vol) {
  check(tasks(vol.token), { 'volunteer: tasks': (r) => r.status === 200 });
  check(me(vol.token), { 'volunteer: profile': (r) => r.status === 200 });
  if (Math.random() < 0.2) check(taskHistory(vol.token), { 'volunteer: history': (r) => r.status === 200 });
}

/** One visit by a random kind of account: 55% people, 20% organisations, 20% volunteers, 5% logins. */
export function journey(pool) {
  const roll = Math.random();
  if (roll < 0.55) {
    group('person', () => personJourney(pick(pool.users)));
  } else if (roll < 0.75) {
    group('organisation', () => organisationJourney(pick(pool.orgs)));
  } else if (roll < 0.95) {
    group('volunteer', () => volunteerJourney(pick(pool.volunteers)));
  } else {
    group('login', () => check(login(pick(pool.users).email), { 'login: 200': (r) => r.status === 200 }));
  }
  sleep(Number(__ENV.THINK_TIME || 1));
}
