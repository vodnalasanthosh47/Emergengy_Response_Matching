import { describe, expect, it } from 'vitest';
import { placeFromGeoapify, placeFromNominatim, placeLabel } from './place';

describe('placeFromNominatim', () => {
  it('names a place with its city and state, each once', () => {
    const p = placeFromNominatim({ lat: '13.0027353', lon: '77.5703253', name: 'Malleswaram',
      address: { suburb: 'Malleswaram', city_district: 'Bengaluru West City Corporation', city: 'Bengaluru', state: 'Karnataka' } });
    expect(p).toEqual({ lat: 13.0027353, lng: 77.5703253, name: 'Malleswaram', detail: 'Bengaluru West City Corporation, Bengaluru, Karnataka' });
  });

  it('falls back to the street, then the area, for unnamed points', () => {
    expect(placeFromNominatim({ lat: '1', lon: '2', name: '', address: { house_number: '12', road: 'Sampige Road', city: 'Bengaluru' } }).name).toBe('12 Sampige Road');
    expect(placeFromNominatim({ lat: '1', lon: '2', address: { town: 'Hosur' } }).name).toBe('Hosur');
  });
});

describe('placeFromGeoapify', () => {
  it('names a place with its area and city, each once', () => {
    const p = placeFromGeoapify({ lat: 13.0035, lon: 77.5709, name: 'Malleshwaram', suburb: 'Malleshwaram', city: 'Bengaluru', state: 'Karnataka' });
    expect(p).toEqual({ lat: 13.0035, lng: 77.5709, name: 'Malleshwaram', detail: 'Bengaluru, Karnataka' });
  });

  it('falls back to the street, then the address line', () => {
    expect(placeFromGeoapify({ lat: 1, lon: 2, housenumber: '12', street: 'Sampige Road', city: 'Bengaluru' }).name).toBe('12 Sampige Road');
    expect(placeFromGeoapify({ lat: 1, lon: 2, address_line1: 'Somewhere' }).name).toBe('Somewhere');
  });
});

describe('placeLabel', () => {
  it('joins the name and where it is, or just the name', () => {
    expect(placeLabel({ lat: 1, lng: 2, name: 'Malleswaram', detail: 'Bengaluru, Karnataka' })).toBe('Malleswaram, Bengaluru, Karnataka');
    expect(placeLabel({ lat: 1, lng: 2, name: 'Hosur', detail: '' })).toBe('Hosur');
  });
});
