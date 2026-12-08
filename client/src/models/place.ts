import type { GeoapifyResultDto, NominatimPlaceDto } from '../api/dto';
import type { GeoPoint } from './geo';

/** A point with a name people recognise, e.g. "New Hostel" in "Electronics City Phase 1, Bengaluru". */
export interface Place extends GeoPoint {
  /** The main line: a building, street or area. */
  name: string;
  /** Where it is: locality, city, state (may be empty). */
  detail: string;
}

/**
 * A place chosen in a form: the point the backend stores, and the text the person saw. unnamed:
 * no real name was found (the label just says "Spot pinned on the map"), so none is saved.
 */
export type ChosenPlace = GeoPoint & { label: string; unnamed?: boolean };

/** The name to save with a chosen point, if it has a real one. */
export function savedName(p: ChosenPlace): string | undefined {
  return p.unnamed ? undefined : p.label;
}

export function placeFromNominatim(r: NominatimPlaceDto): Place {
  const a = r.address ?? {};
  return named(Number(r.lat), Number(r.lon), r.name || undefined, a.house_number, a.road,
    [a.suburb ?? a.neighbourhood, a.city_district, a.city ?? a.town ?? a.village ?? a.county, a.state]);
}

export function placeFromGeoapify(r: GeoapifyResultDto): Place {
  return named(r.lat, r.lon, r.name, r.housenumber, r.street, [r.suburb, r.district, r.city ?? r.county, r.state], r.address_line1);
}

/** A name, then up to three lines of where it is, each once (geocoders often repeat the city or street). */
function named(lat: number, lng: number, name: string | undefined, housenumber: string | undefined, street: string | undefined,
  areas: (string | undefined)[], fallback?: string): Place {
  const streetLine = [housenumber, street].filter(Boolean).join(' ');
  const title = name ?? (streetLine || areas.find(Boolean) || fallback || 'Unnamed place');
  const detail: string[] = [];
  for (const part of [streetLine, ...areas]) {
    if (part && part !== title && !detail.includes(part)) detail.push(part);
  }
  return { lat, lng, name: title, detail: detail.slice(0, 3).join(', ') };
}

/** One line for a text field or a list: "New Hostel, iiitb backgate, Electronics City Phase 1". */
export function placeLabel(p: Place): string {
  return p.detail ? `${p.name}, ${p.detail}` : p.name;
}
