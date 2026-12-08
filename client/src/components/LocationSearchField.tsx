import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { House, LoaderCircle, LocateFixed, MapPin, X } from 'lucide-react';
import type { GeoPoint } from '../models/geo';
import { placeLabel, type ChosenPlace, type Place } from '../models/place';
import { usePlaceSearch } from '../presentation/usePlaceSearch';
import { currentPosition } from '../services/geolocationService';
import { placeNameFor, rememberPlace } from '../services/placeNames';
import { cx } from './cx';
import { MapView } from './MapView';

interface Props {
  label: string;
  value: ChosenPlace | null;
  onChange: (place: ChosenPlace | null) => void;
  error?: string | null;
  /** Suggestions near here come first (e.g. the person's own location). */
  near?: GeoPoint | null;
  /** Offer "Current location" (not for a destination). */
  allowCurrentLocation?: boolean;
  /** The account's saved address: offered as "Use my address". */
  myAddress?: GeoPoint | null;
  placeholder?: string;
}

/**
 * A place, chosen the way cab apps do it: type and pick a suggestion, or tap "Current location",
 * or drop a pin on the map. The field always shows the place's name; only the point is stored.
 * Keyboard: arrows move through suggestions, Enter picks one, Escape closes the list.
 */
export function LocationSearchField({ label, value, onChange, error, near, allowCurrentLocation = true, myAddress, placeholder }: Props) {
  const id = useId();
  const listId = `${id}-list`;
  const [text, setText] = useState(value?.label ?? '');
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const [locating, setLocating] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [showMap, setShowMap] = useState(false);
  const chosen = useRef<string | null>(value?.label ?? null);

  // The form can set or clear the value itself (e.g. after a reset).
  useEffect(() => {
    if (value && value.label !== chosen.current) {
      chosen.current = value.label;
      setText(value.label);
    } else if (!value && chosen.current !== null && text === chosen.current) {
      chosen.current = null;
      setText('');
    }
  }, [value]); // only when the form changes the value, not on every keystroke

  const searching = open && text !== chosen.current;
  const search = usePlaceSearch(text, near ?? value ?? null, searching);

  const choose = (place: Place, known = true) => {
    const shown = placeLabel(place);
    if (known) rememberPlace(place);
    chosen.current = shown;
    setText(shown);
    setOpen(false);
    setActive(-1);
    setProblem(null);
    onChange({ lat: place.lat, lng: place.lng, label: shown, ...(!known && { unnamed: true }) });
  };

  /** A point from the GPS or the map: named by reverse lookup, or by a plain description of it. */
  const chooseAt = async (point: GeoPoint, fallback: string) => {
    const place = await placeNameFor(point);
    if (place) choose({ ...place, lat: point.lat, lng: point.lng });
    else choose({ lat: point.lat, lng: point.lng, name: fallback, detail: '' }, false);
  };

  const chooseCurrentLocation = async () => {
    setLocating(true);
    setProblem(null);
    try {
      const here = await currentPosition();
      await chooseAt(here, 'My current location');
    } catch (e) {
      setProblem((e as Error).message);
    } finally {
      setLocating(false);
    }
  };

  const edit = (next: string) => {
    setText(next);
    setOpen(true);
    setActive(-1);
    if (value) onChange(null); // typed over the chosen place: nothing is chosen until they pick again
  };

  const onKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    const n = search.results.length;
    if (e.key === 'ArrowDown' && n) {
      e.preventDefault();
      setOpen(true);
      setActive((a) => (a + 1) % n);
    } else if (e.key === 'ArrowUp' && n) {
      e.preventDefault();
      setActive((a) => (a <= 0 ? n - 1 : a - 1));
    } else if (e.key === 'Enter' && open && n) {
      e.preventDefault(); // pick the suggestion instead of submitting the form
      choose(search.results[Math.max(active, 0)]!);
    } else if (e.key === 'Escape') {
      setOpen(false);
    }
  };

  const listOpen = searching && (search.results.length > 0 || search.searching || (!search.tooShort && !search.searching));
  const status = !searching ? null
    : search.tooShort ? null
    : search.searching ? 'Searching…'
    : search.failed ? "Search isn't available right now. Use your current location or the map."
    : search.results.length === 0 ? 'No places found. Try another name, or use the map.'
    : null;

  return (
    <div>
      <label htmlFor={id} className="mb-1 block text-sm font-medium text-slate-800">{label}</label>
      <div className="flex gap-2">
        <div className="relative flex-1">
          <MapPin aria-hidden className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-500" />
          <input
            id={id}
            role="combobox"
            aria-expanded={listOpen}
            aria-controls={listId}
            aria-autocomplete="list"
            aria-activedescendant={active >= 0 ? `${listId}-${active}` : undefined}
            aria-invalid={error && !value ? true : undefined}
            aria-describedby={error && !value ? `${id}-error` : undefined}
            autoComplete="off"
            value={text}
            placeholder={placeholder ?? 'Search for an area, street or landmark'}
            onChange={(e) => edit(e.target.value)}
            onFocus={() => text !== chosen.current && setOpen(true)}
            onBlur={() => setOpen(false)}
            onKeyDown={onKeyDown}
            className={cx(
              'block min-h-11 w-full rounded-lg border bg-white pl-9 pr-9 text-base text-slate-900 placeholder:text-slate-400 sm:text-sm',
              error && !value ? 'border-red-500' : 'border-slate-300',
            )}
          />
          {text && (
            <button type="button" aria-label="Clear" onClick={() => edit('')}
              className="absolute right-1 top-1/2 inline-flex size-9 -translate-y-1/2 items-center justify-center rounded-md text-slate-500 hover:text-slate-800">
              <X aria-hidden className="size-4" />
            </button>
          )}
          {listOpen && (
            <ul id={listId} role="listbox" aria-label={`Suggestions for ${label}`}
              className="absolute inset-x-0 top-full z-30 mt-1 max-h-72 overflow-y-auto rounded-lg border border-slate-200 bg-white py-1 shadow-lg">
              {search.results.map((p, i) => (
                <li key={`${p.lat},${p.lng},${i}`} id={`${listId}-${i}`} role="option" aria-selected={i === active}
                  onMouseDown={(e) => e.preventDefault()} // keep focus in the input so the click lands
                  onClick={() => choose(p)}
                  className={cx('flex cursor-pointer gap-3 px-3 py-2', i === active ? 'bg-brand-50' : 'hover:bg-slate-50')}>
                  <MapPin aria-hidden className="mt-0.5 size-4 shrink-0 text-slate-400" />
                  <span className="min-w-0">
                    <span className="block truncate text-sm font-medium text-slate-900">{p.name}</span>
                    {p.detail && <span className="block truncate text-xs text-slate-600">{p.detail}</span>}
                  </span>
                </li>
              ))}
              {status && <li className="px-3 py-2 text-sm text-slate-600">{status}</li>}
            </ul>
          )}
        </div>
        {allowCurrentLocation && (
          <button type="button" onClick={() => void chooseCurrentLocation()} disabled={locating}
            className="inline-flex min-h-11 shrink-0 items-center gap-2 rounded-lg px-3 text-sm font-medium text-slate-900 ring-1 ring-inset ring-slate-300 hover:bg-slate-50 disabled:opacity-60">
            {locating ? <LoaderCircle aria-hidden className="size-4 animate-spin" /> : <LocateFixed aria-hidden className="size-4" />}
            <span className="hidden sm:inline">Current location</span>
            <span className="sm:hidden">Current</span>
          </button>
        )}
      </div>
      <p aria-live="polite" className="sr-only">{status ?? ''}</p>
      {problem && <p className="mt-1 text-xs font-medium text-amber-800">{problem}</p>}
      {error && !value && <p id={`${id}-error`} className="mt-1 text-xs font-medium text-red-700">{error}</p>}
      <div className="mt-1 flex flex-wrap items-center gap-x-4">
        {myAddress && (
          <button type="button" onClick={() => (myAddress.place ? choose({ lat: myAddress.lat, lng: myAddress.lng, name: myAddress.place, detail: '' }) : void chooseAt(myAddress, 'My address'))}
            className="inline-flex min-h-9 items-center gap-1 text-sm font-medium text-brand-700 underline-offset-2 hover:underline">
            <House aria-hidden className="size-4" /> Use my address
          </button>
        )}
        <button type="button" onClick={() => setShowMap((s) => !s)} aria-expanded={showMap}
          className="min-h-9 text-sm text-brand-700 underline-offset-2 hover:underline">
          {showMap ? 'Hide map' : 'Or drop a pin on the map'}
        </button>
      </div>
      {showMap && (
        <MapView
          label={`Map for choosing: ${label}`}
          markers={value ? [{ id: 'picked', position: value, label: value.label, kind: 'picked' }] : []}
          onPick={(p) => void chooseAt(p, 'Spot pinned on the map')}
          className="mt-1 h-56 sm:h-64"
        />
      )}
    </div>
  );
}
