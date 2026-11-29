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

export interface LocationDto { lat: number; lng: number; geoCell?: string }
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
  totalCapacity?: number;
  transportSeats?: number;
  oldPassword?: string;
  newPassword?: string;
}

export interface ResourceDto {
  resource_id: string;
  provider_org_id: string;
  type: RequestTypeDto;
  is_mobile: boolean;
  location: LocationDto;
  totalQuantity: number;
  quantityAvailable: number;
  reservations: Record<string, number>;
  measuringMetric: string;
  status: ResourceStatusDto;
  createdAt: string;
}

export interface CreateResourceDto {
  type: RequestTypeDto;
  is_mobile: boolean;
  lat: number;
  lng: number;
  totalQuantity: number;
  measuringMetric: string;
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
  mode: ModeDto;
  quantityRequired: number;
  measuringMetric: string;
  location: LocationDto;
  destination?: { lat: number; lng: number } | null;
  details?: Record<string, unknown>[];
  status: RequestStatusDto;
  timeOfRequest: string;
  matchedAt?: string | null;
  acceptedAt?: string | null;
  inTransitAt?: string | null;
  completedAt?: string | null;
  cancelledAt?: string | null;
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
  details?: Record<string, unknown>[];
  destination?: { lat: number; lng: number };
}

export interface CreatedRequestDto { request_id: string; delivery_otp: string }
export interface StatusDto { status: RequestStatusDto }

export interface HandoverDto {
  kind: 'PICKUP' | 'CHECKIN';
  request_id: string;
  resource_id: string;
  type: RequestTypeDto;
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
  quantity: number;
  unit: string;
  status: RequestStatusDto;
  volunteer: ContactDto | null;
  at: string;
}

export interface PastHandoverListDto { handovers: PastHandoverDto[]; partial: boolean; truncated: boolean }

export interface TicketDto { ticket: string; expiresIn: number }

/** A notification event (C6 notify), as the SSE stream delivers it ("event: notification"). */
export interface EventDto {
  event: string;
  payload: Record<string, unknown>;
  at: string;
}

/** A place from the Photon geocoder (OpenStreetMap data), as GeoJSON. */
export interface PhotonFeatureDto {
  geometry: { coordinates: [number, number] }; // [lng, lat]
  properties: {
    name?: string;
    housenumber?: string;
    street?: string;
    locality?: string;
    district?: string;
    city?: string;
    county?: string;
    state?: string;
    country?: string;
    postcode?: string;
  };
}
