import { Link } from 'react-router';
import { ChevronRight } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { PageHeader } from '../../components/PageHeader';
import { PlaceName } from '../../components/PlaceName';
import { Spinner } from '../../components/Spinner';
import { TypeIcon } from '../../components/TypeIcon';
import { formatWhen } from '../../presentation/format';
import { usePastTasks } from '../../presentation/volunteer/usePastTasks';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function PastTasksPage() {
  useDocumentTitle('History');
  const { data, error, loading, reload } = usePastTasks();

  return (
    <>
      <PageHeader
        title="History"
        subtitle={data && data.past.length > 0 ? `${data.completed} completed ${data.completed === 1 ? 'task' : 'tasks'}` : undefined}
      />
      {error && <Alert tone="danger" action={<Button variant="ghost" onClick={() => void reload()}>Retry</Button>}>{error}</Alert>}
      {loading && !data && <Spinner label="Loading your past tasks" />}
      {data && data.past.length === 0 && (
        <EmptyState title="Nothing here yet" body="Deliveries and rides you finish will be listed here." />
      )}
      {data && data.past.length > 0 && (
        <ul className="divide-y divide-slate-200 overflow-hidden rounded-xl border border-slate-200 bg-white">
          {data.past.map((t) => (
            <li key={t.id}>
              <Link to={`/volunteer/tasks/${encodeURIComponent(t.id)}`} className="flex min-h-16 items-center gap-3 px-4 py-3 hover:bg-slate-50">
                <TypeIcon type={t.type} className="size-5 shrink-0 text-slate-500" />
                <div className="min-w-0 flex-1">
                  <p className="truncate font-medium text-slate-900">{t.title}</p>
                  <PlaceName point={t.destination ?? t.dropoff} inline className="block truncate text-sm text-slate-600" />
                  {t.endedAt && <p className="text-xs text-slate-500">{formatWhen(t.endedAt)}</p>}
                </div>
                <Badge tone={t.tone}>{t.statusLabel}</Badge>
                <ChevronRight aria-hidden className="size-4 shrink-0 text-slate-400" />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
