import { useEffect, useState } from 'react';
import { requestsApi } from '../../api/requestsApi';
import { EmergencyRequest } from '../../models/emergencyRequest';
import { followRequest, type LivePosition } from '../../services/trackingService';
import { useAction } from '../useAction';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** One request as its owner sees it, kept current, with the volunteer's live position when moving. */
export function useRequestDetail(id: string) {
  const loaded = useLoader(async () => new EmergencyRequest(await requestsApi.get(id)), [id]);
  useLiveRefresh(loaded.reload);

  const [live, setLive] = useState<LivePosition | null>(null);
  const moving = loaded.data && ['ACCEPTED', 'IN_TRANSIT'].includes(loaded.data.status) && loaded.data.mode !== 'DIRECT';
  useEffect(() => {
    if (!moving) {
      setLive(null);
      return;
    }
    return followRequest(id, setLive);
  }, [id, moving]);

  const cancel = useAction(async () => {
    await requestsApi.cancel(id);
    await loaded.reload();
  });
  const retry = useAction(async () => {
    await requestsApi.retry(id);
    await loaded.reload();
  });

  return { ...loaded, live, cancel, retry };
}
