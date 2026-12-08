import { http } from './http';
import type { GuestListDto, HandoverListDto, PastHandoverListDto, StatusDto } from './dto';

const path = (id: string) => `/requests/${encodeURIComponent(id)}`;

/** Request Service: the organisation's side (Q4, Q7, Q15 and its history). */
export const handoversApi = {
  list: () => http.get<HandoverListDto>('/handovers'),
  /** Handovers already done, newest first. */
  history: () => http.get<PastHandoverListDto>('/handovers/history'),
  confirmPickup: (requestId: string, resourceId: string, pickupOtp: string) =>
    http.post<StatusDto>(`${path(requestId)}/pickup`, { resource_id: resourceId, pickup_otp: pickupOtp }),
  checkIn: (requestId: string, deliveryOtp: string) =>
    http.post<StatusDto>(`${path(requestId)}/checkin`, { delivery_otp: deliveryOtp }),
  /** Guests checked in at the organisation's shelters right now. */
  guests: () => http.get<GuestListDto>('/handovers/guests'),
  /** Checks out a guest who left without doing it themselves; their beds go back. */
  checkOut: (requestId: string) => http.post<StatusDto>(`${path(requestId)}/checkout`),
};
