import type { RequestDto } from '../api/dto';

/** A request as the Request Service returns it, with overrides. */
export function requestDto(overrides: Partial<RequestDto> = {}): RequestDto {
  return {
    request_id: 'request:ab12cd34:q1',
    user_id: 'user:aaaa1111:u1',
    type: 'WATER',
    mode: 'DELIVERY',
    quantityRequired: 20,
    measuringMetric: 'L',
    location: { lat: 12.9716, lng: 77.5946, geoCell: 'tdr1w' },
    status: 'PENDING',
    timeOfRequest: '2026-11-19T10:00:00Z',
    allocations: [],
    updatedAt: '2026-11-19T10:00:00Z',
    ...overrides,
  };
}

/** An unsigned JWT with these claims (the client never checks signatures). */
export function fakeToken(claims: Record<string, unknown>): string {
  const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `${b64({ alg: 'HS256' })}.${b64(claims)}.sig`;
}

export const IN_A_DAY = Math.floor(Date.now() / 1000) + 86_400;
