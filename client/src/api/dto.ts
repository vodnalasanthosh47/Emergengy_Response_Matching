/**
 * The JSON shapes the services send and accept, exactly as on the wire (snake_case where the
 * backend uses it). Only the api layer and the model factories touch these.
 */

export type RoleDto = 'user' | 'volunteer' | 'organisation';
export type RequestTypeDto = 'WATER' | 'FOOD' | 'MEDICINE' | 'SHELTER' | 'TRANSPORT';
export type ModeDto = 'DELIVERY' | 'DIRECT' | 'SERVICE';
export type RequestStatusDto =
  | 'PENDING' | 'MATCHING' | 'MATCHED' | 'REQUEUING' | 'ACCEPTED'
  | 'IN_TRANSIT' | 'COMPLETED' | 'UNFULFILLED' | 'CANCELLED';
export type ResourceStatusDto = 'AVAILABLE' | 'DEPLETED' | 'INACTIVE';
export type VolunteerStatusDto = 'AVAILABLE' | 'OCCUPIED' | 'UNAVAILABLE';

/** place: the name the person chose for the point (e.g. "Malleshwaram, Bengaluru"), when there is one. */
export interface LocationDto { lat: number; lng: number; geoCell?: string; place?: string | null }
export interface ContactDto { name: string | null; contact: string | null }

export interface AuthResponseDto { id: string; token: string }

export interface RegisterDto {
  userType: RoleDto;
  name: string;
  email: string;
  contact: string;
  password: string;
  lat: number;
  lng: number;
  place?: string;
  totalCapacity?: number;
  transportSeats?: number;
}

export interface AccountDto {
  user_id?: string;
  volunteer_id?: string;
  org_id?: string;
  name: string;
  email: string;
  contact: string;
  location?: LocationDto | null; // missing only on accounts made before addresses were required
  createdAt: string;
  updatedAt: string;
  totalCapacity?: number;
  currentCapacity?: number;
  transportSeats?: number;
  available_status?: VolunteerStatusDto;
  active_request_ids?: string[];
  successfulRuns?: number;
  token?: string; // only after a password change
}

export interface UpdateProfileDto {
  name?: string;
  contact?: string;
  lat?: number;
  lng?: number;
  place?: string;
  totalCapacity?: number;
  transportSeats?: number;
  oldPassword?: string;
  newPassword?: string;
}

export interface ResourceDto {
  resource_id: string;
  provider_org_id: string;
  type: RequestTypeDto;
  item?: string | null; // MEDICINE only: catalogue id
  itemName?: string | null; // MEDICINE only: e.g. "Paracetamol 500 mg tablet"
  is_mobile: boolean;
  location: LocationDto;
  totalQuantity: number;
  quantityAvailable: number;
  reservations: Record<string, number>;
  occupants?: Record<string, number>; // shelters: guests checked in, request_id → beds
  measuringMetric: string;
  status: ResourceStatusDto;
  createdAt: string;
}

export interface CreateResourceDto {
  type: RequestTypeDto;
  is_mobile: boolean;
  lat: number;
  lng: number;
  place?: string;
  totalQuantity: number;
  measuringMetric: string;
  item?: string; // MEDICINE only
}


export interface ResourceListDto { resources: ResourceDto[]; partial: boolean; truncated: boolean }

export interface AllocationDto { resource_id: string; quantity: number; pickedUpAt: string | null }

export interface PickupDto extends AllocationDto {
  location?: LocationDto;
  organisation?: ContactDto;
}

export interface RequestDto {
  request_id: string;
  user_id: string;
  type: RequestTypeDto;
  item?: string | null;
  itemName?: string | null;
  mode: ModeDto;
  quantityRequired: number;
  measuringMetric: string;
  location: LocationDto;
  destination?: { lat: number; lng: number; place?: string | null } | null;
  details?: Record<string, unknown>[];
  status: RequestStatusDto;
  timeOfRequest: string;
  matchedAt?: string | null;
  acceptedAt?: string | null;
  inTransitAt?: string | null;
  completedAt?: string | null;
  cancelledAt?: string | null;
  checkedOutAt?: string | null; // shelters: when the guest left
  needsRide?: boolean; // shelters: a ride there was asked for
  ride_request_id?: string | null; // shelters: the ride made for this booking
  booking_request_id?: string | null; // rides: the shelter booking this ride goes to
  shelter?: { resource_id: string; location?: LocationDto | null } | null; // shelters: where the bed is held
  allocations: AllocationDto[];
  assigned_volunteer_id?: string | null;
  volunteerLoad?: number;
  matchAttempts?: number;
  overdue?: boolean;
  updatedAt: string;
  delivery_otp?: string; // the requesting user only
  pickup_otp?: string; // the assigned volunteer only
  pickups?: PickupDto[]; // the assigned volunteer only
  volunteer?: ContactDto | null;
}

export interface RequestListDto { requests: RequestDto[]; partial: boolean; truncated: boolean }

export interface CreateRequestDto {
  type: RequestTypeDto;
  quantityRequired: number;
  measuringMetric: string;
  lat: number;
  lng: number;
  place?: string;
  details?: Record<string, unknown>[];
  destination?: { lat: number; lng: number; place?: string };
  item?: string; // MEDICINE only
  needsRide?: boolean; // SHELTER only
}

export interface CreatedRequestDto { request_id: string; delivery_otp: string }
export interface StatusDto { status: RequestStatusDto }

export interface HandoverDto {
  kind: 'PICKUP' | 'CHECKIN';
  request_id: string;
  resource_id: string;
  type: RequestTypeDto;
  itemName?: string | null;
  quantity: number;
  unit: string;
  status: RequestStatusDto;
  ready: boolean;
  volunteer: ContactDto | null;
  matchedAt: string | null;
  expiresAt: string | null;
}

export interface HandoverListDto { handovers: HandoverDto[]; partial: boolean; truncated: boolean }

export interface PastHandoverDto {
  kind: 'PICKUP' | 'CHECKIN';
  request_id: string;
  resource_id: string;
  type: RequestTypeDto;
  itemName?: string | null;
  quantity: number;
  unit: string;
  status: RequestStatusDto;
  volunteer: ContactDto | null;
  at: string;
}

export interface GuestDto {
  request_id: string;
  resource_id: string;
  beds: number;
  checkedInAt: string | null;
  guest: ContactDto | null;
}

export interface GuestListDto { guests: GuestDto[]; partial: boolean }

export interface PastHandoverListDto { handovers: PastHandoverDto[]; partial: boolean; truncated: boolean }

export interface TicketDto { ticket: string; expiresIn: number }

/** A notification event (C6 notify), as the SSE stream delivers it ("event: notification"). */
export interface EventDto {
  event: string;
  payload: Record<string, unknown>;
  at: string;
}

/** A place from Nominatim (OpenStreetMap), with format=jsonv2&addressdetails=1. */
export interface NominatimPlaceDto {
  lat: string;
  lon: string;
  name?: string;
  address?: {
    house_number?: string;
    road?: string;
    neighbourhood?: string;
    suburb?: string;
    city_district?: string;
    city?: string;
    town?: string;
    village?: string;
    county?: string;
    state?: string;
  };
}

/** A place from Geoapify (OpenStreetMap data), with format=json. */
export interface GeoapifyResultDto {
  lat: number;
  lon: number;
  name?: string;
  housenumber?: string;
  street?: string;
  suburb?: string;
  district?: string;
  city?: string;
  county?: string;
  state?: string;
  address_line1?: string;
}

/** One entry of the fixed medicine list (GET /catalogue/medicines). */
export interface MedicineDto { id: string; name: string; category: string }
