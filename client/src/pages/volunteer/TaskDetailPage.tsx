import { useState } from 'react';
import { PlaceName } from '../../components/PlaceName';
import { useNavigate, useParams } from 'react-router';
import { CircleCheck, Circle, Phone } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { Countdown } from '../../components/Countdown';
import { MapView, type MapMarker } from '../../components/MapView';
import { OtpInput } from '../../components/OtpInput';
import { PageHeader } from '../../components/PageHeader';
import { Spinner } from '../../components/Spinner';
import { formatQuantity } from '../../models/requestType';
import type { VolunteerTask } from '../../models/task';
import { useTask } from '../../presentation/volunteer/useTask';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function TaskDetailPage() {
  const id = decodeURIComponent(useParams().id ?? '');
  const navigate = useNavigate();
  const vm = useTask(id);
  useDocumentTitle(vm.data?.title ?? 'Task');
  const [code, setCode] = useState('');
  const back = { to: '/volunteer', label: 'Home' };

  if (vm.loading && !vm.data) return <><PageHeader title="Task" back={back} /><Spinner label="Loading the task" /></>;
  if (!vm.data) return <><PageHeader title="Task" back={back} /><Alert tone="danger">{vm.error ?? 'This task is no longer yours.'}</Alert></>;
  const t = vm.data;
  const actionError = vm.respond.error ?? vm.startTrip.error ?? vm.deliver.error;

  const leave = async (answer: 'REJECT' | 'ABANDON') => {
    const question = answer === 'REJECT' ? 'Turn down this task? It will be offered to someone else.' : 'Give up this task? It goes back to the search.';
    if (window.confirm(question) && (await vm.respond.run(answer))) navigate('/volunteer', { replace: true });
  };

  return (
    <>
      <PageHeader title={t.title} back={back} actions={<Badge tone={t.tone}>{t.statusLabel}</Badge>} />
      <div className="space-y-4">
        {t.overdue && <Alert tone="warning">This delivery is overdue. Finish it, or give it up if you can't.</Alert>}
        {actionError && <Alert tone="danger">{actionError}</Alert>}

        {t.offerExpiresAt && (
          <Alert tone="warning">
            New task: <Countdown until={t.offerExpiresAt} className="font-semibold" /> to answer. After that it goes to someone else.
          </Alert>
        )}
        {t.nextAction === 'answer' && (
          <div className="flex gap-2">
            <Button className="flex-1" onClick={() => void leave('REJECT')} disabled={vm.respond.pending}>Turn down</Button>
            <Button className="flex-[2]" variant="primary" loading={vm.respond.pending} onClick={() => void vm.respond.run('ACCEPT')}>Accept task</Button>
          </div>
        )}

        <div className="grid gap-4 md:grid-cols-2">
          <MapView label="Map of the task route" markers={markers(t)} className="h-56 md:h-full md:min-h-72" />
          <div className="space-y-4">
            {t.pickupOtp && t.nextAction === 'collect' && (
              <Card className="bg-slate-100 text-center">
                <p className="text-sm text-slate-700">Your pickup code. Show it at each pickup.</p>
                <p className="mt-1 font-mono text-3xl tracking-[0.3em] text-slate-900" aria-label={`Code ${t.pickupOtp.split('').join(' ')}`}>{t.pickupOtp}</p>
              </Card>
            )}
            {t.pickups.length > 0 && (
              <Card>
                <h2 className="text-sm font-medium text-slate-600">Pick up</h2>
                <ul className="mt-2 space-y-3">
                  {t.pickups.map((p, i) => (
                    <li key={p.resourceId} className="flex gap-3">
                      {p.done ? <CircleCheck aria-hidden className="mt-0.5 size-5 text-green-700" /> : <Circle aria-hidden className="mt-0.5 size-5 text-slate-400" />}
                      <div className="min-w-0">
                        <p className="font-medium text-slate-900">
                          {p.organisation?.name ?? `Pickup ${i + 1}`} · {formatQuantity(p.quantity, t.unit)}
                          <span className="sr-only">{p.done ? ' (collected)' : ' (to collect)'}</span>
                        </p>
                        {p.location && <PlaceName point={p.location} inline className="block text-sm text-slate-600" />}
                        {p.organisation?.contact && (
                          <a href={`tel:${p.organisation.contact}`} className="inline-flex min-h-11 items-center gap-1 text-sm text-brand-700">
                            <Phone aria-hidden className="size-4" /> {p.organisation.contact}
                          </a>
                        )}
                        {p.location && !p.done && (
                          <a href={directions(p.location)} target="_blank" rel="noreferrer" className="block text-sm text-brand-700 underline">Directions</a>
                        )}
                      </div>
                    </li>
                  ))}
                </ul>
              </Card>
            )}
            <Card>
              <h2 className="text-sm font-medium text-slate-600">{t.mode === 'SERVICE' ? 'Pick up the passenger' : 'Deliver to'}</h2>
              <PlaceName point={t.dropoff} className="mt-1" />
              <p className="mt-1 text-sm text-slate-600">{t.mode === 'SERVICE' ? t.loadLabel : `The person who asked · ${t.loadLabel}`}</p>
              <a href={directions(t.dropoff)} target="_blank" rel="noreferrer" className="text-sm text-brand-700 underline">Directions</a>
              {t.destination && (
                <>
                  <h2 className="mt-3 text-sm font-medium text-slate-600">Then drive to</h2>
                  <PlaceName point={t.destination} className="mt-1" />
                  <a href={directions(t.destination)} target="_blank" rel="noreferrer" className="text-sm text-brand-700 underline">Directions</a>
                </>
              )}
            </Card>
          </div>
        </div>

        {t.nextAction === 'collect' && (
          <p className="text-sm text-slate-700">At each pickup, the organisation enters your code to hand the supplies over.</p>
        )}
        {t.nextAction === 'start' && (
          <Card>
            <form noValidate className="space-y-3" onSubmit={(e) => {
              e.preventDefault();
              if (code.length === 6) void vm.startTrip.run(code).then((ok) => ok && setCode(''));
            }}>
              <OtpInput label="Passenger's pickup code" value={code} onChange={setCode} hint="Ask the passenger for the 6-digit pickup code shown in their app" />
              <Button type="submit" variant="primary" fullWidth loading={vm.startTrip.pending}>Passenger on board, start trip</Button>
            </form>
          </Card>
        )}
        {t.nextAction === 'deliver' && (
          <Card>
            <form noValidate className="space-y-3" onSubmit={(e) => { e.preventDefault(); if (code.length === 6) void vm.deliver.run(code); }}>
              <OtpInput label={t.mode === 'SERVICE' ? "Passenger's arrival code" : "Code from the person you're delivering to"} value={code} onChange={setCode} hint="Ask them for the 6-digit code shown in their app" />
              <Button type="submit" variant="primary" fullWidth loading={vm.deliver.pending}>Confirm {t.mode === 'SERVICE' ? 'arrival' : 'delivery'}</Button>
            </form>
          </Card>
        )}
        {t.status === 'COMPLETED' && <Alert tone="success">Done. Thank you for helping.</Alert>}
        {t.canAbandon && (
          <button type="button" onClick={() => void leave('ABANDON')} className="min-h-11 text-sm font-medium text-red-700 underline-offset-2 hover:underline">
            Can't continue? Give up this task
          </button>
        )}
      </div>
    </>
  );
}

function directions(p: { lat: number; lng: number }): string {
  return `https://www.openstreetmap.org/directions?to=${p.lat}%2C${p.lng}`;
}

function markers(t: VolunteerTask): MapMarker[] {
  const list: MapMarker[] = t.pickups
    .filter((p) => p.location)
    .map((p, i) => ({ id: p.resourceId, position: p.location!, label: `Pickup ${i + 1}${p.done ? ' (collected)' : ''}`, kind: 'pickup' }));
  list.push({ id: 'dropoff', position: t.dropoff, label: t.mode === 'SERVICE' ? 'Passenger' : 'Drop-off', kind: 'home' });
  if (t.destination) list.push({ id: 'dest', position: t.destination, label: 'Destination', kind: 'destination' });
  return list;
}
