import { describe, expect, it } from 'vitest';
import type { RequestDto } from '../api/dto';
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
    expect(new EmergencyRequest(requestDto({ status: 'PENDING', delivery_otp: '135790' })).codeToShow).toBeNull();
    expect(new EmergencyRequest(requestDto({ status: 'IN_TRANSIT', delivery_otp: '135790' })).codeToShow?.code).toBe('135790');
    expect(new EmergencyRequest(requestDto({ status: 'IN_TRANSIT' })).codeToShow).toBeNull();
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

  it('gives a passenger the pickup code until the ride starts, then the arrival code', () => {
    const ride = (status: RequestDto['status']) => new EmergencyRequest(requestDto({
      type: 'TRANSPORT', mode: 'SERVICE', status, pickup_otp: '246810', delivery_otp: '135790',
    }));
    expect(ride('ACCEPTED').codeToShow).toEqual({ code: '246810', hint: 'Give this code to your driver when they pick you up' });
    expect(ride('MATCHED').codeToShow?.code).toBe('246810');
    expect(ride('IN_TRANSIT').codeToShow).toEqual({ code: '135790', hint: 'Give this code to your driver when you arrive' });
    expect(ride('COMPLETED').codeToShow).toBeNull();
  });

  it('lets a checked-in shelter guest release the beds, once', () => {
    const stay = (over: Partial<RequestDto>) => new EmergencyRequest(requestDto({
      type: 'SHELTER', mode: 'DIRECT', quantityRequired: 2, measuringMetric: 'beds', ...over,
    }));
    expect(stay({ status: 'MATCHED' }).canCheckOut).toBe(false);
    expect(stay({ status: 'COMPLETED' }).canCheckOut).toBe(true);
    expect(stay({ status: 'COMPLETED' }).statusLabel).toBe('Checked in');
    const left = stay({ status: 'COMPLETED', checkedOutAt: '2026-11-20T08:00:00Z' });
    expect(left.canCheckOut).toBe(false);
    expect(left.statusLabel).toBe('Checked out');
    expect(new EmergencyRequest(requestDto({ status: 'COMPLETED' })).canCheckOut).toBe(false); // a delivery
  });

  it('links a shelter booking and its ride both ways', () => {
    const booking = new EmergencyRequest(requestDto({ type: 'SHELTER', mode: 'DIRECT', needsRide: true, ride_request_id: 'request:r:ride' }));
    expect(booking.needsRide).toBe(true);
    expect(booking.rideRequestId).toBe('request:r:ride');
    const ride = new EmergencyRequest(requestDto({ type: 'TRANSPORT', mode: 'SERVICE', booking_request_id: 'request:b:bed' }));
    expect(ride.bookingRequestId).toBe('request:b:bed');
  });

  it('keeps a stay active while the guest is checked in, and shows where the bed is', () => {
    const stay = (over: Partial<RequestDto>) => new EmergencyRequest(requestDto({ type: 'SHELTER', mode: 'DIRECT', ...over }));
    expect(stay({ status: 'COMPLETED' }).isFinished).toBe(false);
    expect(stay({ status: 'COMPLETED', checkedOutAt: '2026-11-20T08:00:00Z' }).isFinished).toBe(true);
    const held = stay({ status: 'MATCHED', shelter: { resource_id: 'resource:x:s', location: { lat: 13, lng: 77.5, place: 'Community Hall' } } });
    expect(held.shelter).toEqual({ lat: 13, lng: 77.5, place: 'Community Hall' });
  });
});

