import type { ContactDto, RequestDto } from '../api/dto';
import { pointFrom, type GeoPoint } from './geo';
import { formatQuantity, itemLabel, REQUEST_TYPES, type FulfilmentMode, type RequestType } from './requestType';
import type { RequestStatus } from './emergencyRequest';
import type { Tone } from './tone';

/** How long a volunteer has to answer an offer (ACCEPT_TIMEOUT). */
export const OFFER_WINDOW_MS = 10 * 60 * 1000;

export interface Pickup {
  resourceId: string;
  quantity: number;
  done: boolean;
  location: GeoPoint | null;
  organisation: ContactDto | null;
}

export type TaskAction = 'answer' | 'collect' | 'start' | 'deliver' | 'none';

/** A request as the assigned volunteer sees it: where to go, and what to do next. */
export class VolunteerTask {
  readonly id: string;
  readonly type: RequestType;
  readonly itemName: string | null;
  readonly mode: FulfilmentMode;
  readonly quantity: number;
  readonly unit: string;
  readonly status: RequestStatus;
  readonly dropoff: GeoPoint;
  readonly destination: GeoPoint | null;
  readonly load: number;
  readonly pickupOtp: string | null;
  readonly pickups: Pickup[];
  readonly matchedAt: Date | null;
  /** When a past task ended: completed or cancelled. */
  readonly endedAt: Date | null;
  readonly overdue: boolean;

  constructor(dto: RequestDto) {
    this.id = dto.request_id;
    this.type = dto.type;
    this.itemName = dto.itemName ?? null;
    this.mode = dto.mode ?? REQUEST_TYPES[dto.type].mode;
    this.quantity = dto.quantityRequired;
    this.unit = dto.measuringMetric;
    this.status = dto.status;
    this.dropoff = pointFrom(dto.location);
    this.destination = dto.destination ? pointFrom(dto.destination) : null;
    this.load = dto.volunteerLoad ?? 0;
    this.pickupOtp = dto.pickup_otp ?? null;
    this.matchedAt = dto.matchedAt ? new Date(dto.matchedAt) : null;
    const ended = dto.completedAt ?? dto.cancelledAt;
    this.endedAt = ended ? new Date(ended) : null;
    this.overdue = Boolean(dto.overdue);
    const details = new Map((dto.pickups ?? []).map((p) => [p.resource_id, p]));
    this.pickups = (dto.allocations ?? []).map((a) => {
      const d = details.get(a.resource_id);
      return {
        resourceId: a.resource_id,
        quantity: a.quantity,
        done: Boolean(a.pickedUpAt),
        location: d?.location ? pointFrom(d.location) : null,
        organisation: d?.organisation ?? null,
      };
    });
  }

  get title(): string {
    return `${itemLabel(this.type, this.itemName)} · ${formatQuantity(this.quantity, this.unit)}`;
  }

  get isOffer(): boolean {
    return this.status === 'MATCHED';
  }

  /** When an unanswered offer goes to someone else. */
  get offerExpiresAt(): Date | null {
    return this.isOffer && this.matchedAt ? new Date(this.matchedAt.getTime() + OFFER_WINDOW_MS) : null;
  }

  get pickupsLeft(): number {
    return this.pickups.filter((p) => !p.done).length;
  }

  /** The one thing the volunteer should do now. */
  get nextAction(): TaskAction {
    if (this.status === 'MATCHED') return 'answer';
    if (this.status === 'ACCEPTED') return this.mode === 'SERVICE' ? 'start' : 'collect';
    if (this.status === 'IN_TRANSIT') return 'deliver';
    return 'none';
  }

  /** Abandoning is allowed until anything has been picked up (FR07). */
  get canAbandon(): boolean {
    return this.status === 'ACCEPTED' && this.pickups.every((p) => !p.done);
  }

  get statusLabel(): string {
    switch (this.nextAction) {
      case 'answer':
        return 'New offer';
      case 'collect':
        return this.pickupsLeft === this.pickups.length ? 'Accepted' : `${this.pickupsLeft} pickup${this.pickupsLeft === 1 ? '' : 's'} left`;
      case 'start':
        return 'Ready to start';
      case 'deliver':
        return this.mode === 'SERVICE' ? 'Driving' : 'Delivering';
      default:
        return this.status === 'CANCELLED' ? 'Cancelled' : 'Completed';
    }
  }

  get tone(): Tone {
    if (this.status === 'COMPLETED') return 'success';
    if (this.status === 'CANCELLED') return 'neutral';
    if (this.overdue) return 'danger';
    return this.isOffer ? 'warning' : 'info';
  }

  get loadLabel(): string {
    return this.mode === 'SERVICE' ? formatQuantity(this.quantity, 'seats') : `${this.load} kg`;
  }
}
