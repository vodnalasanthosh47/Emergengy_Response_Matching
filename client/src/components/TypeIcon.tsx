import { Bed, Car, Droplet, Pill, Soup } from 'lucide-react';
import type { RequestType } from '../models/requestType';

/** The icon for a request or resource type (decorative: the type is always also written out). */
export function TypeIcon({ type, className = 'size-5' }: { type: RequestType; className?: string }) {
  const props = { className, 'aria-hidden': true } as const;
  switch (type) {
    case 'WATER':
      return <Droplet {...props} />;
    case 'FOOD':
      return <Soup {...props} />;
    case 'MEDICINE':
      return <Pill {...props} />;
    case 'SHELTER':
      return <Bed {...props} />;
    case 'TRANSPORT':
      return <Car {...props} />;
  }
}
