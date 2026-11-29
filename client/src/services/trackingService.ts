import { eventsApi } from '../api/eventsApi';
import type { GeoPoint } from '../models/geo';

export interface LivePosition extends GeoPoint {
  at: Date;
}

/**
 * The volunteer's live position for one request (N6). Positions are never stored, so if the
 * stream is unavailable the map simply shows the fixed points. Returns a function that stops it.
 */
export function followRequest(requestId: string, onPosition: (p: LivePosition) => void): () => void {
  let source: EventSource | null = null;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let stopped = false;
  let backoff = 2000;

  async function open() {
    if (stopped || typeof EventSource === 'undefined') return;
    try {
      const { ticket } = await eventsApi.ticket(`tracking:${requestId}`);
      if (stopped) return;
      source = new EventSource(eventsApi.trackingUrl(requestId, ticket));
      source.onmessage = (msg) => {
        try {
          const f = JSON.parse(msg.data) as { lat: number; lng: number; at: string };
          backoff = 2000;
          onPosition({ lat: f.lat, lng: f.lng, at: new Date(f.at) });
        } catch {
          // ignore a malformed frame
        }
      };
      source.onerror = () => {
        source?.close();
        reconnect();
      };
    } catch {
      reconnect();
    }
  }

  function reconnect() {
    if (stopped) return;
    timer = setTimeout(open, backoff);
    backoff = Math.min(backoff * 2, 60_000);
  }

  void open();
  return () => {
    stopped = true;
    clearTimeout(timer);
    source?.close();
  };
}
