import { Link } from 'react-router';
import { ChevronRight } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { PageHeader } from '../../components/PageHeader';
import { Spinner } from '../../components/Spinner';
import { TypeIcon } from '../../components/TypeIcon';
import type { EmergencyRequest } from '../../models/emergencyRequest';
import { formatWhen } from '../../presentation/format';
import { useMyRequests } from '../../presentation/user/useMyRequests';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function MyRequestsPage() {
  useDocumentTitle('Your requests');
  const { data, error, loading, reload } = useMyRequests();

  return (
    <>
      <PageHeader title="Your requests" />
      {error && <Alert tone="danger" action={<Button variant="ghost" onClick={() => void reload()}>Retry</Button>}>{error}</Alert>}
      {loading && !data && <Spinner label="Loading your requests" />}
      {data?.partial && <Alert tone="warning">Some requests may be missing right now. Check again in a minute.</Alert>}
      {data && data.active.length + data.past.length === 0 && (
        <EmptyState title="No requests yet" body="When you ask for help, you can follow it here." action={<Link to="/help" className="font-medium text-brand-700 underline">Get help</Link>} />
      )}
      {data && data.active.length > 0 && <RequestList heading="Active" requests={data.active} />}
      {data && data.past.length > 0 && <RequestList heading="Past" requests={data.past} />}
    </>
  );
}

function RequestList({ heading, requests }: { heading: string; requests: EmergencyRequest[] }) {
  return (
    <section className="mt-4">
      <h2 className="mb-2 text-sm font-medium text-slate-600">{heading}</h2>
      <ul className="divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white">
        {requests.map((r) => (
          <li key={r.id}>
            <Link to={`/my-requests/${encodeURIComponent(r.id)}`} className="flex min-h-16 items-center gap-3 px-4 py-3 hover:bg-slate-50">
              <TypeIcon type={r.type} className="size-5 text-slate-500" />
              <div className="min-w-0 flex-1">
                <p className="truncate font-medium text-slate-900">{r.title}</p>
                <p className="text-sm text-slate-600">{formatWhen(r.createdAt)}</p>
              </div>
              <Badge tone={r.tone}>{r.statusLabel}</Badge>
              <ChevronRight aria-hidden className="size-4 text-slate-400" />
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
