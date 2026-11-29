import { describe, expect, it } from 'vitest';
import { placeFromPhoton, placeLabel } from './place';

const feature = (properties: Record<string, string>) => ({ geometry: { coordinates: [77.6634, 12.8436] as [number, number] }, properties });

describe('placeFromPhoton', () => {
  it('names a building with its street and area, each once', () => {
    const p = placeFromPhoton(feature({ name: 'New Hostel', street: 'iiitb backgate', locality: 'Electronics City Phase 1',
      city: 'Electronic City', state: 'Karnataka' }));
    expect(p).toMatchObject({ lat: 12.8436, lng: 77.6634, name: 'New Hostel' });
    expect(placeLabel(p)).toBe('New Hostel, iiitb backgate, Electronics City Phase 1, Electronic City');
  });

  it('falls back to the street, then the area, when there is no name', () => {
    expect(placeFromPhoton(feature({ housenumber: '12', street: 'MG Road', city: 'Bengaluru' })).name).toBe('12 MG Road');
    expect(placeFromPhoton(feature({ locality: 'Koramangala', city: 'Bengaluru' })).name).toBe('Koramangala');
  });

  it('does not repeat the name in the detail', () => {
    const p = placeFromPhoton(feature({ name: 'Electronic City', city: 'Electronic City', state: 'Karnataka' }));
    expect(placeLabel(p)).toBe('Electronic City, Karnataka');
  });
});
