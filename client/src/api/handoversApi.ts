import { http } from './http';
import type { HandoverListDto, PastHandoverListDto, StatusDto } from './dto';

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
};
