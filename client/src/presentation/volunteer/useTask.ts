import { requestsApi } from '../../api/requestsApi';
import { tasksApi, type TaskAnswer } from '../../api/tasksApi';
import { VolunteerTask } from '../../models/task';
import { useAction } from '../useAction';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** One task and the volunteer's moves on it: answer the offer, start a trip and deliver, each with the user's code. */
export function useTask(id: string) {
  const loaded = useLoader(async () => new VolunteerTask(await requestsApi.get(id)), [id]);
  useLiveRefresh(loaded.reload);

  const respond = useAction(async (answer: TaskAnswer) => {
    await tasksApi.respond(id, answer);
    if (answer === 'ACCEPT') await loaded.reload();
  });
  const startTrip = useAction(async (code: string) => {
    await tasksApi.startTrip(id, code);
    await loaded.reload();
  });
  const deliver = useAction(async (code: string) => {
    await tasksApi.deliver(id, code);
    await loaded.reload();
  });

  return { ...loaded, respond, startTrip, deliver };
}
