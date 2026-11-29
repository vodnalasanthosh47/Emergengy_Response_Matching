import { useEffect, useState } from 'react';

/** "8:12 left", ticking every second; "Time's up" once past. Not a live region (it would chatter). */
export function Countdown({ until, className }: { until: Date; className?: string }) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const left = Math.max(0, until.getTime() - now);
  const m = Math.floor(left / 60_000);
  const s = Math.floor((left % 60_000) / 1000);
  return (
    <span className={className}>
      {left === 0 ? "Time's up" : `${m}:${String(s).padStart(2, '0')} left`}
    </span>
  );
}
