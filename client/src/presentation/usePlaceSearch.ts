import { useEffect, useState } from 'react';
import { geocodingApi } from '../api/geocodingApi';
import type { GeoPoint } from '../models/geo';
import { placeFromPhoton, type Place } from '../models/place';

const MIN_CHARS = 3;
const DEBOUNCE_MS = 350;

/**
 * Suggestions while the person types: searched once they pause (not on every key), only from
 * 3 characters, nearest to {@code near} first. An older search still in flight is cancelled.
 */
export function usePlaceSearch(query: string, near: GeoPoint | null, enabled: boolean) {
  const [results, setResults] = useState<Place[]>([]);
  const [searching, setSearching] = useState(false);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const q = query.trim();
    if (!enabled || q.length < MIN_CHARS) {
      setResults([]);
      setSearching(false);
      return;
    }
    const abort = new AbortController();
    const timer = setTimeout(async () => {
      setSearching(true);
      setFailed(false);
      try {
        const found = await geocodingApi.search(q, near ?? undefined, abort.signal);
        setResults(found.map(placeFromPhoton));
      } catch (e) {
        if ((e as Error).name !== 'AbortError') {
          setResults([]);
          setFailed(true);
        }
      } finally {
        if (!abort.signal.aborted) setSearching(false);
      }
    }, DEBOUNCE_MS);
    return () => {
      clearTimeout(timer);
      abort.abort();
    };
  }, [query, near?.lat, near?.lng, enabled]); // the point by value, so a new object with the same place does not search again

  return { results, searching, failed, tooShort: query.trim().length < MIN_CHARS };
}
