import type { AccountDto, VolunteerStatusDto } from '../api/dto';
import type { GeoPoint } from './geo';

/** The signed-in person's own account. */
export class Account {
  readonly id: string;
  readonly name: string;
  readonly email: string;
  readonly contact: string;
  /** The account's address; null only for accounts made before addresses were required. */
  readonly location: GeoPoint | null;
  readonly totalCapacity: number | null;
  readonly freeCapacity: number | null;
  readonly transportSeats: number | null;
  readonly dutyStatus: VolunteerStatusDto | null;
  readonly successfulRuns: number;

  constructor(dto: AccountDto) {
    this.id = dto.user_id ?? dto.volunteer_id ?? dto.org_id ?? '';
    this.name = dto.name;
    this.email = dto.email;
    this.contact = dto.contact;
    this.location = dto.location ? { lat: dto.location.lat, lng: dto.location.lng } : null;
    this.totalCapacity = dto.totalCapacity ?? null;
    this.freeCapacity = dto.currentCapacity ?? null;
    this.transportSeats = dto.transportSeats ?? null;
    this.dutyStatus = dto.available_status ?? null;
    this.successfulRuns = dto.successfulRuns ?? 0;
  }

  get onDuty(): boolean {
    return this.dutyStatus !== null && this.dutyStatus !== 'UNAVAILABLE';
  }

  get initials(): string {
    return this.name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]!.toUpperCase()).join('');
  }
}
