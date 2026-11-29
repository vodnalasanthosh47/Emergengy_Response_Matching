import type { ResourceDto, ResourceStatusDto } from '../api/dto';
import type { GeoPoint } from './geo';
import { formatQuantity, REQUEST_TYPES, type RequestType } from './requestType';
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
  readonly mobile: boolean;
  readonly location: GeoPoint;
  readonly total: number;
  readonly available: number;
  readonly reserved: number;
  readonly unit: string;
  readonly status: ResourceStatus;

  constructor(dto: ResourceDto) {
    this.id = dto.resource_id;
    this.type = dto.type;
    this.mobile = dto.is_mobile;
    this.location = { lat: dto.location.lat, lng: dto.location.lng };
    this.total = dto.totalQuantity;
    this.available = dto.quantityAvailable;
    this.reserved = Object.values(dto.reservations ?? {}).reduce((sum, q) => sum + q, 0);
    this.unit = dto.measuringMetric;
    this.status = dto.status;
  }

  get name(): string {
    return `${REQUEST_TYPES[this.type].label} · ${this.mobile ? 'mobile' : 'fixed site'}`;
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
