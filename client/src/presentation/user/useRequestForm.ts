import { useState } from 'react';
import { profileApi } from '../../api/profileApi';
import { requestsApi } from '../../api/requestsApi';
import { Account } from '../../models/account';
import type { ChosenPlace } from '../../models/place';
import { quantityError, REQUEST_TYPES, type RequestType } from '../../models/requestType';
import { useLoader } from '../useLoader';
import { hasErrors } from '../validation';

type Errors = { amount?: string | null; location?: string | null; destination?: string | null };

/** The "request help" form: type, amount in an accepted unit, where, and for rides where to. */
export function useRequestForm() {
  const me = useLoader(async () => new Account(await profileApi.get()), []);
  const [type, setTypeState] = useState<RequestType>('WATER');
  const [amount, setAmount] = useState('');
  const [unit, setUnit] = useState(REQUEST_TYPES.WATER.units[0]!);
  const [location, setLocation] = useState<ChosenPlace | null>(null);
  const [destination, setDestination] = useState<ChosenPlace | null>(null);
  const [note, setNote] = useState('');
  const [errors, setErrors] = useState<Errors>({});
  const [failure, setFailure] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  /** Changing the type resets the unit to one that type accepts. */
  const setType = (t: RequestType) => {
    setTypeState(t);
    setUnit(REQUEST_TYPES[t].units[0]!);
  };

  const needsDestination = REQUEST_TYPES[type].mode === 'SERVICE';

  /** Returns the new request's ID, or null if the form needs fixing. */
  const submit = async (): Promise<string | null> => {
    const found: Errors = {
      amount: quantityError(type, amount),
      location: location ? null : 'Set where you are',
      destination: needsDestination && !destination ? 'Pick where you need to go' : null,
    };
    setErrors(found);
    setFailure(null);
    if (hasErrors(found) || !location) return null;
    setPending(true);
    try {
      const res = await requestsApi.create({
        type,
        quantityRequired: Number(amount),
        measuringMetric: unit,
        lat: location.lat,
        lng: location.lng,
        ...(note.trim() && { details: [{ note: note.trim() }] }),
        ...(needsDestination && destination && { destination: { lat: destination.lat, lng: destination.lng } }),
      });
      return res.request_id;
    } catch (e) {
      setFailure((e as Error).message);
      return null;
    } finally {
      setPending(false);
    }
  };

  return {
    myAddress: me.data?.location ?? null,
    type, setType, amount, setAmount, unit, setUnit, location, setLocation, destination, setDestination,
    note, setNote, needsDestination, errors, failure, pending, submit,
  };
}
