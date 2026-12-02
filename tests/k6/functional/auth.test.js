// Accounts and authentication (FR01): register, log in, and what a token lets you do.
//
//   k6 run tests/k6/functional/auth.test.js
//
// Every account is new (unique email), so the test can run any number of times.

import http from 'k6/http';
import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS, JSON_HEADERS, PASSWORD, RESOURCE_URL, authHeaders, jwtClaims, unique } from '../lib/config.js';

export const options = FUNCTIONAL_OPTIONS;

const BENGALURU = { lat: 12.9716, lng: 77.5946 };

function register(body) {
  return http.post(`${RESOURCE_URL}/auth/register`, JSON.stringify(body), JSON_HEADERS);
}

function login(email, password) {
  return http.post(`${RESOURCE_URL}/auth/login`, JSON.stringify({ email, password }), JSON_HEADERS);
}

function account(role, extra = {}) {
  return {
    userType: role,
    name: `k6 ${role}`,
    email: `${unique(role)}@example.com`,
    contact: '+91 90000 00000',
    password: PASSWORD,
    ...BENGALURU,
    ...extra,
  };
}

export default function () {
  const accounts = {};

  group('registering each role gives an ID of that kind and a token with that role', () => {
    const bodies = {
      user: account('user'),
      volunteer: account('volunteer', { totalCapacity: 40, transportSeats: 2 }),
      organisation: account('organisation'),
    };
    for (const [role, body] of Object.entries(bodies)) {
      const res = register(body);
      check(res, {
        [`${role}: 201 Created`]: (r) => r.status === 201,
        [`${role}: ID is a ${role} key`]: (r) => r.json('id').startsWith(`${role}:`),
        [`${role}: token carries the role`]: (r) => jwtClaims(r.json('token')).role === role,
        [`${role}: token is for this account`]: (r) => jwtClaims(r.json('token')).sub === r.json('id'),
      });
      accounts[role] = { ...body, id: res.json('id'), token: res.json('token') };
    }
  });

  group('login returns the same account', () => {
    const vol = accounts.volunteer;
    const res = login(vol.email, PASSWORD);
    check(res, {
      'login: 200': (r) => r.status === 200,
      'login: same account ID': (r) => r.json('id') === vol.id,
      'login: email is case- and space-insensitive': () => login(`  ${vol.email.toUpperCase()} `, PASSWORD).status === 200,
    });
  });

  group('a wrong password and an unknown email look the same', () => {
    const wrong = login(accounts.user.email, 'wrong password');
    const unknown = login(`${unique('nobody')}@example.com`, PASSWORD);
    check(null, {
      'wrong password: 401': () => wrong.status === 401,
      'unknown email: 401': () => unknown.status === 401,
      'same message for both (no email probing)': () => wrong.json('error') === unknown.json('error'),
    });
  });

  group('a taken email is refused, whatever its case and spacing', () => {
    const again = account('user', { email: `  ${accounts.user.email.toUpperCase()}  ` });
    check(register(again), { 'duplicate email: 409': (r) => r.status === 409 });
  });

  group('invalid registrations are refused with a reason', () => {
    const cases = {
      'malformed email': account('user', { email: 'not-an-email' }),
      'short password': account('user', { password: 'short' }),
      'volunteer without capacity': account('volunteer'),
      'latitude out of range': account('user', { lat: 123 }),
      'unknown role': account('admin'),
    };
    for (const [name, body] of Object.entries(cases)) {
      const res = register(body);
      check(res, {
        [`${name}: 400`]: (r) => r.status === 400,
        [`${name}: error message given`]: (r) => typeof r.json('error') === 'string' && r.json('error').length > 0,
      });
    }
  });

  group('the token opens GET /me, and only a real token does', () => {
    const user = accounts.user;
    const me = http.get(`${RESOURCE_URL}/me`, authHeaders(user.token));
    check(me, {
      '/me: 200 with a valid token': (r) => r.status === 200,
      '/me: shows the account': (r) => r.json('email') === user.email,
      '/me: never returns the password hash': (r) => r.json('passwordHash') === undefined,
    });

    const forged = user.token.slice(0, -4) + (user.token.endsWith('AAAA') ? 'BBBB' : 'AAAA');
    check(null, {
      '/me: 401 without a token': () => http.get(`${RESOURCE_URL}/me`).status === 401,
      '/me: 401 with a forged signature': () => http.get(`${RESOURCE_URL}/me`, authHeaders(forged)).status === 401,
      '/me: 401 with garbage': () => http.get(`${RESOURCE_URL}/me`, authHeaders('garbage')).status === 401,
    });
  });
}
