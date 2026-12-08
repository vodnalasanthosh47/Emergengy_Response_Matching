import { useState } from 'react';
import { authApi } from '../../api/authApi';
import { savedName, type ChosenPlace } from '../../models/place';
import { ROLE_INFO, type Role } from '../../models/role';
import { useSession } from '../SessionContext';
import { emailError, hasErrors, passwordError, positiveNumberError, requiredError } from '../validation';
import { errorMessage } from '../../api/http';

export interface RegisterForm {
  name: string;
  email: string;
  contact: string;
  password: string;
  totalCapacity: string;
  transportSeats: string;
}

type Errors = Partial<Record<keyof RegisterForm | 'location', string | null>>;

/**
 * The registration form for one role. Everyone gives an address (changeable later in Profile);
 * volunteers also say what they can carry and seat.
 */
export function useRegister(role: Role) {
  const { signIn } = useSession();
  const [form, setForm] = useState<RegisterForm>({ name: '', email: '', contact: '', password: '', totalCapacity: '', transportSeats: '0' });
  const [location, setLocation] = useState<ChosenPlace | null>(null);
  const [errors, setErrors] = useState<Errors>({});
  const [failure, setFailure] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const set = (field: keyof RegisterForm) => (value: string) => setForm((f) => ({ ...f, [field]: value }));

  const validate = (): Errors => ({
    name: requiredError(form.name, role === 'organisation' ? 'the organisation name' : 'your name'),
    email: emailError(form.email),
    contact: requiredError(form.contact, 'a phone number'),
    password: passwordError(form.password),
    location: location ? null : 'Enter your address',
    totalCapacity: role === 'volunteer' ? positiveNumberError(form.totalCapacity, 'how many kg you can carry') : null,
    transportSeats: role === 'volunteer' && form.transportSeats.trim() && (Number(form.transportSeats) < 0 || !Number.isInteger(Number(form.transportSeats)))
      ? 'Enter 0 or more seats' : null,
  });

  /** Returns where to go next, or null if the form needs fixing. */
  const submit = async (): Promise<string | null> => {
    const found = validate();
    setErrors(found);
    setFailure(null);
    if (hasErrors(found) || !location) return null;
    setPending(true);
    try {
      const res = await authApi.register({
        userType: role,
        name: form.name.trim(),
        email: form.email.trim(),
        contact: form.contact.trim(),
        password: form.password,
        lat: location.lat,
        lng: location.lng,
        place: savedName(location),
        ...(role === 'volunteer' && {
          totalCapacity: Number(form.totalCapacity),
          transportSeats: Number(form.transportSeats || 0),
        }),
      });
      signIn(res.token);
      return ROLE_INFO[role].home;
    } catch (e) {
      setFailure(errorMessage(e));
      return null;
    } finally {
      setPending(false);
    }
  };

  return { form, set, location, setLocation, errors, failure, pending, submit };
}
