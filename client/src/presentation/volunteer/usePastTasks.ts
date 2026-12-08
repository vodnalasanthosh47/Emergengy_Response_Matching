import { tasksApi } from '../../api/tasksApi';
import { VolunteerTask } from '../../models/task';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** The volunteer's finished tasks, newest first: delivered (or driven) and cancelled ones. */
export function usePastTasks() {
  const loaded = useLoader(async () => {
    const past = (await tasksApi.history()).map((t) => new VolunteerTask(t));
    past.sort((a, b) => (b.endedAt?.getTime() ?? 0) - (a.endedAt?.getTime() ?? 0));
    return { past, completed: past.filter((t) => t.status === 'COMPLETED').length };
  }, []);
  useLiveRefresh(loaded.reload); // a delivery finished on another screen shows up here
  return loaded;
}
