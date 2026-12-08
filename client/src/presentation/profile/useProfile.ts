import { useState } from 'react';
import { profileApi } from '../../api/profileApi';
import type { UpdateProfileDto } from '../../api/dto';
import { Account } from '../../models/account';
import { useSession } from '../SessionContext';
import { useAction } from '../useAction';
import { useLoader } from '../useLoader';
import { passwordError } from '../validation';

/** The account page: edit details, change password (which signs out other devices). */
export function useProfile() {
  const { signIn } = useSession();
  const loaded = useLoader(async () => new Account(await profileApi.get()), []);
  const [saved, setSaved] = useState<string | null>(null);

  const save = useAction(async (changes: UpdateProfileDto) => {
    setSaved(null);
    await profileApi.update(changes);
    await loaded.reload();
    setSaved('Details saved');
  });

  /** A new address: for organisations and volunteers it also moves where matching looks for them. */
  const saveAddress = useAction(async (lat: number, lng: number, place?: string) => {
    setSaved(null);
    await profileApi.update({ lat, lng, place });
    await loaded.reload();
    setSaved('Address saved');
  });

  const changePassword = useAction(async (oldPassword: string, newPassword: string) => {
    setSaved(null);
    const err = passwordError(newPassword);
    if (err) throw new Error(err);
    const res = await profileApi.update({ oldPassword, newPassword });
    if (res.token) signIn(res.token); // the old token was just revoked
    setSaved('Password changed. Your other devices are signed out.');
  });

  return { ...loaded, save, saveAddress, changePassword, saved };
}
