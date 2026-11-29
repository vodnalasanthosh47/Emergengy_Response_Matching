import { useEffect, useState } from 'react';
import type { GeoPoint } from '../models/geo';
import type { Place } from '../models/place';
import { knownPlaceName, placeNameFor } from '../services/placeNames';

/** The name of a point: undefined while it is looked up, null if none could be found. */
export function usePlaceName(point: GeoPoint | null): Place | null | undefined {
  const [place, setPlace] = useState<Place | null | undefined>(() => (point ? knownPlaceName(point) : null));

  useEffect(() => {
    if (!point) {
      setPlace(null);
      return;
    }
    let current = true;
    const known = knownPlaceName(point);
    if (known !== undefined) {
      setPlace(known);
      return;
    }
    setPlace(undefined);
    void placeNameFor(point).then((p) => {
      if (current) setPlace(p);
    });
    return () => {
      current = false;
    };
  }, [point?.lat, point?.lng]); // by value: callers often pass a new object for the same point

  return place;
}
