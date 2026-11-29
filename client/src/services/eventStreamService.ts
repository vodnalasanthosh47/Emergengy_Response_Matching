import { eventsApi } from '../api/eventsApi';
import type { EventDto } from '../api/dto';

export type StreamEvent = { kind: 'resync' } | { kind: 'event'; event: EventDto };

const POLL_MS = 20_000;
const MAX_BACKOFF_MS = 30_000;

/**
 * Live updates from the Notification Service (N2, N8): get a ticket, open an EventSource, and on
 * any drop get a fresh ticket and reconnect with backoff (an old ticket is refused). Every
 * connect starts with a "resync", the cue to re-read state; each event then arrives as
 * "event: notification" with {event, payload, at}. Until the stream is reachable, a
 * resync is emitted every 20 s instead, so screens stay current either way.
 */
export function connectEvents(onEvent: (e: StreamEvent) => void): () => void {
  let source: EventSource | null = null;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let poller: ReturnType<typeof setInterval> | undefined;
  let backoff = 1000;
  let stopped = false;

  const startPolling = () => {
    if (!poller) poller = setInterval(() => onEvent({ kind: 'resync' }), POLL_MS);
  };
  const stopPolling = () => {
    clearInterval(poller);
    poller = undefined;
  };

  const retry = () => {
    if (stopped) return;
    startPolling();
    timer = setTimeout(open, backoff);
    backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
  };

  async function open() {
    if (stopped || typeof EventSource === 'undefined') return startPolling();
    try {
      const { ticket } = await eventsApi.ticket('events');
      if (stopped) return;
      source = new EventSource(eventsApi.eventsUrl(ticket));
      source.addEventListener('resync', () => {
        backoff = 1000;
        stopPolling();
        onEvent({ kind: 'resync' });
      });
      source.addEventListener('notification', (msg) => {
        try {
          onEvent({ kind: 'event', event: JSON.parse((msg as MessageEvent<string>).data) as EventDto });
        } catch {
          // ignore a malformed frame
        }
      });
      source.onerror = () => {
        source?.close();
        source = null;
        retry();
      };
    } catch {
      retry();
    }
  }

  void open();
  return () => {
    stopped = true;
    clearTimeout(timer);
    stopPolling();
    source?.close();
  };
}
