import { http } from './http';
import type { CreatedRequestDto, CreateRequestDto, RequestDto, RequestListDto, StatusDto } from './dto';

const path = (id: string) => `/requests/${encodeURIComponent(id)}`;

/** Request Service: the requesting user's side (Q1, Q8–Q10, Q16). */
export const requestsApi = {
  create: (body: CreateRequestDto) => http.post<CreatedRequestDto>('/requests', body),
  listMine: () => http.get<RequestListDto>('/requests'),
  get: (id: string) => http.get<RequestDto>(path(id)),
  cancel: (id: string) => http.post<StatusDto>(`${path(id)}/cancel`),
  retry: (id: string) => http.post<StatusDto>(`${path(id)}/retry`),
  /** Leave the shelter and give the beds back. */
  checkout: (id: string) => http.post<StatusDto>(`${path(id)}/checkout`),
};
