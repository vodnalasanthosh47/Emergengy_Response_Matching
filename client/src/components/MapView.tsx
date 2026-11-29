import { useEffect } from 'react';
import { MapContainer, Marker, TileLayer, Tooltip, useMap, useMapEvents } from 'react-leaflet';
import L from 'leaflet';
import type { GeoPoint } from '../models/geo';
import { cx } from './cx';

export type MarkerKind = 'home' | 'pickup' | 'volunteer' | 'destination' | 'resource' | 'picked';

export interface MapMarker {
  id: string;
  position: GeoPoint;
  label: string;
  kind: MarkerKind;
}

const COLOURS: Record<MarkerKind, string> = {
  home: '#0f172a',
  pickup: '#d97706',
  volunteer: '#2563eb',
  destination: '#16a34a',
  resource: '#7c3aed',
  picked: '#dc2626',
};

/** Plain coloured dots: no image files, so nothing breaks when bundled. */
function icon(kind: MarkerKind): L.DivIcon {
  return L.divIcon({
    className: '',
    iconSize: [22, 22],
    iconAnchor: [11, 11],
    html: `<span style="display:block;width:22px;height:22px;border-radius:9999px;background:${COLOURS[kind]};border:3px solid #fff;box-shadow:0 0 0 1px rgba(15,23,42,.35)"></span>`,
  });
}

interface Props {
  markers: MapMarker[];
  /** What the map shows, for screen readers. The same facts are always also given as text nearby. */
  label: string;
  /** Click-to-place mode: the map reports where it was clicked. */
  onPick?: (p: GeoPoint) => void;
  className?: string;
}

/** OpenStreetMap with markers; fits itself around them. */
export function MapView({ markers, label, onPick, className }: Props) {
  const centre = markers[0]?.position ?? { lat: 12.9716, lng: 77.5946 };
  return (
    <div role="region" aria-label={label} className={cx('overflow-hidden rounded-xl border border-slate-200', className ?? 'h-56')}>
      <MapContainer center={[centre.lat, centre.lng]} zoom={13} className="h-full w-full" scrollWheelZoom={false}>
        <TileLayer
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
          url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        />
        {markers.map((m) => (
          <Marker key={m.id} position={[m.position.lat, m.position.lng]} icon={icon(m.kind)} title={m.label} alt={m.label}>
            <Tooltip>{m.label}</Tooltip>
          </Marker>
        ))}
        <FitToMarkers markers={markers} />
        {onPick && <PickOnClick onPick={onPick} />}
      </MapContainer>
    </div>
  );
}

function FitToMarkers({ markers }: { markers: MapMarker[] }) {
  const map = useMap();
  // Re-fit only when the positions change, not on every render.
  const key = markers.map((m) => `${m.position.lat},${m.position.lng}`).join('|');
  useEffect(() => {
    if (markers.length === 1) map.setView([markers[0]!.position.lat, markers[0]!.position.lng], Math.max(map.getZoom(), 13));
    if (markers.length > 1) map.fitBounds(L.latLngBounds(markers.map((m) => [m.position.lat, m.position.lng])), { padding: [30, 30] });
  }, [key]);
  return null;
}

function PickOnClick({ onPick }: { onPick: (p: GeoPoint) => void }) {
  useMapEvents({ click: (e) => onPick({ lat: e.latlng.lat, lng: e.latlng.lng }) });
  return null;
}
