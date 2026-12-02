// Forgot password (FR19): a 6-digit code by email, verified for a short-lived reset token, then a
// new password. Reads the email from Mailpit, so it runs against the local stack only.
//
//   k6 run tests/k6/functional/password-reset.test.js

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS, PASSWORD, RESOURCE_URL } from '../lib/config.js';
import { body, clearMailbox, codeFromEmail, login, me, newPlace, post, register, wrongCode } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

const forgot = (email) => post(`${RESOURCE_URL}/auth/password/forgot`, null, { email });
const verify = (email, code) => post(`${RESOURCE_URL}/auth/password/verify`, null, { email, code });
const reset = (resetToken, newPassword) => post(`${RESOURCE_URL}/auth/password/reset`, null, { resetToken, newPassword });

export default function () {
  const user = register('user', newPlace());
  const newPassword = 'brand new pass';
  clearMailbox();

  group('an unknown email gets the same answer (no email probing)', () => {
    check(forgot(`nobody.${Date.now()}@example.com`), { 'unknown email: 202': (r) => r.status === 202 });
  });

  let code = null;
  group('asking for a code sends an email', () => {
    check(forgot(user.email), { 'code requested: 202': (r) => r.status === 202 });
    code = codeFromEmail(user.email);
    check(code, { 'the email holds a 6-digit code': (c) => /^\d{6}$/.test(c || '') });
  });

  let resetToken = null;
  group('only the right code gives a reset token', () => {
    check(verify(user.email, wrongCode(code)), { 'wrong code: 400': (r) => r.status === 400 });
    const res = verify(user.email, code);
    resetToken = (body(res) || {}).resetToken;
    check(res, {
      'right code: 200': (r) => r.status === 200,
      'a reset token comes back': () => typeof resetToken === 'string',
    });
  });

  group('the reset token sets a new password and signs out old sessions', () => {
    check(reset('not-a-token', newPassword), { 'forged reset token: refused': (r) => r.status === 400 || r.status === 401 });
    check(reset(resetToken, 'short'), { 'too-short password: 400': (r) => r.status === 400 });

    const res = reset(resetToken, newPassword);
    check(res, {
      'new password set: 200': (r) => r.status === 200,
      'logged in straight away (token)': (r) => typeof r.json('token') === 'string',
    });
    check(me(user.token), { 'the old session is signed out: 401': (r) => r.status === 401 });
    check(login(user.email, PASSWORD), { 'the old password is refused': (r) => r.status === 401 });
    check(login(user.email, newPassword), { 'the new password logs in': (r) => r.status === 200 });
    check(reset(resetToken, 'yet another pass'), { 'the reset token works only once': (r) => r.status !== 200 });
  });

  // Another account: a second code for the same email is only sent after RESET_RESEND_AFTER (60 s).
  group('a code is used up by too many wrong guesses (RESET_MAX_ATTEMPTS, 5)', () => {
    const other = register('user', newPlace());
    forgot(other.email);
    const fresh = codeFromEmail(other.email);
    for (let i = 0; i < 5; i++) verify(other.email, wrongCode(fresh));
    check(verify(other.email, fresh), { 'right code after 5 wrong ones: refused': (r) => r.status !== 200 });
  });
}
