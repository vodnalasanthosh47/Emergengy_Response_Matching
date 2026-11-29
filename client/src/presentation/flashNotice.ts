/**
 * A message for the next screen ("Request sent", "This account belongs to…"). Router state would
 * be lost when a guard redirects on the way, so it is held here until the next screen shows it.
 */
let pending: string | null = null;

export function setFlashNotice(message: string): void {
  pending = message;
}

/** Returns the message once, then forgets it. */
export function takeFlashNotice(): string | null {
  const message = pending;
  pending = null;
  return message;
}
