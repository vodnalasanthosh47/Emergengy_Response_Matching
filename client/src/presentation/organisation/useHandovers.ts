import { handoversApi } from '../../api/handoversApi';
import { Handover, PastHandover } from '../../models/handover';
import { useLiveRefresh } from '../LiveUpdates';
import { useLoader } from '../useLoader';

/** Pickups and check-ins waiting at the organisation (and those already done), and confirming one with the other person's code. */
export function useHandovers() {
  const loaded = useLoader(async () => {
    const [res, past] = await Promise.all([handoversApi.list(), handoversApi.history()]);
    return {
      handovers: res.handovers.map((h) => new Handover(h)),
      past: past.handovers.map((h) => new PastHandover(h)),
      partial: res.partial || past.partial,
    };
  }, []);
  useLiveRefresh(loaded.reload);

  /** Throws with the server's message (wrong code, locked, no longer open). */
  const confirm = async (h: Handover, code: string) => {
    if (h.kind === 'PICKUP') await handoversApi.confirmPickup(h.requestId, h.resourceId, code);
    else await handoversApi.checkIn(h.requestId, code);
    await loaded.reload();
  };

  return { ...loaded, confirm };
}
