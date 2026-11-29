import { profileApi } from '../../api/profileApi';
import { tasksApi } from '../../api/tasksApi';
import { Account } from '../../models/account';
import { VolunteerTask } from '../../models/task';
import { useAction } from '../useAction';
import { useLiveRefresh, useRefreshAll } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** The volunteer's home: duty switch, capacity, tasks (offers first) and past tasks. */
export function useVolunteerHome() {
  const loaded = useLoader(async () => {
    const [me, tasks, past] = await Promise.all([profileApi.get(), tasksApi.list(), tasksApi.history()]);
    const list = tasks.map((t) => new VolunteerTask(t)).sort((a, b) => Number(b.isOffer) - Number(a.isOffer));
    return { account: new Account(me), tasks: list, past: past.map((t) => new VolunteerTask(t)) };
  }, []);
  useLiveRefresh(loaded.reload);
  const refreshAll = useRefreshAll();

  const setDuty = useAction(async (on: boolean) => {
    await profileApi.setDuty(on);
    refreshAll(); // this page and the GPS reporting both re-read the duty status
  });

  return { ...loaded, setDuty };
}
