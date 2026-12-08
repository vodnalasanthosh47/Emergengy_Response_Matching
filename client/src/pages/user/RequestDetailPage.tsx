import { Link, useParams } from 'react-router';
import { PlaceName } from '../../components/PlaceName';
import { ChevronRight, Phone } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { MapView, type MapMarker } from '../../components/MapView';
import { PageHeader } from '../../components/PageHeader';
import { ProgressSteps } from '../../components/ProgressSteps';
import { Spinner } from '../../components/Spinner';
import type { EmergencyRequest } from '../../models/emergencyRequest';
import { distanceKm, formatDistance } from '../../models/geo';
import type { LivePosition } from '../../services/trackingService';
import { formatWhen } from '../../presentation/format';
import { useRequestDetail } from '../../presentation/user/useRequestDetail';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function RequestDetailPage() {
  const id = decodeURIComponent(useParams().id ?? '');
  const vm = useRequestDetail(id);
  useDocumentTitle(vm.data?.title ?? 'Request');
  const back = { to: '/my-requests', label: 'Your requests' };

  if (vm.loading && !vm.data) return <><PageHeader title="Request" back={back} /><Spinner label="Loading the request" /></>;
  if (!vm.data) return <><PageHeader title="Request" back={back} /><Alert tone="danger">{vm.error ?? 'This request could not be loaded.'}</Alert></>;
  const r = vm.data;

  return (
    <>
      <PageHeader title={r.title} subtitle={`Asked ${formatWhen(r.createdAt)}`} back={back} actions={<Badge tone={r.tone}>{r.statusLabel}</Badge>} />
      <div className="space-y-4">
        {vm.error && <Alert tone="warning">Couldn't refresh: {vm.error}</Alert>}
        {r.overdue && <Alert tone="warning">The delivery is running late. The volunteer has been reminded.</Alert>}
        <ProgressSteps steps={r.progress} />
        <StatusExplainer r={r} />

        <div className="grid gap-4 md:grid-cols-2">
          <MapView label="Map of your request" markers={markers(r, vm.live)} className="h-56 md:h-full md:min-h-64" />
          <div className="space-y-4">
            <Card>
              {r.shelter ? (
                <>
                  <h2 className="text-sm font-medium text-slate-600">{r.canCheckOut ? 'Staying at' : r.checkedOutAt ? 'Stayed at' : 'Your bed is at'}</h2>
                  <PlaceName point={r.shelter} className="mt-1" />
                </>
              ) : (
                <>
                  <h2 className="text-sm font-medium text-slate-600">{r.mode === 'DIRECT' ? 'Searching near' : 'Your location'}</h2>
                  <PlaceName point={r.location} className="mt-1" />
                </>
              )}
              {r.destination && (
                <>
                  <h2 className="mt-3 text-sm font-medium text-slate-600">Going to</h2>
                  <PlaceName point={r.destination} className="mt-1" />
                </>
              )}
            </Card>
            {r.needsRide && (
              <Card>
                <h2 className="text-sm font-medium text-slate-600">Your ride to the shelter</h2>
                {vm.ride ? (
                  <Link to={`/my-requests/${encodeURIComponent(vm.ride.id)}`} className="mt-1 flex min-h-11 items-center justify-between gap-2 font-medium text-slate-900">
                    <span>{rideLine(vm.ride)}</span>
                    <Badge tone={vm.ride.tone}>{vm.ride.statusLabel}</Badge>
                  </Link>
                ) : (
                  <p className="mt-1 text-sm text-slate-700">
                    {r.status === 'MATCHED' ? 'Finding a driver now…' : "We'll find a driver as soon as a bed is held."}
                  </p>
                )}
              </Card>
            )}
            {r.bookingRequestId && (
              <Card>
                <Link to={`/my-requests/${encodeURIComponent(r.bookingRequestId)}`} className="flex min-h-11 items-center justify-between font-medium text-brand-700">
                  This ride takes you to your shelter booking <ChevronRight aria-hidden className="size-4" />
                </Link>
              </Card>
            )}
            {r.volunteer && (
              <Card>
                <h2 className="text-sm font-medium text-slate-600">{r.mode === 'SERVICE' ? 'Your driver' : 'Your volunteer'}</h2>
                <p className="mt-1 text-lg font-semibold text-slate-900">{r.volunteer.name}</p>
                {r.volunteer.contact && (
                  <a href={`tel:${r.volunteer.contact}`} className="mt-1 inline-flex min-h-11 items-center gap-2 text-sm font-medium text-brand-700">
                    <Phone aria-hidden className="size-4" /> {r.volunteer.contact}
                  </a>
                )}
                {r.pickupsTotal > 0 && <p className="text-sm text-slate-600">{r.pickupsDone} of {r.pickupsTotal} pickups done</p>}
                {vm.live && <p className="text-sm text-slate-600">{formatDistance(distanceKm(vm.live, r.location))} away</p>}
              </Card>
            )}
            {r.codeToShow && (
              <Card className="bg-slate-100 text-center">
                <p className="text-sm text-slate-700">{r.codeToShow.hint}</p>
                <p className="mt-1 font-mono text-3xl tracking-[0.3em] text-slate-900" aria-label={`Code ${r.codeToShow.code.split('').join(' ')}`}>
                  {r.codeToShow.code}
                </p>
              </Card>
            )}
          </div>
        </div>

        {(vm.cancel.error || vm.retry.error || vm.checkout.error) && <Alert tone="danger">{vm.cancel.error ?? vm.retry.error ?? vm.checkout.error}</Alert>}
        <div className="flex flex-wrap gap-2">
          {r.canRetry && <Button variant="primary" loading={vm.retry.pending} onClick={() => void vm.retry.run()}>Search again</Button>}
          {r.canCheckOut && (
            <Button
              variant="secondary"
              loading={vm.checkout.pending}
              onClick={() => {
                const beds = r.quantity === 1 ? 'your bed' : `your ${r.quantity} beds`;
                if (window.confirm(`Leaving the shelter? This gives ${beds} back so someone else can use them.`)) void vm.checkout.run();
              }}
            >
              Leave shelter and release {r.quantity === 1 ? 'bed' : 'beds'}
            </Button>
          )}
          {r.canCancel && (
            <Button
              variant="danger"
              loading={vm.cancel.pending}
              onClick={() => {
                if (window.confirm('Cancel this request? Any reserved supplies are released.')) void vm.cancel.run();
              }}
            >
              Cancel request
            </Button>
          )}
        </div>
      </div>
    </>
  );
}

/** One line on a booking's ride, in the passenger's terms. */
function rideLine(ride: EmergencyRequest): string {
  if (ride.isSearching) return 'Looking for a driver';
  if (ride.status === 'MATCHED') return 'A driver has been asked';
  if (ride.status === 'ACCEPTED') return 'Your driver is on the way. Open for your pickup code';
  if (ride.status === 'IN_TRANSIT') return "You're on your way to the shelter";
  if (ride.status === 'COMPLETED') return 'You arrived at the shelter';
  if (ride.status === 'UNFULFILLED') return 'No driver found. You can still go yourself';
  return 'Ride cancelled. Your bed is still held';
}

function StatusExplainer({ r }: { r: EmergencyRequest }) {
  const text = (() => {
    if (r.isSearching) return "We're looking for supplies and a volunteer near you. We search a wider area the longer it takes.";
    if (r.status === 'MATCHED' && r.mode === 'DIRECT') {
      return r.needsRide ? 'A bed is held for you. A driver will take you there; show your code when you arrive.' : 'A bed is held for you. Go to the shelter and show your code.';
    }
    if (r.status === 'MATCHED') return 'A volunteer has been asked to help. Waiting for them to accept.';
    if (r.status === 'ACCEPTED') return r.mode === 'SERVICE' ? 'Your driver is on the way to pick you up.' : 'The volunteer is collecting your supplies.';
    if (r.status === 'IN_TRANSIT') return r.mode === 'SERVICE' ? "You're on your way." : 'Your supplies are on the way.';
    if (r.status === 'UNFULFILLED') return "We couldn't find help within 2 hours. You can search again.";
    if (r.canCheckOut) return "You're checked in. When you leave, release your bed so someone else can have it.";
    if (r.mode === 'DIRECT' && r.checkedOutAt) return 'You checked out and your bed went back to the shelter.';
    return null;
  })();
  return text ? <p className="text-sm text-slate-700">{text}</p> : null;
}

function markers(r: EmergencyRequest, live: LivePosition | null): MapMarker[] {
  const list: MapMarker[] = [{ id: 'me', position: r.location, label: 'You', kind: 'home' }];
  if (r.destination) list.push({ id: 'dest', position: r.destination, label: 'Destination', kind: 'destination' });
  if (r.shelter) list.push({ id: 'shelter', position: r.shelter, label: 'Your shelter', kind: 'destination' });
  if (live) list.push({ id: 'vol', position: live, label: 'Volunteer (live)', kind: 'volunteer' });
  return list;
}
