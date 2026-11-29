import { describe, expect, it } from 'vitest';
import { requestDto } from '../test/fixtures';
import { OFFER_WINDOW_MS, VolunteerTask } from './task';

describe('VolunteerTask', () => {
  it('says what to do next', () => {
    expect(new VolunteerTask(requestDto({ status: 'MATCHED' })).nextAction).toBe('answer');
    expect(new VolunteerTask(requestDto({ status: 'ACCEPTED' })).nextAction).toBe('collect');
    expect(new VolunteerTask(requestDto({ status: 'ACCEPTED', type: 'TRANSPORT', mode: 'SERVICE' })).nextAction).toBe('start');
    expect(new VolunteerTask(requestDto({ status: 'IN_TRANSIT' })).nextAction).toBe('deliver');
  });

  it('gives an offer ten minutes from the match', () => {
    const t = new VolunteerTask(requestDto({ status: 'MATCHED', matchedAt: '2026-11-19T10:00:00Z' }));
    expect(t.offerExpiresAt!.getTime() - new Date('2026-11-19T10:00:00Z').getTime()).toBe(OFFER_WINDOW_MS);
    expect(new VolunteerTask(requestDto({ status: 'ACCEPTED', matchedAt: '2026-11-19T10:00:00Z' })).offerExpiresAt).toBeNull();
  });

  it('joins pickup details onto the allocations', () => {
    const t = new VolunteerTask(requestDto({
      status: 'ACCEPTED',
      allocations: [
        { resource_id: 'r1', quantity: 20, pickedUpAt: '2026-11-19T10:30:00Z' },
        { resource_id: 'r2', quantity: 10, pickedUpAt: null },
      ],
      pickups: [{ resource_id: 'r2', quantity: 10, pickedUpAt: null, location: { lat: 1, lng: 2 }, organisation: { name: 'City Depot', contact: '123' } }],
    }));
    expect(t.pickups.map((p) => [p.resourceId, p.done, p.organisation?.name ?? null])).toEqual([['r1', true, null], ['r2', false, 'City Depot']]);
    expect(t.pickupsLeft).toBe(1);
    expect(t.statusLabel).toBe('1 pickup left');
    expect(t.canAbandon).toBe(false);
  });
});
