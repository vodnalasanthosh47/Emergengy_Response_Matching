import { useState } from 'react';
import { resourcesApi } from '../../api/resourcesApi';
import { Resource, type ResourceStatus } from '../../models/resource';
import type { RequestType } from '../../models/requestType';
import { useAction } from '../useAction';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** The organisation's stock, filtered by type and status, with activate/deactivate and remove. */
export function useInventory() {
  const [type, setType] = useState<RequestType | ''>('');
  const [status, setStatus] = useState<ResourceStatus | ''>('');

  const loaded = useLoader(async () => {
    const res = await resourcesApi.list({ type: type || undefined, status: status || undefined });
    return { resources: res.resources.map((r) => new Resource(r)), partial: res.partial };
  }, [type, status]);
  useLiveRefresh(loaded.reload);

  const setActive = useAction(async (id: string, active: boolean) => {
    await resourcesApi.setActive(id, active);
    await loaded.reload();
  });

  const remove = useAction(async (id: string) => {
    await resourcesApi.remove(id);
    await loaded.reload();
  });

  return { ...loaded, type, setType, status, setStatus, setActive, remove };
}
