import { Link } from 'react-router';
import { ChevronRight } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { Countdown } from '../../components/Countdown';
import { EmptyState } from '../../components/EmptyState';
import { PageHeader } from '../../components/PageHeader';
import { Spinner } from '../../components/Spinner';
import { Stat } from '../../components/Stat';
import { Toggle } from '../../components/Toggle';
import { TypeIcon } from '../../components/TypeIcon';
import { formatWhen } from '../../presentation/format';
import { useVolunteerHome } from '../../presentation/volunteer/useVolunteerHome';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function VolunteerHomePage() {
  useDocumentTitle('Home');
  const { data, error, loading, reload, setDuty } = useVolunteerHome();

  if (loading && !data) return <Spinner label="Loading your tasks" />;
  if (!data) return <Alert tone="danger" action={<Button variant="ghost" onClick={() => void reload()}>Retry</Button>}>{error}</Alert>;
  const { account, tasks, past } = data;

  return (
    <>
      <PageHeader title={`Hi, ${account.name.split(' ')[0]}`} />
      <div className="space-y-4">
        <Card>
          <Toggle
            label={account.onDuty ? 'On duty' : 'Off duty'}
            description={account.onDuty ? 'You can get new tasks. Your location is shared every minute.' : "You won't get new tasks. Tasks in progress carry on."}
            checked={account.onDuty}
            disabled={setDuty.pending}
            onChange={(on) => void setDuty.run(on)}
          />
          {setDuty.error && <p className="mt-2 text-sm font-medium text-red-700" role="alert">{setDuty.error}</p>}
        </Card>
        <div className="grid grid-cols-3 gap-2 sm:gap-3">
          <Stat label="Free capacity" value={`${account.freeCapacity ?? 0} kg`} />
          <Stat label="Seats" value={String(account.transportSeats ?? 0)} />
          <Stat label="Completed runs" value={String(account.successfulRuns)} />
        </div>

        <section>
          <h2 className="mb-2 text-base font-semibold text-slate-900">Your tasks</h2>
          {tasks.length === 0 ? (
            <EmptyState title="No tasks right now" body={account.onDuty ? "We'll let you know as soon as someone nearby needs help." : 'Go on duty to start getting tasks.'} />
          ) : (
            <ul className="space-y-2">
              {tasks.map((t) => (
                <li key={t.id}>
                  <Link
                    to={`/volunteer/tasks/${encodeURIComponent(t.id)}`}
                    className={`flex min-h-16 items-center gap-3 rounded-xl border bg-white px-4 py-3 hover:bg-slate-50 ${t.isOffer ? 'border-amber-400 ring-1 ring-amber-400' : 'border-slate-200'}`}
                  >
                    <TypeIcon type={t.type} className="size-5 text-slate-500" />
                    <div className="min-w-0 flex-1">
                      <p className="truncate font-medium text-slate-900">{t.title}</p>
                      <p className="text-sm text-slate-600">
                        {t.offerExpiresAt ? <Countdown until={t.offerExpiresAt} className="font-medium text-amber-800" /> : `${t.pickups.length} pickup${t.pickups.length === 1 ? '' : 's'} · ${t.loadLabel}`}
                      </p>
                    </div>
                    <Badge tone={t.tone}>{t.statusLabel}</Badge>
                    <ChevronRight aria-hidden className="size-4 text-slate-400" />
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </section>

        {past.length > 0 && (
          <section aria-labelledby="past-heading">
            <h2 id="past-heading" className="mb-2 text-base font-semibold text-slate-900">Past tasks</h2>
            <ul className="divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white">
              {past.map((t) => (
                <li key={t.id}>
                  <Link to={`/volunteer/tasks/${encodeURIComponent(t.id)}`} className="flex min-h-14 items-center gap-3 px-4 py-3 hover:bg-slate-50">
                    <TypeIcon type={t.type} className="size-5 text-slate-500" />
                    <div className="min-w-0 flex-1">
                      <p className="truncate font-medium text-slate-900">{t.title}</p>
                      {t.endedAt && <p className="text-sm text-slate-600">{formatWhen(t.endedAt)}</p>}
                    </div>
                    <Badge tone={t.tone}>{t.statusLabel}</Badge>
                    <ChevronRight aria-hidden className="size-4 text-slate-400" />
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    </>
  );
}
