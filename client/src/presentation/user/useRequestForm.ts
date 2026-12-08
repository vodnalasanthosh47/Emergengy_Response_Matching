import { useState } from 'react';
import { profileApi } from '../../api/profileApi';
import { requestsApi } from '../../api/requestsApi';
import { Account } from '../../models/account';
import type { Medicine } from '../../models/medicine';
import { savedName, type ChosenPlace } from '../../models/place';
import { quantityError, REQUEST_TYPES, type RequestType } from '../../models/requestType';
import { useLoader } from '../useLoader';
import { hasErrors } from '../validation';
import { errorMessage } from '../../api/http';

type Errors = { medicine?: string | null; amount?: string | null; location?: string | null; destination?: string | null };

/** The "request help" form: type (and which medicine), amount in an accepted unit, where, and for rides where to. */
export function useRequestForm() {
  const me = useLoader(async () => new Account(await profileApi.get()), []);
  const [type, setTypeState] = useState<RequestType>('WATER');
  const [medicine, setMedicine] = useState<Medicine | null>(null); // MEDICINE only
  const [amount, setAmount] = useState('');
  const [unit, setUnit] = useState(REQUEST_TYPES.WATER.units[0]!);
  const [location, setLocation] = useState<ChosenPlace | null>(null);
  const [destination, setDestination] = useState<ChosenPlace | null>(null);
  const [note, setNote] = useState('');
  const [needsRide, setNeedsRide] = useState(false); // SHELTER only: a ride to the shelter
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
      medicine: type === 'MEDICINE' && !medicine ? 'Choose which medicine' : null,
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
        place: savedName(location),
        ...(type === 'SHELTER' && needsRide && { needsRide: true }),
        ...(type === 'MEDICINE' && medicine && { item: medicine.id }),
        ...(note.trim() && { details: [{ note: note.trim() }] }),
        ...(needsDestination && destination && { destination: { lat: destination.lat, lng: destination.lng, place: savedName(destination) } }),
      });
      return res.request_id;
    } catch (e) {
      setFailure(errorMessage(e));
      return null;
    } finally {
      setPending(false);
    }
  };

  return {
    myAddress: me.data?.location ?? null,
    type, setType, medicine, setMedicine, amount, setAmount, unit, setUnit, location, setLocation, destination, setDestination,
    note, setNote, needsRide, setNeedsRide, needsDestination, errors, failure, pending, submit,
  };
}
