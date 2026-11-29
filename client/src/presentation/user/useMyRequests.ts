import { requestsApi } from '../../api/requestsApi';
import { EmergencyRequest } from '../../models/emergencyRequest';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** The person's requests, newest first, split into active and past. */
export function useMyRequests() {
  const loaded = useLoader(async () => {
    const res = await requestsApi.listMine();
    const all = res.requests.map((r) => new EmergencyRequest(r)).sort((a, b) => b.createdAt.getTime() - a.createdAt.getTime());
    return { active: all.filter((r) => !r.isFinished), past: all.filter((r) => r.isFinished), partial: res.partial };
  }, []);
  useLiveRefresh(loaded.reload);
  return loaded;
}
