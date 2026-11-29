import { describe, expect, it } from 'vitest';
import { requestDto } from '../test/fixtures';
import { EmergencyRequest } from './emergencyRequest';

const picked = { resource_id: 'resource:tdr1w:r1', quantity: 10, pickedUpAt: '2026-11-19T10:30:00Z' };
const waiting = { resource_id: 'resource:tdr1w:r2', quantity: 10, pickedUpAt: null };

describe('EmergencyRequest', () => {
  it('names statuses the way a person would', () => {
    expect(new EmergencyRequest(requestDto({ status: 'MATCHING' })).statusLabel).toBe('Searching');
    expect(new EmergencyRequest(requestDto({ status: 'MATCHED' })).statusLabel).toBe('Volunteer found');
    expect(new EmergencyRequest(requestDto({ status: 'MATCHED', type: 'SHELTER', mode: 'DIRECT' })).statusLabel).toBe('Bed booked');
    expect(new EmergencyRequest(requestDto({ status: 'COMPLETED', type: 'SHELTER', mode: 'DIRECT' })).statusLabel).toBe('Checked in');
    expect(new EmergencyRequest(requestDto({ status: 'ACCEPTED', allocations: [picked, waiting] })).statusLabel).toBe('Collecting');
  });

  it('allows cancelling only until something is picked up', () => {
    expect(new EmergencyRequest(requestDto({ status: 'PENDING' })).canCancel).toBe(true);
    expect(new EmergencyRequest(requestDto({ status: 'ACCEPTED', allocations: [waiting] })).canCancel).toBe(true);
    expect(new EmergencyRequest(requestDto({ status: 'ACCEPTED', allocations: [picked, waiting] })).canCancel).toBe(false);
    expect(new EmergencyRequest(requestDto({ status: 'IN_TRANSIT' })).canCancel).toBe(false);
    expect(new EmergencyRequest(requestDto({ status: 'COMPLETED' })).canCancel).toBe(false);
  });

  it('offers a retry only after the search gave up', () => {
    expect(new EmergencyRequest(requestDto({ status: 'UNFULFILLED' })).canRetry).toBe(true);
    expect(new EmergencyRequest(requestDto({ status: 'PENDING' })).canRetry).toBe(false);
  });

  it('shows the delivery code only while someone is coming', () => {
    expect(new EmergencyRequest(requestDto({ status: 'PENDING', delivery_otp: '135790' })).showsDeliveryCode).toBe(false);
    expect(new EmergencyRequest(requestDto({ status: 'IN_TRANSIT', delivery_otp: '135790' })).showsDeliveryCode).toBe(true);
    expect(new EmergencyRequest(requestDto({ status: 'IN_TRANSIT' })).showsDeliveryCode).toBe(false);
  });

  it('tracks progress per fulfilment mode', () => {
    const delivery = new EmergencyRequest(requestDto({ status: 'ACCEPTED' })).progress;
    expect(delivery.map((s) => s.state)).toEqual(['done', 'done', 'current', 'todo', 'todo']);
    const shelter = new EmergencyRequest(requestDto({ status: 'COMPLETED', type: 'SHELTER', mode: 'DIRECT' })).progress;
    expect(shelter.map((s) => s.label)).toEqual(['Searching', 'Bed booked', 'Checked in']);
    expect(shelter.every((s) => s.state === 'done')).toBe(true);
  });

  it('formats its title with the unit', () => {
    expect(new EmergencyRequest(requestDto({ type: 'SHELTER', mode: 'DIRECT', quantityRequired: 1, measuringMetric: 'beds' })).title).toBe('Shelter · 1 bed');
  });
});
