import { useState } from 'react';
import { Phone } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { EmptyState } from '../../components/EmptyState';
import { OtpInput } from '../../components/OtpInput';
import { PageHeader } from '../../components/PageHeader';
import { Spinner } from '../../components/Spinner';
import type { GuestDto } from '../../api/dto';
import type { Handover, PastHandover } from '../../models/handover';
import { TypeIcon } from '../../components/TypeIcon';
import { formatTimeLeft, formatWhen } from '../../presentation/format';
import { useHandovers } from '../../presentation/organisation/useHandovers';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';
import { errorMessage } from '../../api/http';

export function HandoversPage() {
  useDocumentTitle('Handovers');
  const vm = useHandovers();
  const list = vm.data?.handovers ?? [];
  return (
    <>
      <PageHeader title="Handovers" subtitle="Volunteers collecting supplies, and guests checking in. Confirm each with the code they show you." />
      {vm.error && <Alert tone="danger">{vm.error}</Alert>}
      {vm.data?.partial && <Alert tone="warning">Some handovers may be missing right now. Check again in a minute.</Alert>}
      {vm.loading && !vm.data && <Spinner label="Loading handovers" />}
      {vm.data && (
        <section aria-labelledby="waiting-heading">
          <h2 id="waiting-heading" className="mb-2 text-base font-semibold text-slate-900">Waiting</h2>
          {list.length === 0 && <EmptyState title="Nothing waiting" body="When a request is matched with your stock or beds, it shows up here." />}
          <ul className="grid gap-4 md:grid-cols-2">
            {list.map((h) => (
              <li key={h.key}><HandoverCard h={h} confirm={vm.confirm} /></li>
            ))}
          </ul>
        </section>
      )}
      {vm.data && vm.data.guests.length > 0 && <CurrentGuests guests={vm.data.guests} vm={vm} />}
      {vm.data && vm.data.past.length > 0 && <PastHandovers past={vm.data.past} />}
    </>
  );
}

/** Guests checked in now. Staff check out anyone who left without doing it, so the beds can be used again. */
function CurrentGuests({ guests, vm }: { guests: GuestDto[]; vm: ReturnType<typeof useHandovers> }) {
  return (
    <section aria-labelledby="guests-heading" className="mt-8">
      <h2 id="guests-heading" className="mb-1 text-base font-semibold text-slate-900">Current guests</h2>
      <p className="mb-2 text-sm text-slate-600">If someone has left without checking out, check them out here so their beds can be offered again.</p>
      {vm.checkOut.error && <Alert tone="danger">{vm.checkOut.error}</Alert>}
      <ul className="divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white">
        {guests.map((g) => {
          const who = g.guest?.name ?? 'A guest';
          const beds = `${g.beds} bed${g.beds === 1 ? '' : 's'}`;
          return (
            <li key={g.request_id} className="flex flex-wrap items-center gap-x-3 gap-y-2 px-4 py-3">
              <TypeIcon type="SHELTER" className="size-5 text-slate-500" />
              <div className="min-w-0 flex-1">
                <p className="font-medium text-slate-900">{who} · {beds}</p>
                <p className="text-sm text-slate-600">
                  {g.checkedInAt ? `Checked in ${formatWhen(new Date(g.checkedInAt))}` : 'Checked in'}
                  {g.guest?.contact && <> · <a href={`tel:${g.guest.contact}`} className="text-brand-700">{g.guest.contact}</a></>}
                </p>
              </div>
              <Button
                variant="secondary"
                disabled={vm.checkOut.pending}
                aria-label={`Check out ${who}`}
                onClick={() => {
                  if (window.confirm(`Check out ${who}? Their ${beds} go back to your free beds.`)) void vm.checkOut.run(g.request_id);
                }}
              >
                Check out
              </Button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

function PastHandovers({ past }: { past: PastHandover[] }) {
  return (
    <section aria-labelledby="done-heading" className="mt-8">
      <h2 id="done-heading" className="mb-2 text-base font-semibold text-slate-900">Done</h2>
      <ul className="divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white">
        {past.map((h) => (
          <li key={`${h.requestId}|${h.at.getTime()}`} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-4 py-3">
            <TypeIcon type={h.type} className="size-5 text-slate-500" />
            <div className="min-w-0 flex-1">
              <p className="font-medium text-slate-900">{h.title}</p>
              <p className="text-sm text-slate-600">
                {formatWhen(h.at)}
                {h.volunteer?.name && <> · by {h.volunteer.name}</>}
              </p>
            </div>
            <Badge tone={h.kind === 'CHECKIN' || h.delivered ? 'success' : 'info'}>{h.outcome}</Badge>
          </li>
        ))}
      </ul>
    </section>
  );
}

function HandoverCard({ h, confirm }: { h: Handover; confirm: (h: Handover, code: string) => Promise<void> }) {
  const [code, setCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const submit = async () => {
    if (code.length !== 6) {
      setError('Enter the 6-digit code');
      return;
    }
    setPending(true);
    setError(null);
    try {
      await confirm(h, code); // on success the card leaves the list
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setPending(false);
    }
  };

  return (
    <Card className="h-full">
      <div className="flex items-start justify-between gap-2">
        <h2 className="font-semibold text-slate-900">{h.title}</h2>
        <Badge tone={h.ready ? 'info' : 'warning'}>{h.ready ? 'Ready' : 'Waiting'}</Badge>
      </div>
      <p className="mt-1 text-sm text-slate-600">
        {h.volunteer?.name && <>{h.volunteer.name} · </>}
        {h.matchedAt && <>matched {formatWhen(h.matchedAt)}</>}
        {h.expiresAt && <> · booking lapses {formatTimeLeft(h.expiresAt)}</>}
      </p>
      {h.volunteer?.contact && (
        <a href={`tel:${h.volunteer.contact}`} className="inline-flex min-h-11 items-center gap-1 text-sm text-brand-700">
          <Phone aria-hidden className="size-4" /> {h.volunteer.contact}
        </a>
      )}
      {h.waitingReason ? (
        <p className="mt-3 text-sm text-amber-800">{h.waitingReason}</p>
      ) : (
        <form noValidate className="mt-3 space-y-3" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
          <OtpInput label={h.codeOwner} value={code} onChange={(v) => { setCode(v); setError(null); }} error={error} />
          <Button type="submit" variant="primary" loading={pending}>{h.kind === 'PICKUP' ? 'Confirm pickup' : 'Check in'}</Button>
        </form>
      )}
    </Card>
  );
}
