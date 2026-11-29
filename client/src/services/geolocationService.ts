import type { GeoPoint } from '../models/geo';

/** The browser's position, with messages a person can act on when it is not available. */
export function currentPosition(timeoutMs = 10_000): Promise<GeoPoint> {
  return new Promise((resolve, reject) => {
    if (!('geolocation' in navigator)) {
      reject(new Error("Your browser can't share a location. Pick the place on the map instead."));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => resolve({ lat: pos.coords.latitude, lng: pos.coords.longitude }),
      (err) => reject(new Error(messageFor(err))),
      { enableHighAccuracy: true, timeout: timeoutMs, maximumAge: 60_000 },
    );
  });
}

function messageFor(err: GeolocationPositionError): string {
  if (err.code === err.PERMISSION_DENIED) return 'Location access is off. Allow it in your browser, or pick the place on the map.';
  if (err.code === err.TIMEOUT) return 'Finding your location took too long. Try again, or pick the place on the map.';
  return "Your location isn't available right now. Pick the place on the map instead.";
}

/** Keeps reporting the position while active; returns a function that stops it. */
export function watchPosition(onPosition: (p: GeoPoint) => void): () => void {
  if (!('geolocation' in navigator)) return () => {};
  const id = navigator.geolocation.watchPosition(
    (pos) => onPosition({ lat: pos.coords.latitude, lng: pos.coords.longitude }),
    () => {},
    { enableHighAccuracy: true, maximumAge: 30_000 },
  );
  return () => navigator.geolocation.clearWatch(id);
}
