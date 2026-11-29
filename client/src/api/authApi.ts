import { http } from './http';
import type { AuthResponseDto, RegisterDto } from './dto';

/** Resource Service: accounts and passwords (R1, R3, R10). */
export const authApi = {
  register: (body: RegisterDto) => http.post<AuthResponseDto>('/auth/register', body),

  login: (email: string, password: string) => http.post<AuthResponseDto>('/auth/login', { email, password }),

  /** Always 202, whether or not the email has an account. */
  forgotPassword: (email: string) => http.post<void>('/auth/password/forgot', { email }),

  verifyResetCode: (email: string, code: string) =>
    http.post<{ resetToken: string }>('/auth/password/verify', { email, code }),

  resetPassword: (resetToken: string, newPassword: string) =>
    http.post<AuthResponseDto>('/auth/password/reset', { resetToken, newPassword }),
};
