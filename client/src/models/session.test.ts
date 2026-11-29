import { describe, expect, it } from 'vitest';
import { fakeToken, IN_A_DAY } from '../test/fixtures';
import { isExpired, sessionFromToken } from './session';

describe('sessionFromToken', () => {
  it('reads the account and role', () => {
    const s = sessionFromToken(fakeToken({ sub: 'volunteer:ab:1', role: 'volunteer', tv: 1, exp: IN_A_DAY }));
    expect(s?.accountId).toBe('volunteer:ab:1');
    expect(s?.role).toBe('volunteer');
    expect(isExpired(s!)).toBe(false);
  });

  it('refuses tokens that are not login tokens', () => {
    expect(sessionFromToken('garbage')).toBeNull();
    expect(sessionFromToken(fakeToken({ sub: 'user:ab:1', tv: 1, exp: IN_A_DAY }))).toBeNull(); // a reset token has no role
    expect(sessionFromToken(fakeToken({ sub: 'user:ab:1', role: 'admin', exp: IN_A_DAY }))).toBeNull();
  });
});
