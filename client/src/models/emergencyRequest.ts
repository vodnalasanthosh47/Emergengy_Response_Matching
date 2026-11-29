import type { ContactDto, RequestDto, RequestStatusDto } from '../api/dto';
import type { GeoPoint } from './geo';
import { formatQuantity, REQUEST_TYPES, type FulfilmentMode, type RequestType } from './requestType';
import type { Tone } from './tone';

export type RequestStatus = RequestStatusDto;

/** A step on the progress line shown to the person who asked. */
export interface ProgressStep {
  label: string;
  state: 'done' | 'current' | 'todo';
}

/**
 * An emergency request as the person who made it sees it: what it is, where it stands, and what
 * they can do about it. The rules mirror the Request Service's state machine (SCHEMA.md).
 */
export class EmergencyRequest {
  readonly id: string;
  readonly type: RequestType;
  readonly mode: FulfilmentMode;
  readonly quantity: number;
  readonly unit: string;
  readonly location: GeoPoint;
  readonly destination: GeoPoint | null;
  readonly status: RequestStatus;
  readonly createdAt: Date;
  readonly volunteer: ContactDto | null;
  readonly deliveryOtp: string | null;
  readonly pickupsDone: number;
  readonly pickupsTotal: number;
  readonly overdue: boolean;

  constructor(dto: RequestDto) {
    this.id = dto.request_id;
    this.type = dto.type;
    this.mode = dto.mode ?? REQUEST_TYPES[dto.type].mode;
    this.quantity = dto.quantityRequired;
    this.unit = dto.measuringMetric;
    this.location = { lat: dto.location.lat, lng: dto.location.lng };
    this.destination = dto.destination ? { lat: dto.destination.lat, lng: dto.destination.lng } : null;
    this.status = dto.status;
    this.createdAt = new Date(dto.timeOfRequest ?? dto.updatedAt);
    this.volunteer = dto.volunteer ?? null;
    this.deliveryOtp = dto.delivery_otp ?? null;
    this.pickupsTotal = dto.allocations?.length ?? 0;
    this.pickupsDone = dto.allocations?.filter((a) => a.pickedUpAt).length ?? 0;
    this.overdue = Boolean(dto.overdue);
  }

  get title(): string {
    return `${REQUEST_TYPES[this.type].label} · ${formatQuantity(this.quantity, this.unit)}`;
  }

  get isSearching(): boolean {
    return ['PENDING', 'MATCHING', 'REQUEUING'].includes(this.status);
  }

  get isFinished(): boolean {
    return ['COMPLETED', 'CANCELLED', 'UNFULFILLED'].includes(this.status);
  }

  get statusLabel(): string {
    switch (this.status) {
      case 'PENDING':
      case 'MATCHING':
        return 'Searching';
      case 'REQUEUING':
        return 'Searching again';
      case 'MATCHED':
        return this.mode === 'DIRECT' ? 'Bed booked' : 'Volunteer found';
      case 'ACCEPTED':
        return this.pickupsDone > 0 ? 'Collecting' : 'Accepted';
      case 'IN_TRANSIT':
        return 'On the way';
      case 'COMPLETED':
        return this.mode === 'DIRECT' ? 'Checked in' : this.mode === 'SERVICE' ? 'Completed' : 'Delivered';
      case 'UNFULFILLED':
        return 'No match';
      case 'CANCELLED':
        return 'Cancelled';
    }
  }

  get tone(): Tone {
    if (this.status === 'COMPLETED') return 'success';
    if (this.status === 'CANCELLED' || this.status === 'UNFULFILLED') return 'neutral';
    if (this.isSearching) return 'warning';
    return 'info';
  }

  /** Cancelling is refused once anything has been picked up (FR17). */
  get canCancel(): boolean {
    if (['PENDING', 'MATCHING', 'MATCHED', 'UNFULFILLED', 'REQUEUING'].includes(this.status)) return true;
    return this.status === 'ACCEPTED' && this.pickupsDone === 0;
  }

  get canRetry(): boolean {
    return this.status === 'UNFULFILLED';
  }

  /** Whether the person should have their code ready: someone is coming, or a bed is waiting. */
  get showsDeliveryCode(): boolean {
    return this.deliveryOtp !== null && ['MATCHED', 'ACCEPTED', 'IN_TRANSIT'].includes(this.status);
  }

  get codeHint(): string {
    if (this.mode === 'DIRECT') return 'Show this code when you arrive at the shelter';
    if (this.mode === 'SERVICE') return 'Give this code to your driver at the end of the trip';
    return 'Give this code to the volunteer at drop-off';
  }

  /** Matched → accepted → on the way → done; shelters skip the middle steps. */
  get progress(): ProgressStep[] {
    const labels = this.mode === 'DIRECT'
      ? ['Searching', 'Bed booked', 'Checked in']
      : ['Searching', 'Matched', 'Accepted', this.mode === 'SERVICE' ? 'Driving' : 'On the way', 'Done'];
    const reached = this.progressIndex();
    return labels.map((label, i) => ({
      label,
      state: i < reached || (i === reached && this.status === 'COMPLETED') ? 'done' : i === reached ? 'current' : 'todo',
    }));
  }

  private progressIndex(): number {
    if (this.mode === 'DIRECT') {
      return this.status === 'COMPLETED' ? 2 : this.status === 'MATCHED' ? 1 : 0;
    }
    switch (this.status) {
      case 'MATCHED':
        return 1;
      case 'ACCEPTED':
        return 2;
      case 'IN_TRANSIT':
        return 3;
      case 'COMPLETED':
        return 4;
      default:
        return 0;
    }
  }
}
