import { useState } from 'react';
import { Alert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { LocationSearchField } from '../../components/LocationSearchField';
import { PlaceName } from '../../components/PlaceName';
import type { GeoPoint } from '../../models/geo';
import type { ChosenPlace } from '../../models/place';

interface Props {
  address: GeoPoint | null;
  /** Saves the new address; resolves to whether it worked. */
  save: (place: ChosenPlace) => Promise<boolean>;
  saving: boolean;
  error: string | null;
}

/** The account's address, shown by name, with a way to change it (or add one if missing). */
export function AddressCard({ address, save, saving, error }: Props) {
  const [editing, setEditing] = useState(false);
  const [choice, setChoice] = useState<ChosenPlace | null>(null);
  const [missing, setMissing] = useState<string | null>(null);

  const submit = async () => {
    if (!choice) {
      setMissing('Choose the new address from the suggestions');
      return;
    }
    if (await save(choice)) {
      setEditing(false);
      setChoice(null);
    }
  };

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <h2 className="text-sm font-medium text-slate-600">Address</h2>
          {address ? <PlaceName point={address} className="mt-1" /> : <p className="mt-1 text-sm text-slate-600">No address yet</p>}
        </div>
        {!editing && (
          <Button onClick={() => setEditing(true)}>{address ? 'Change address' : 'Add address'}</Button>
        )}
      </div>
      {editing && (
        <form
          noValidate
          className="mt-4 space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            void submit();
          }}
        >
          {error && <Alert tone="danger">{error}</Alert>}
          <LocationSearchField
            label="New address"
            value={choice}
            onChange={(p) => {
              setChoice(p);
              setMissing(null);
            }}
            error={missing}
            near={address}
            placeholder="Search for your address"
          />
          <div className="flex gap-2">
            <Button type="submit" variant="primary" loading={saving}>Save address</Button>
            <Button onClick={() => { setEditing(false); setChoice(null); setMissing(null); }}>Cancel</Button>
          </div>
        </form>
      )}
    </div>
  );
}
