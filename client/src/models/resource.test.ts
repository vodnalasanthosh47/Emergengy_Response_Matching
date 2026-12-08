import { describe, expect, it } from 'vitest';
import type { ResourceDto } from '../api/dto';
import { Resource } from './resource';

const dto = (over: Partial<ResourceDto> = {}): ResourceDto => ({
  resource_id: 'resource:tdr1w:r1', provider_org_id: 'organisation:tdr1w:o1', type: 'SHELTER', is_mobile: false,
  location: { lat: 13, lng: 77.5 }, totalQuantity: 10, quantityAvailable: 10, reservations: {},
  measuringMetric: 'beds', status: 'AVAILABLE', createdAt: '2026-11-19T10:00:00Z', ...over,
});

describe('Resource', () => {
  it('can be removed only when nothing is promised from it and no guests are in', () => {
    expect(new Resource(dto()).canRemove).toBe(true);
    expect(new Resource(dto({ reservations: { 'request:a:1': 2 } })).canRemove).toBe(false);
    expect(new Resource(dto({ occupants: { 'request:a:2': 3 } })).canRemove).toBe(false);
  });
});
