import { http } from './http';
import type { RequestDto, StatusDto } from './dto';

const path = (id: string) => `/requests/${encodeURIComponent(id)}`;

export type TaskAnswer = 'ACCEPT' | 'REJECT' | 'ABANDON';

/** Request Service: the volunteer's side (Q2, Q5, Q6, Q10). */
export const tasksApi = {
  list: () => http.get<RequestDto[]>('/tasks'),
  /** Tasks the volunteer accepted that have ended (completed or cancelled), newest first. */
  history: () => http.get<RequestDto[]>('/tasks/history'),
  respond: (id: string, action: TaskAnswer) => http.post<StatusDto>(`${path(id)}/respond`, { action }),
  /** The pickup code the passenger gives the driver when they get in. */
  startTrip: (id: string, pickupOtp: string) => http.post<StatusDto>(`${path(id)}/start`, { pickup_otp: pickupOtp }),
  deliver: (id: string, deliveryOtp: string) =>
    http.post<StatusDto>(`${path(id)}/deliver`, { delivery_otp: deliveryOtp }),
};
