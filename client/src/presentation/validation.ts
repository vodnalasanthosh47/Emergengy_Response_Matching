/** Field checks shared by the forms; each returns a message to show, or null. */

export function emailError(email: string): string | null {
  if (!email.trim()) return 'Enter your email';
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim()) ? null : 'Enter an email like name@example.com';
}

export function passwordError(password: string): string | null {
  if (password.length < 8) return 'Use at least 8 characters';
  if (password.length > 72) return 'Use at most 72 characters';
  return null;
}

export function requiredError(value: string, what: string): string | null {
  return value.trim() ? null : `Enter ${what}`;
}

export function positiveNumberError(value: string, what: string, whole = false): string | null {
  const n = Number(value);
  if (!value.trim() || Number.isNaN(n)) return `Enter ${what}`;
  if (n <= 0) return `${what.charAt(0).toUpperCase()}${what.slice(1)} must be above 0`;
  if (whole && !Number.isInteger(n)) return 'Enter a whole number';
  return null;
}

export function hasErrors(errors: Record<string, string | null | undefined>): boolean {
  return Object.values(errors).some(Boolean);
}
