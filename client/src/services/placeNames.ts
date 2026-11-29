import { geocodingApi } from '../api/geocodingApi';
import type { GeoPoint } from '../models/geo';
import { placeFromPhoton, type Place } from '../models/place';

const STORAGE_KEY = 'relieflink.places';

/**
 * Names for points (reverse geocoding), looked up once each: kept in memory and in
 * sessionStorage, and shared between screens asking for the same point at the same time.
 * Points are rounded to about 10 m, close enough to name the same place.
 */
const known = new Map<string, Place | null>(load());
const pending = new Map<string, Promise<Place | null>>();

export function placeNameFor(point: GeoPoint): Promise<Place | null> {
  const key = keyOf(point);
  if (known.has(key)) return Promise.resolve(known.get(key)!);
  let lookup = pending.get(key);
  if (!lookup) {
    lookup = geocodingApi
      .reverse(point.lat, point.lng)
      .then((f) => {
        const place = f ? { ...placeFromPhoton(f), lat: point.lat, lng: point.lng } : null;
        remember(key, place);
        return place;
      })
      .catch(() => null) // offline or geocoder down: callers show coordinates instead
      .finally(() => pending.delete(key));
    pending.set(key, lookup);
  }
  return lookup;
}

/** A name already known for this point (no lookup), e.g. to fill a field without waiting. */
export function knownPlaceName(point: GeoPoint): Place | null | undefined {
  return known.get(keyOf(point));
}

/** Records a name the person just chose, so showing it later needs no lookup. */
export function rememberPlace(place: Place): void {
  remember(keyOf(place), place);
}

function keyOf(p: GeoPoint): string {
  return `${p.lat.toFixed(4)},${p.lng.toFixed(4)}`;
}

function remember(key: string, place: Place | null): void {
  known.set(key, place);
  try {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify([...known].slice(-300)));
  } catch {
    // storage full or blocked: the in-memory copy still works
  }
}

function load(): [string, Place | null][] {
  try {
    return JSON.parse(sessionStorage.getItem(STORAGE_KEY) ?? '[]') as [string, Place | null][];
  } catch {
    return [];
  }
}
