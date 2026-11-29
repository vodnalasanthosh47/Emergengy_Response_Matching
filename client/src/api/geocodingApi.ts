import type { PhotonFeatureDto } from './dto';

/**
 * Photon, an OpenStreetMap geocoder built for search-as-you-type (OpenStreetMap's own Nominatim
 * forbids that use). Free, no key; the public server asks for fair use, which a debounced search
 * and cached reverse lookups keep to. Point VITE_GEOCODER_URL at a self-hosted Photon to change it.
 */
const BASE = (import.meta.env.VITE_GEOCODER_URL as string | undefined) ?? 'https://photon.komoot.io';

interface PhotonResponse {
  features: PhotonFeatureDto[];
}

async function get(url: string, signal?: AbortSignal): Promise<PhotonFeatureDto[]> {
  const res = await fetch(url, { signal });
  if (!res.ok) throw new Error(`geocoder answered ${res.status}`);
  return ((await res.json()) as PhotonResponse).features ?? [];
}

export const geocodingApi = {
  /** Places matching {@code query}, nearest to {@code near} first when given. */
  search: (query: string, near?: { lat: number; lng: number }, signal?: AbortSignal) => {
    const params = new URLSearchParams({ q: query, limit: '6', lang: 'en' });
    if (near) {
      params.set('lat', String(near.lat));
      params.set('lon', String(near.lng));
    }
    return get(`${BASE}/api/?${params}`, signal);
  },

  /** The place at a point, or null if the geocoder knows nothing there. */
  reverse: async (lat: number, lng: number, signal?: AbortSignal): Promise<PhotonFeatureDto | null> => {
    const params = new URLSearchParams({ lat: String(lat), lon: String(lng), lang: 'en' });
    return (await get(`${BASE}/reverse?${params}`, signal))[0] ?? null;
  },
};
