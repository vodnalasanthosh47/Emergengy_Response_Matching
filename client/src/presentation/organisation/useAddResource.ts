import { useState } from 'react';
import { profileApi } from '../../api/profileApi';
import { resourcesApi } from '../../api/resourcesApi';
import { Account } from '../../models/account';
import type { Medicine } from '../../models/medicine';
import { savedName, type ChosenPlace } from '../../models/place';
import { quantityError, REQUEST_TYPES, type RequestType } from '../../models/requestType';
import { useLoader } from '../useLoader';
import { hasErrors } from '../validation';
import { errorMessage } from '../../api/http';

/**
 * The "add resource" form. A fixed site is at the organisation's own address unless they say
 * otherwise (a second warehouse); a mobile resource (a truck) needs where it is now.
 */
export function useAddResource(onAdded: () => void) {
  const org = useLoader(async () => new Account(await profileApi.get()), []);
  const [type, setTypeState] = useState<RequestType>('WATER');
  const [medicine, setMedicine] = useState<Medicine | null>(null); // MEDICINE only
  const [amount, setAmount] = useState('');
  const [unit, setUnit] = useState(REQUEST_TYPES.WATER.units[0]!);
  const [mobile, setMobile] = useState(false);
  const [elsewhere, setElsewhere] = useState(false); // a fixed site not at the organisation's address
  const [location, setLocation] = useState<ChosenPlace | null>(null);
  const [errors, setErrors] = useState<{ medicine?: string | null; amount?: string | null; location?: string | null }>({});
  const [failure, setFailure] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const setType = (t: RequestType) => {
    setTypeState(t);
    setUnit(REQUEST_TYPES[t].units[0]!);
  };

  /** Fixed at the organisation's address: no place to enter. */
  const atOrgAddress = !mobile && !elsewhere;
  const orgAddress = org.data?.location ?? null;

  const reset = () => {
    setAmount('');
    setMedicine(null);
    setLocation(null);
    setElsewhere(false);
    setErrors({});
    setFailure(null);
  };

  const submit = async (): Promise<boolean> => {
    const point = atOrgAddress ? orgAddress : location;
    const missing = atOrgAddress
      ? "Your organisation's address couldn't be loaded. Choose the address instead."
      : mobile ? 'Set where the vehicle is now' : 'Set where the stock is';
    const found = {
      medicine: type === 'MEDICINE' && !medicine ? 'Choose which medicine' : null,
      amount: quantityError(type, amount),
      location: point ? null : missing,
    };
    setErrors(found);
    setFailure(null);
    if (hasErrors(found) || !point) return false;
    setPending(true);
    try {
      const place = (atOrgAddress ? orgAddress?.place : (location && savedName(location))) ?? undefined;
      await resourcesApi.create({ type, is_mobile: mobile, lat: point.lat, lng: point.lng, place, totalQuantity: Number(amount), measuringMetric: unit,
        ...(type === 'MEDICINE' && medicine && { item: medicine.id }) });
      reset();
      onAdded();
      return true;
    } catch (e) {
      setFailure(errorMessage(e));
      return false;
    } finally {
      setPending(false);
    }
  };

  return {
    type, setType, medicine, setMedicine, amount, setAmount, unit, setUnit, mobile, setMobile, elsewhere, setElsewhere,
    atOrgAddress, orgAddress, orgLoading: org.loading, location, setLocation, errors, failure, pending, submit, reset,
  };
}
