import type { ResourceDto, ResourceStatusDto } from '../api/dto';
import { pointFrom, type GeoPoint } from './geo';
import { formatQuantity, itemLabel, type RequestType } from './requestType';
import type { Tone } from './tone';

export type ResourceStatus = ResourceStatusDto;

export const RESOURCE_STATUS_LABEL: Record<ResourceStatus, string> = {
  AVAILABLE: 'Available',
  DEPLETED: 'Depleted',
  INACTIVE: 'Inactive',
};

/** One stock item of an organisation: a warehouse, a truck, a shelter. */
export class Resource {
  readonly id: string;
  readonly type: RequestType;
  readonly itemName: string | null;
  readonly mobile: boolean;
  readonly location: GeoPoint;
  readonly total: number;
  readonly available: number;
  readonly reserved: number;
  readonly guests: number; // shelters: bookings checked in and not out yet
  readonly unit: string;
  readonly status: ResourceStatus;

  constructor(dto: ResourceDto) {
    this.id = dto.resource_id;
    this.type = dto.type;
    this.itemName = dto.itemName ?? null;
    this.mobile = dto.is_mobile;
    this.location = pointFrom(dto.location);
    this.total = dto.totalQuantity;
    this.available = dto.quantityAvailable;
    this.reserved = Object.values(dto.reservations ?? {}).reduce((sum, q) => sum + q, 0);
    this.guests = Object.keys(dto.occupants ?? {}).length;
    this.unit = dto.measuringMetric;
    this.status = dto.status;
  }

  get name(): string {
    return `${itemLabel(this.type, this.itemName)} · ${this.mobile ? 'mobile' : 'fixed site'}`;
  }

  /** Nothing depends on it now (no stock promised, no guests in), so it can be removed. */
  get canRemove(): boolean {
    return this.reserved === 0 && this.guests === 0;
  }

  get availableLabel(): string {
    return formatQuantity(this.available, this.unit);
  }

  get reservedLabel(): string {
    return formatQuantity(Math.round(this.reserved * 1000) / 1000, this.unit);
  }

  get statusLabel(): string {
    return RESOURCE_STATUS_LABEL[this.status];
  }

  get tone(): Tone {
    return this.status === 'AVAILABLE' ? 'success' : this.status === 'DEPLETED' ? 'warning' : 'neutral';
  }

  get isActive(): boolean {
    return this.status !== 'INACTIVE';
  }
}
