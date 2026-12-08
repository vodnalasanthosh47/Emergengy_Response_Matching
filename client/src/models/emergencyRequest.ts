import type { ContactDto, RequestDto, RequestStatusDto } from '../api/dto';
import { pointFrom, type GeoPoint } from './geo';
import { formatQuantity, itemLabel, REQUEST_TYPES, type FulfilmentMode, type RequestType } from './requestType';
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
  readonly itemName: string | null;
  readonly mode: FulfilmentMode;
  readonly quantity: number;
  readonly unit: string;
  readonly location: GeoPoint;
  readonly destination: GeoPoint | null;
  readonly status: RequestStatus;
  readonly createdAt: Date;
  readonly volunteer: ContactDto | null;
  readonly deliveryOtp: string | null;
  readonly pickupOtp: string | null; // rides only: the passenger gives it to the driver at pickup
  readonly pickupsDone: number;
  readonly pickupsTotal: number;
  readonly overdue: boolean;
  readonly checkedOutAt: Date | null;
  readonly needsRide: boolean;
  readonly rideRequestId: string | null;
  readonly bookingRequestId: string | null;
  /** Shelter bookings, once a bed is held: where. */
  readonly shelter: GeoPoint | null;

  constructor(dto: RequestDto) {
    this.id = dto.request_id;
    this.type = dto.type;
    this.itemName = dto.itemName ?? null;
    this.mode = dto.mode ?? REQUEST_TYPES[dto.type].mode;
    this.quantity = dto.quantityRequired;
    this.unit = dto.measuringMetric;
    this.location = pointFrom(dto.location);
    this.destination = dto.destination ? pointFrom(dto.destination) : null;
    this.status = dto.status;
    this.createdAt = new Date(dto.timeOfRequest ?? dto.updatedAt);
    this.volunteer = dto.volunteer ?? null;
    this.deliveryOtp = dto.delivery_otp ?? null;
    this.pickupOtp = dto.pickup_otp ?? null;
    this.pickupsTotal = dto.allocations?.length ?? 0;
    this.pickupsDone = dto.allocations?.filter((a) => a.pickedUpAt).length ?? 0;
    this.overdue = Boolean(dto.overdue);
    this.checkedOutAt = dto.checkedOutAt ? new Date(dto.checkedOutAt) : null;
    this.needsRide = Boolean(dto.needsRide);
    this.rideRequestId = dto.ride_request_id ?? null;
    this.bookingRequestId = dto.booking_request_id ?? null;
    this.shelter = dto.shelter?.location ? pointFrom(dto.shelter.location) : null;
  }

  get title(): string {
    return `${itemLabel(this.type, this.itemName)} · ${formatQuantity(this.quantity, this.unit)}`;
  }

  get isSearching(): boolean {
    return ['PENDING', 'MATCHING', 'REQUEUING'].includes(this.status);
  }

  /** Over for good. A shelter stay is not over while the guest is still checked in. */
  get isFinished(): boolean {
    if (this.canCheckOut) return false;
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
        if (this.mode === 'DIRECT') return this.checkedOutAt ? 'Checked out' : 'Checked in';
        return this.mode === 'SERVICE' ? 'Completed' : 'Delivered';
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

  /** A shelter guest who has checked in and not left yet can give the beds back. */
  get canCheckOut(): boolean {
    return this.mode === 'DIRECT' && this.status === 'COMPLETED' && this.checkedOutAt === null;
  }

  get canRetry(): boolean {
    return this.status === 'UNFULFILLED';
  }

  /**
   * The one code the person should have ready now, and what it is for: while someone is coming
   * or a bed is waiting. A ride has two: the pickup code when the driver arrives, then the
   * delivery code at the destination.
   */
  get codeToShow(): { code: string; hint: string } | null {
    if (!['MATCHED', 'ACCEPTED', 'IN_TRANSIT'].includes(this.status)) return null;
    if (this.mode === 'SERVICE' && this.status !== 'IN_TRANSIT') {
      return this.pickupOtp ? { code: this.pickupOtp, hint: 'Give this code to your driver when they pick you up' } : null;
    }
    if (!this.deliveryOtp) return null;
    const hint = this.mode === 'DIRECT' ? 'Show this code when you arrive at the shelter'
      : this.mode === 'SERVICE' ? 'Give this code to your driver when you arrive'
      : 'Give this code to the volunteer at drop-off';
    return { code: this.deliveryOtp, hint };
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
