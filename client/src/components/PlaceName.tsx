import type { GeoPoint } from '../models/geo';
import { usePlaceName } from '../presentation/usePlaceName';
import { cx } from './cx';

interface Props {
  point: GeoPoint;
  /** One line ("New Hostel, Electronics City") instead of name over detail. */
  inline?: boolean;
  className?: string;
}

/**
 * A stored point shown the way people know it, by name: the name chosen when it was saved, or
 * else one looked up from the map. Never raw coordinates.
 */
export function PlaceName({ point, inline, className }: Props) {
  const looked = usePlaceName(point.place ? null : point);
  const place = point.place ? split(point.place) : looked;
  if (!place) {
    return (
      <span className={cx('text-slate-600', className)}>
        {place === undefined ? 'Finding the address…' : 'Location shown on the map'}
      </span>
    );
  }
  if (inline || !place.detail) {
    return <span className={className}>{place.detail ? `${place.name}, ${place.detail}` : place.name}</span>;
  }
  return (
    <span className={cx('block', className)}>
      <span className="block text-slate-900">{place.name}</span>
      <span className="block text-sm text-slate-600">{place.detail}</span>
    </span>
  );
}

/** "Malleshwaram, Bengaluru, Karnataka" → name "Malleshwaram", detail "Bengaluru, Karnataka". */
function split(label: string): { name: string; detail: string } {
  const i = label.indexOf(', ');
  return i < 0 ? { name: label, detail: '' } : { name: label.slice(0, i), detail: label.slice(i + 2) };
}
