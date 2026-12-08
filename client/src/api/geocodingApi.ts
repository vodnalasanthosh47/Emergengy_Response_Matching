import type { GeoapifyResultDto, NominatimPlaceDto } from './dto';
import { placeFromGeoapify, placeFromNominatim, type Place } from '../models/place';

/**
 * Address search and naming points, from one of two OpenStreetMap geocoders:
 *  - Geoapify (fast autocomplete, good coverage of India) when VITE_GEOAPIFY_KEY is set. Its free
 *    plan allows 3,000 lookups a day; restrict the key to the app's own address in its dashboard.
 *  - Nominatim, OpenStreetMap's own service, otherwise: free and keyless, but limited to one
 *    lookup a second, which this module enforces (search already waits for a pause in typing).
 * Callers only ever see Place, so the provider can change without touching them.
 */
const GEOAPIFY_KEY = import.meta.env.VITE_GEOAPIFY_KEY as string | undefined;
const GEOAPIFY = 'https://api.geoapify.com/v1/geocode';
const NOMINATIM = (import.meta.env.VITE_NOMINATIM_URL as string | undefined) ?? 'https://nominatim.openstreetmap.org';

/** A stalled geocoder reports failure after this instead of spinning. */
const TIMEOUT_MS = 6000;
/** Nominatim's usage policy: at most one request a second. */
const NOMINATIM_GAP_MS = 1100;
let nominatimNext = 0;

async function getJson<T>(url: string, signal?: AbortSignal): Promise<T> {
  const timeout = AbortSignal.timeout(TIMEOUT_MS);
  const res = await fetch(url, { signal: signal ? AbortSignal.any([signal, timeout]) : timeout });
  if (!res.ok) throw new Error(`geocoder answered ${res.status}`);
  return (await res.json()) as T;
}

/** Waits for this caller's turn under the one-a-second limit; a cancelled search gives up its wait. */
function nominatimTurn(signal?: AbortSignal): Promise<void> {
  const now = Date.now();
  const at = Math.max(now, nominatimNext);
  nominatimNext = at + NOMINATIM_GAP_MS;
  if (at === now) return Promise.resolve();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(resolve, at - now);
    signal?.addEventListener('abort', () => {
      clearTimeout(timer);
      reject(signal.reason);
    }, { once: true });
  });
}

const geoapify = (path: string, params: URLSearchParams, signal?: AbortSignal) => {
  params.set('format', 'json');
  params.set('lang', 'en');
  params.set('apiKey', GEOAPIFY_KEY!);
  return getJson<{ results?: GeoapifyResultDto[] }>(`${GEOAPIFY}/${path}?${params}`, signal)
    .then((r) => (r.results ?? []).map(placeFromGeoapify));
};

const nominatim = async (path: string, params: URLSearchParams, signal?: AbortSignal) => {
  params.set('format', 'jsonv2');
  params.set('addressdetails', '1');
  params.set('accept-language', 'en');
  await nominatimTurn(signal);
  const found = await getJson<NominatimPlaceDto[] | NominatimPlaceDto>(`${NOMINATIM}/${path}?${params}`, signal);
  const list = Array.isArray(found) ? found : 'lat' in found ? [found] : []; // reverse answers one object (or an error)
  return list.map(placeFromNominatim);
};

export const geocodingApi = {
  /** Places matching {@code query}, nearest to {@code near} first when given. */
  search: (query: string, near?: { lat: number; lng: number }, signal?: AbortSignal): Promise<Place[]> => {
    if (GEOAPIFY_KEY) {
      const params = new URLSearchParams({ text: query, limit: '6' });
      if (near) params.set('bias', `proximity:${near.lng},${near.lat}`);
      return geoapify('autocomplete', params, signal);
    }
    const params = new URLSearchParams({ q: query, limit: '6' });
    if (near) {
      // prefer (not limit to) about 50 km around the person
      params.set('viewbox', [near.lng - 0.5, near.lat + 0.5, near.lng + 0.5, near.lat - 0.5].join(','));
    }
    return nominatim('search', params, signal);
  },

  /** The place at a point, or null if the geocoder knows nothing there. */
  reverse: async (lat: number, lng: number, signal?: AbortSignal): Promise<Place | null> => {
    const params = new URLSearchParams({ lat: String(lat), lon: String(lng) });
    const found = GEOAPIFY_KEY
      ? await geoapify('reverse', params, signal)
      : await nominatim('reverse', (params.set('zoom', '18'), params), signal);
    return found[0] ?? null;
  },
};
