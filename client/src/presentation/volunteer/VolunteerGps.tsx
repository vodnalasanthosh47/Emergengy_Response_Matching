import { useEffect, useRef } from 'react';
import { profileApi } from '../../api/profileApi';
import { tasksApi } from '../../api/tasksApi';
import { Account } from '../../models/account';
import { startGpsReporting } from '../../services/gpsReporter';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/**
 * Shares an on-duty volunteer's position on every volunteer screen (home, a task, profile), so
 * matching knows where they are and users can follow their delivery live. Renders nothing.
 */
export function VolunteerGps() {
  const loaded = useLoader(async () => {
    const [me, tasks] = await Promise.all([profileApi.get(), tasksApi.list()]);
    // Positions go only to tasks the volunteer accepted: an offer they may still turn down
    // must not let the requester watch them.
    const accepted = tasks.filter((t) => t.status !== 'MATCHED').map((t) => t.request_id);
    return { onDuty: new Account(me).onDuty, activeIds: accepted };
  }, []);
  useLiveRefresh(loaded.reload); // duty changes and new or finished tasks

  const activeIds = useRef<string[]>([]);
  activeIds.current = loaded.data?.activeIds ?? [];
  const onDuty = loaded.data?.onDuty ?? false;
  useEffect(() => (onDuty ? startGpsReporting(() => activeIds.current) : undefined), [onDuty]);

  return null;
}
