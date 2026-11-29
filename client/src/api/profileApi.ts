import { http } from './http';
import type { AccountDto, UpdateProfileDto, VolunteerStatusDto } from './dto';

/** Resource Service: the signed-in account (R4–R6). */
export const profileApi = {
  get: () => http.get<AccountDto>('/me'),
  update: (changes: UpdateProfileDto) => http.put<AccountDto>('/me', changes),
  setDuty: (onDuty: boolean) => http.put<{ available_status: VolunteerStatusDto }>('/me/duty', { onDuty }),
};
