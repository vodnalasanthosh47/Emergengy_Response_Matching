import { useParams } from 'react-router';
import { PlaceName } from '../../components/PlaceName';
import { Phone } from 'lucide-react';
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
              <h2 className="text-sm font-medium text-slate-600">{r.mode === 'DIRECT' ? 'Searching near' : 'Your location'}</h2>
              <PlaceName point={r.location} className="mt-1" />
              {r.destination && (
                <>
                  <h2 className="mt-3 text-sm font-medium text-slate-600">Going to</h2>
                  <PlaceName point={r.destination} className="mt-1" />
                </>
              )}
            </Card>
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
            {r.showsDeliveryCode && (
              <Card className="bg-slate-100 text-center">
                <p className="text-sm text-slate-700">{r.codeHint}</p>
                <p className="mt-1 font-mono text-3xl tracking-[0.3em] text-slate-900" aria-label={`Code ${r.deliveryOtp!.split('').join(' ')}`}>
                  {r.deliveryOtp}
                </p>
              </Card>
            )}
          </div>
        </div>

        {(vm.cancel.error || vm.retry.error) && <Alert tone="danger">{vm.cancel.error ?? vm.retry.error}</Alert>}
        <div className="flex flex-wrap gap-2">
          {r.canRetry && <Button variant="primary" loading={vm.retry.pending} onClick={() => void vm.retry.run()}>Search again</Button>}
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

function StatusExplainer({ r }: { r: EmergencyRequest }) {
  const text = (() => {
    if (r.isSearching) return "We're looking for supplies and a volunteer near you. We search a wider area the longer it takes.";
    if (r.status === 'MATCHED') return r.mode === 'DIRECT' ? 'A bed is held for you. Go to the shelter and show your code.' : 'A volunteer has been asked to help. Waiting for them to accept.';
    if (r.status === 'ACCEPTED') return r.mode === 'SERVICE' ? 'Your driver is on the way to pick you up.' : 'The volunteer is collecting your supplies.';
    if (r.status === 'IN_TRANSIT') return r.mode === 'SERVICE' ? "You're on your way." : 'Your supplies are on the way.';
    if (r.status === 'UNFULFILLED') return "We couldn't find help within 2 hours. You can search again.";
    return null;
  })();
  return text ? <p className="text-sm text-slate-700">{text}</p> : null;
}

function markers(r: EmergencyRequest, live: LivePosition | null): MapMarker[] {
  const list: MapMarker[] = [{ id: 'me', position: r.location, label: 'You', kind: 'home' }];
  if (r.destination) list.push({ id: 'dest', position: r.destination, label: 'Destination', kind: 'destination' });
  if (live) list.push({ id: 'vol', position: live, label: 'Volunteer (live)', kind: 'volunteer' });
  return list;
}
