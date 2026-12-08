import type { EventDto } from '../api/dto';

/** What each event means to a person, for the short toast shown when it arrives. */
const MESSAGES: Record<string, string> = {
  TASK_ASSIGNED: 'You have a new task offer',
  PICKUP_SCHEDULED: 'A volunteer is coming to collect supplies',
  BOOKING_HELD: 'A shelter booking was made',
  MATCHED: 'We found help for your request',
  SEARCH_WIDENED: "We're searching a wider area",
  UNFULFILLED: "We couldn't find help in time",
  ACCEPTED: 'Your request was accepted',
  PICKUP_CONFIRMED: 'Supplies were picked up',
  EN_ROUTE: 'Help is on the way',
  COMPLETED: 'Request completed',
  REQUEST_CANCELLED: 'A request was cancelled',
  TASK_WITHDRAWN: 'The volunteer dropped out, so the request is back in the search',
  OVERDUE: 'A delivery is running late',
  BOOKING_EXPIRED: 'A shelter booking expired',
  GUEST_CHECKED_OUT: 'A guest checked out; their beds are free again',
  CHECKED_OUT_BY_SHELTER: 'The shelter checked you out',
};

export interface AppNotification {
  event: string;
  message: string;
  requestId: string | null;
}

export function toNotification(dto: EventDto): AppNotification {
  const requestId = typeof dto.payload?.request_id === 'string' ? dto.payload.request_id : null;
  return { event: dto.event, message: MESSAGES[dto.event] ?? 'Something changed', requestId };
}
