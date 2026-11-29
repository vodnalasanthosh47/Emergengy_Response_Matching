const dateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const time = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' });

/** "Today 10:02", "Yesterday 18:40", or a full date. */
export function formatWhen(d: Date, now = new Date()): string {
  const day = (x: Date) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const diffDays = Math.round((day(now) - day(d)) / 86_400_000);
  if (diffDays === 0) return `Today ${time.format(d)}`;
  if (diffDays === 1) return `Yesterday ${time.format(d)}`;
  return dateTime.format(d);
}

/** "in 11 h", "in 25 min". */
export function formatTimeLeft(until: Date, now = new Date()): string {
  const min = Math.max(0, Math.round((until.getTime() - now.getTime()) / 60_000));
  return min >= 60 ? `in ${Math.floor(min / 60)} h` : `in ${min} min`;
}
