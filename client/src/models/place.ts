import type { PhotonFeatureDto } from '../api/dto';
import type { GeoPoint } from './geo';

/** A point with a name people recognise, e.g. "New Hostel" in "Electronics City Phase 1, Bengaluru". */
export interface Place extends GeoPoint {
  /** The main line: a building, street or area. */
  name: string;
  /** Where it is: locality, city, state (may be empty). */
  detail: string;
}

/** A place chosen in a form: the point the backend stores, and the text the person saw. */
export type ChosenPlace = GeoPoint & { label: string };

export function placeFromPhoton(f: PhotonFeatureDto): Place {
  const p = f.properties;
  const [lng, lat] = f.geometry.coordinates;
  const streetLine = [p.housenumber, p.street].filter(Boolean).join(' ');
  const name = p.name ?? (streetLine || p.locality || p.district || p.city || p.county || 'Unnamed place');
  // Each line once: Photon often repeats the city as the locality, or the name as the street.
  const detail: string[] = [];
  for (const part of [streetLine, p.locality, p.district, p.city ?? p.county, p.state]) {
    if (part && part !== name && !detail.includes(part)) detail.push(part);
  }
  return { lat, lng, name, detail: detail.slice(0, 3).join(', ') };
}

/** One line for a text field or a list: "New Hostel, iiitb backgate, Electronics City Phase 1". */
export function placeLabel(p: Place): string {
  return p.detail ? `${p.name}, ${p.detail}` : p.name;
}
