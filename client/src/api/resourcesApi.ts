import { http, withQuery } from './http';
import type { CreateResourceDto, ResourceDto, ResourceListDto, ResourceStatusDto, RequestTypeDto } from './dto';

/** Resource Service: an organisation's inventory (R7–R9). */
export const resourcesApi = {
  list: (filter: { status?: ResourceStatusDto; type?: RequestTypeDto } = {}) =>
    http.get<ResourceListDto>(withQuery('/resources', filter)),

  create: (body: CreateResourceDto) => http.post<ResourceDto>('/resources', body),

  setActive: (id: string, active: boolean) =>
    http.put<ResourceDto>(`/resources/${encodeURIComponent(id)}`, { active }),

  /** Takes it out of the inventory for good; refused while stock is reserved or guests are in. */
  remove: (id: string) => http.delete<void>(`/resources/${encodeURIComponent(id)}`),

  move: (id: string, lat: number, lng: number) =>
    http.put<ResourceDto>(`/resources/${encodeURIComponent(id)}`, { lat, lng }),
};
