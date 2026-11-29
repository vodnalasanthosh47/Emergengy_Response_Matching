import { eventsApi } from '../api/eventsApi';
import type { GeoPoint } from '../models/geo';
import { watchPosition } from './geolocationService';

const IDLE_INTERVAL_MS = 60_000;
const TASK_INTERVAL_MS = 10_000;

/**
 * Sends an on-duty volunteer's position to the Notification Service (N5): every 60 s while idle,
 * and every 10 s per active task, so matching knows who is nearby and users can follow their delivery.
 * Best-effort: without the stream the app works, just without live positions.
 */
export function startGpsReporting(activeRequestIds: () => string[]): () => void {
  let socket: WebSocket | null = null;
  let last: GeoPoint | null = null;
  let lastSent = 0;
  let stopped = false;
  let retry: ReturnType<typeof setTimeout> | undefined;

  const send = () => {
    if (!last || socket?.readyState !== WebSocket.OPEN) return;
    lastSent = Date.now();
    const ids = activeRequestIds();
    if (ids.length === 0) socket.send(JSON.stringify(last));
    ids.forEach((id) => socket!.send(JSON.stringify({ ...last, request_id: id })));
  };

  async function open() {
    if (stopped || typeof WebSocket === 'undefined') return;
    try {
      const { ticket } = await eventsApi.ticket('gps');
      if (stopped) return;
      socket = new WebSocket(eventsApi.gpsSocketUrl(ticket));
      socket.onopen = send;
      socket.onclose = () => {
        if (!stopped) retry = setTimeout(open, IDLE_INTERVAL_MS);
      };
    } catch {
      if (!stopped) retry = setTimeout(open, IDLE_INTERVAL_MS);
    }
  }

  const stopWatching = watchPosition((p) => {
    last = p;
    const due = activeRequestIds().length > 0 ? TASK_INTERVAL_MS : IDLE_INTERVAL_MS;
    if (Date.now() - lastSent >= due) send();
  });
  const interval = setInterval(send, IDLE_INTERVAL_MS);
  void open();

  return () => {
    stopped = true;
    stopWatching();
    clearInterval(interval);
    clearTimeout(retry);
    socket?.close();
  };
}
