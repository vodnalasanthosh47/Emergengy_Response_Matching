import { useEffect, useState } from 'react';
import { AddressCard } from './AddressCard';
import { Alert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { PageHeader } from '../../components/PageHeader';
import { Spinner } from '../../components/Spinner';
import { TextField } from '../../components/TextField';
import { savedName } from '../../models/place';
import { useSession } from '../../presentation/SessionContext';
import { useProfile } from '../../presentation/profile/useProfile';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function ProfilePage() {
  useDocumentTitle('Profile');
  const { session, signOut } = useSession();
  const vm = useProfile();
  const [name, setName] = useState('');
  const [contact, setContact] = useState('');
  const [capacity, setCapacity] = useState('');
  const [seats, setSeats] = useState('');
  const [oldPassword, setOldPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');

  useEffect(() => {
    if (!vm.data) return;
    setName(vm.data.name);
    setContact(vm.data.contact);
    setCapacity(vm.data.totalCapacity?.toString() ?? '');
    setSeats(vm.data.transportSeats?.toString() ?? '');
  }, [vm.data]);

  if (vm.loading && !vm.data) return <Spinner label="Loading your profile" />;
  if (!vm.data) return <Alert tone="danger">{vm.error}</Alert>;
  const isVolunteer = session?.role === 'volunteer';

  return (
    <>
      <PageHeader title="Profile" subtitle={vm.data.email} />
      <div className="mb-4">
        <AddressCard
          address={vm.data.location}
          save={(p) => vm.saveAddress.run(p.lat, p.lng, savedName(p))}
          saving={vm.saveAddress.pending}
          error={vm.saveAddress.error}
        />
      </div>
      <div className="space-y-4">
        {vm.saved && <Alert tone="success">{vm.saved}</Alert>}
        <Card>
          <h2 className="mb-3 text-base font-semibold">Your details</h2>
          <form
            noValidate
            className="space-y-4"
            onSubmit={(e) => {
              e.preventDefault();
              void vm.save.run({
                name: name.trim(),
                contact: contact.trim(),
                ...(isVolunteer && { totalCapacity: Number(capacity), transportSeats: Number(seats) }),
              });
            }}
          >
            {vm.save.error && <Alert tone="danger">{vm.save.error}</Alert>}
            <TextField label="Name" value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" />
            <TextField label="Phone" type="tel" value={contact} onChange={(e) => setContact(e.target.value)} autoComplete="tel" />
            {isVolunteer && (
              <div className="grid grid-cols-2 gap-3">
                <TextField label="Can carry (kg)" type="number" min={1} value={capacity} onChange={(e) => setCapacity(e.target.value)} />
                <TextField label="Passenger seats" type="number" min={0} value={seats} onChange={(e) => setSeats(e.target.value)} />
              </div>
            )}
            <Button type="submit" variant="primary" loading={vm.save.pending}>Save details</Button>
          </form>
        </Card>
        <Card>
          <h2 className="mb-3 text-base font-semibold">Change password</h2>
          <form
            noValidate
            className="space-y-4"
            onSubmit={async (e) => {
              e.preventDefault();
              if (await vm.changePassword.run(oldPassword, newPassword)) {
                setOldPassword('');
                setNewPassword('');
              }
            }}
          >
            {vm.changePassword.error && <Alert tone="danger">{vm.changePassword.error}</Alert>}
            <TextField label="Current password" type="password" autoComplete="current-password" value={oldPassword} onChange={(e) => setOldPassword(e.target.value)} />
            <TextField label="New password" type="password" autoComplete="new-password" value={newPassword} onChange={(e) => setNewPassword(e.target.value)} hint="At least 8 characters. Your other devices will be signed out." />
            <Button type="submit" loading={vm.changePassword.pending}>Change password</Button>
          </form>
        </Card>
        <Button variant="danger" onClick={signOut}>Sign out</Button>
      </div>
    </>
  );
}
