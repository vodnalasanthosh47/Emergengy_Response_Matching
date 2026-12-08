import type { ContactDto, HandoverDto, PastHandoverDto } from '../api/dto';
import { formatQuantity, itemLabel, type RequestType } from './requestType';

/** Something an organisation must do in person: hand goods to a volunteer, or check a guest in. */
export class Handover {
  readonly kind: 'PICKUP' | 'CHECKIN';
  readonly requestId: string;
  readonly resourceId: string;
  readonly type: RequestType;
  readonly itemName: string | null;
  readonly quantity: number;
  readonly unit: string;
  readonly ready: boolean;
  readonly volunteer: ContactDto | null;
  readonly matchedAt: Date | null;
  readonly expiresAt: Date | null;

  constructor(dto: HandoverDto) {
    this.kind = dto.kind;
    this.requestId = dto.request_id;
    this.resourceId = dto.resource_id;
    this.type = dto.type;
    this.itemName = dto.itemName ?? null;
    this.quantity = dto.quantity;
    this.unit = dto.unit;
    this.ready = dto.ready;
    this.volunteer = dto.volunteer;
    this.matchedAt = dto.matchedAt ? new Date(dto.matchedAt) : null;
    this.expiresAt = dto.expiresAt ? new Date(dto.expiresAt) : null;
  }

  /** Stable across reloads: one request can have one handover per resource. */
  get key(): string {
    return `${this.requestId}|${this.resourceId}`;
  }

  get title(): string {
    const what = `${itemLabel(this.type, this.itemName)} ${formatQuantity(this.quantity, this.unit)}`;
    return this.kind === 'PICKUP' ? `Pickup · ${what}` : `Check-in · ${what}`;
  }

  get codeOwner(): string {
    return this.kind === 'PICKUP' ? "Ask the volunteer for their pickup code" : 'Ask the guest for their code';
  }

  get waitingReason(): string | null {
    return this.ready ? null : 'Waiting for the volunteer to accept the task';
  }
}

/** A handover already done: stock a volunteer collected, or beds a guest took. */
export class PastHandover {
  readonly kind: 'PICKUP' | 'CHECKIN';
  readonly requestId: string;
  readonly type: RequestType;
  readonly itemName: string | null;
  readonly quantity: number;
  readonly unit: string;
  readonly volunteer: ContactDto | null;
  readonly at: Date;
  readonly delivered: boolean;

  constructor(dto: PastHandoverDto) {
    this.kind = dto.kind;
    this.requestId = dto.request_id;
    this.type = dto.type;
    this.itemName = dto.itemName ?? null;
    this.quantity = dto.quantity;
    this.unit = dto.unit;
    this.volunteer = dto.volunteer;
    this.at = new Date(dto.at);
    this.delivered = dto.status === 'COMPLETED';
  }

  get title(): string {
    const what = `${itemLabel(this.type, this.itemName)} ${formatQuantity(this.quantity, this.unit)}`;
    return this.kind === 'PICKUP' ? `Picked up · ${what}` : `Checked in · ${what}`;
  }

  /** For pickups: whether the goods have reached the person yet. */
  get outcome(): string {
    if (this.kind === 'CHECKIN') return 'Checked in';
    return this.delivered ? 'Delivered' : 'On the way';
  }
}
