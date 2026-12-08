/** A point on the map, with the name the person chose for it when known. */
export interface GeoPoint {
  lat: number;
  lng: number;
  place?: string | null;
}

/** A point from the API, keeping its chosen name. */
export function pointFrom(dto: { lat: number; lng: number; place?: string | null }): GeoPoint {
  return { lat: dto.lat, lng: dto.lng, place: dto.place ?? null };
}

const EARTH_RADIUS_KM = 6371;

/** Straight-line distance (haversine), in km. */
export function distanceKm(a: GeoPoint, b: GeoPoint): number {
  const rad = (d: number) => (d * Math.PI) / 180;
  const dLat = rad(b.lat - a.lat);
  const dLng = rad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(h)));
}

export function formatDistance(km: number): string {
  return km < 1 ? `${Math.round(km * 1000)} m` : `${km.toFixed(1)} km`;
}
