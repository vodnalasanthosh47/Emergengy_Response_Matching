// Thin wrappers over the ReliefLink APIs, shared by every test. Each returns the raw k6 response;
// the tests decide what to check.

import http from 'k6/http';
import { sleep } from 'k6';
import {
  JSON_HEADERS, MAILPIT_URL, NOTIFY_URL, PASSWORD, REQUEST_URL, RESOURCE_URL, authHeaders, unique,
} from './config.js';

// ---------- places ----------

/**
 * A random spot somewhere in India. Each test works in its own spot, so stock and volunteers left
 * by earlier runs are never the nearest match. Everything in one test stays within a couple of km.
 */
export function newPlace() {
  return { lat: 10 + Math.random() * 15, lng: 74 + Math.random() * 10 };
}

export function near(place, dLat, dLng) {
  return { lat: place.lat + dLat, lng: place.lng + dLng };
}

// ---------- HTTP ----------

const enc = encodeURIComponent;

function send(method, url, token, body, params = {}) {
  const base = token ? authHeaders(token) : JSON_HEADERS;
  const merged = { ...base, ...params, headers: { ...base.headers, ...(params.headers || {}) } };
  return http.request(method, url, body === undefined ? null : JSON.stringify(body), merged);
}

export const get = (url, token, params) => send('GET', url, token, undefined, params);
export const post = (url, token, body, params) => send('POST', url, token, body, params);
export const put = (url, token, body, params) => send('PUT', url, token, body, params);

/** The response body as JSON, or null when there is none (or it is not JSON). */
export function body(res) {
  try {
    return res.json();
  } catch (e) {
    return null;
  }
}

/** Calls fn every `every` seconds until it returns something truthy or `timeout` seconds pass. */
export function waitFor(fn, timeout = 25, every = 0.5) {
  const end = Date.now() + timeout * 1000;
  let last = fn();
  while (!last && Date.now() < end) {
    sleep(every);
    last = fn();
  }
  return last;
}

// ---------- accounts ----------

/**
 * Registers a fresh account and returns {id, token, email, place}. `extra` adds fields, e.g. a
 * volunteer's totalCapacity. Expected outcomes are tagged so a failed sign-up is easy to find.
 */
export function register(role, place, extra = {}) {
  const email = `${unique(role)}@example.com`;
  const res = post(`${RESOURCE_URL}/auth/register`, null, {
    userType: role,
    name: `k6 ${role}`,
    email,
    contact: '+91 90000 00000',
    password: PASSWORD,
    ...place,
    ...(role === 'volunteer' ? { totalCapacity: 50, transportSeats: 3 } : {}),
    ...extra,
  }, { tags: { name: 'POST /auth/register' } });
  const data = body(res) || {};
  return { id: data.id, token: data.token, email, place, status: res.status };
}

export function login(email, password = PASSWORD) {
  return post(`${RESOURCE_URL}/auth/login`, null, { email, password }, { tags: { name: 'POST /auth/login' } });
}

export const me = (token) => get(`${RESOURCE_URL}/me`, token, { tags: { name: 'GET /me' } });
export const updateMe = (token, changes) => put(`${RESOURCE_URL}/me`, token, changes, { tags: { name: 'PUT /me' } });
export const setDuty = (token, onDuty) => put(`${RESOURCE_URL}/me/duty`, token, { onDuty }, { tags: { name: 'PUT /me/duty' } });

/** An organisation, an on-duty volunteer and a user, all close together in a new place. */
export function newNeighbourhood() {
  const place = newPlace();
  const org = register('organisation', near(place, 0.009, 0));
  const vol = register('volunteer', near(place, 0.01, 0.002));
  const user = register('user', place);
  setDuty(vol.token, true);
  return { place, org, vol, user };
}

// ---------- inventory ----------

export function addResource(token, fields) {
  return post(`${RESOURCE_URL}/resources`, token, { is_mobile: false, ...fields }, { tags: { name: 'POST /resources' } });
}

export const listResources = (token, query = '') =>
  get(`${RESOURCE_URL}/resources${query}`, token, { tags: { name: 'GET /resources' } });
export const getResource = (token, id) =>
  get(`${RESOURCE_URL}/resources/${enc(id)}`, token, { tags: { name: 'GET /resources/{id}' } });
export const updateResource = (token, id, changes) =>
  put(`${RESOURCE_URL}/resources/${enc(id)}`, token, changes, { tags: { name: 'PUT /resources/{id}' } });

// ---------- requests ----------

export function createRequest(user, fields) {
  return post(`${REQUEST_URL}/requests`, user.token, { ...user.place, ...fields }, { tags: { name: 'POST /requests' } });
}

export const getRequest = (token, id) =>
  get(`${REQUEST_URL}/requests/${enc(id)}`, token, { tags: { name: 'GET /requests/{id}' } });
export const listRequests = (token) => get(`${REQUEST_URL}/requests`, token, { tags: { name: 'GET /requests' } });
export const cancelRequest = (token, id) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/cancel`, token, undefined, { tags: { name: 'POST /requests/{id}/cancel' } });
export const retryRequest = (token, id) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/retry`, token, undefined, { tags: { name: 'POST /requests/{id}/retry' } });
export const respond = (token, id, action) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/respond`, token, { action }, { tags: { name: 'POST /requests/{id}/respond' } });
export const pickup = (token, id, resourceId, otp) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/pickup`, token, { resource_id: resourceId, pickup_otp: otp },
    { tags: { name: 'POST /requests/{id}/pickup' } });
export const deliver = (token, id, otp) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/deliver`, token, { delivery_otp: otp }, { tags: { name: 'POST /requests/{id}/deliver' } });
/** pickupOtp: the code the passenger reads from their app (GET /requests/{id} as the user). */
export const startTrip = (token, id, pickupOtp) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/start`, token, { pickup_otp: pickupOtp }, { tags: { name: 'POST /requests/{id}/start' } });
export const checkin = (token, id, otp) =>
  post(`${REQUEST_URL}/requests/${enc(id)}/checkin`, token, { delivery_otp: otp }, { tags: { name: 'POST /requests/{id}/checkin' } });

export const tasks = (token) => get(`${REQUEST_URL}/tasks`, token, { tags: { name: 'GET /tasks' } });
export const taskHistory = (token) => get(`${REQUEST_URL}/tasks/history`, token, { tags: { name: 'GET /tasks/history' } });
export const handovers = (token) => get(`${REQUEST_URL}/handovers`, token, { tags: { name: 'GET /handovers' } });
export const handoverHistory = (token) =>
  get(`${REQUEST_URL}/handovers/history`, token, { tags: { name: 'GET /handovers/history' } });

/** Waits until the request reaches one of `statuses`; returns its last view either way. */
export function waitForStatus(token, id, statuses, timeout = 25) {
  let last = null;
  waitFor(() => {
    last = body(getRequest(token, id));
    return last && statuses.includes(last.status);
  }, timeout);
  return last || {};
}

// ---------- notifications ----------

export function ticket(token, scope) {
  return post(`${NOTIFY_URL}/events/ticket`, token, { scope }, { tags: { name: 'POST /events/ticket' } });
}

// ---------- email (Mailpit, local runs only) ----------

export function clearMailbox() {
  http.del(`${MAILPIT_URL}/api/v1/messages`);
}

/** The 6-digit code in the newest email to `email`, or null if none arrives in time. */
export function codeFromEmail(email, timeout = 10) {
  const message = waitFor(() => {
    const list = body(http.get(`${MAILPIT_URL}/api/v1/messages`)) || {};
    return (list.messages || []).find((m) => (m.To || []).some((t) => t.Address === email));
  }, timeout);
  if (!message) return null;
  const full = body(http.get(`${MAILPIT_URL}/api/v1/message/${message.ID}`)) || {};
  const match = (full.Text || '').match(/\b(\d{6})\b/);
  return match ? match[1] : null;
}

/** A code that is certainly wrong. */
export const wrongCode = (code) => (code === '000000' ? '111111' : '000000');
