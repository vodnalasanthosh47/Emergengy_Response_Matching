import { http } from './http';
import type { TicketDto } from './dto';

export type StreamScope = 'events' | 'gps' | `tracking:${string}`;

/**
 * Notification Service: browsers cannot put a token header on EventSource or WebSocket, so each
 * stream is opened with a short-lived ticket (N8) in the URL.
 */
export const eventsApi = {
  ticket: (scope: StreamScope) => http.post<TicketDto>('/events/ticket', { scope }),
  eventsUrl: (ticket: string) => `/events?ticket=${encodeURIComponent(ticket)}`,
  trackingUrl: (requestId: string, ticket: string) =>
    `/tracking/${encodeURIComponent(requestId)}/stream?ticket=${encodeURIComponent(ticket)}`,
  gpsSocketUrl: (ticket: string) => {
    const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${proto}//${window.location.host}/tracking/ws?ticket=${encodeURIComponent(ticket)}`;
  },
};
