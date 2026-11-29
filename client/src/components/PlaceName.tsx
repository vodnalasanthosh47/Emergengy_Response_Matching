import { formatPoint, type GeoPoint } from '../models/geo';
import { usePlaceName } from '../presentation/usePlaceName';
import { cx } from './cx';

interface Props {
  point: GeoPoint;
  /** One line ("New Hostel, Electronics City") instead of name over detail. */
  inline?: boolean;
  className?: string;
}

/**
 * A stored point shown the way people know it, by name. While the name is looked up, and if
 * none exists, the coordinates are shown instead, so the place is never blank.
 */
export function PlaceName({ point, inline, className }: Props) {
  const place = usePlaceName(point);
  if (!place) {
    return (
      <span className={cx('text-slate-600', className)} title={place === undefined ? 'Finding the address' : undefined}>
        {formatPoint(point)}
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
