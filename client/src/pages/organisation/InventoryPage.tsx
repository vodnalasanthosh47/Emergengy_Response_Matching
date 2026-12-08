import { useState } from 'react';
import { PlaceName } from '../../components/PlaceName';
import { Plus } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { PageHeader } from '../../components/PageHeader';
import { SelectField } from '../../components/SelectField';
import { Spinner } from '../../components/Spinner';
import { TypeIcon } from '../../components/TypeIcon';
import { RESOURCE_STATUS_LABEL, type Resource, type ResourceStatus } from '../../models/resource';
import { REQUEST_TYPES, STOCK_TYPE_LIST, type RequestType } from '../../models/requestType';
import { useInventory } from '../../presentation/organisation/useInventory';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';
import { AddResourceDialog } from './AddResourceDialog';

export function InventoryPage() {
  useDocumentTitle('Inventory');
  const vm = useInventory();
  const [adding, setAdding] = useState(false);
  const resources = vm.data?.resources ?? [];

  return (
    <>
      <PageHeader
        title="Your resources"
        subtitle="Stock and shelter space you share. Reserved amounts are held for matched requests."
        actions={<Button variant="primary" icon={<Plus aria-hidden className="size-4" />} onClick={() => setAdding(true)}>Add resource</Button>}
      />
      <div className="mb-4 grid grid-cols-2 gap-3 sm:max-w-md">
        <SelectField
          label="Type"
          value={vm.type}
          onChange={(e) => vm.setType(e.target.value as RequestType | '')}
          options={[{ value: '', label: 'All types' }, ...STOCK_TYPE_LIST.map((t) => ({ value: t, label: REQUEST_TYPES[t].label }))]}
        />
        <SelectField
          label="Status"
          value={vm.status}
          onChange={(e) => vm.setStatus(e.target.value as ResourceStatus | '')}
          options={[{ value: '', label: 'All statuses' }, ...(Object.keys(RESOURCE_STATUS_LABEL) as ResourceStatus[]).map((s) => ({ value: s, label: RESOURCE_STATUS_LABEL[s] }))]}
        />
      </div>
      {vm.error && <Alert tone="danger">{vm.error}</Alert>}
      {vm.setActive.error && <Alert tone="danger">{vm.setActive.error}</Alert>}
      {vm.remove.error && <Alert tone="danger">{vm.remove.error}</Alert>}
      {vm.data?.partial && <Alert tone="warning">Some resources may be missing right now. Check again in a minute.</Alert>}
      {vm.loading && !vm.data && <Spinner label="Loading your resources" />}
      {vm.data && resources.length === 0 && (
        <EmptyState title="Add your first resource" body="Register a warehouse, a water truck or shelter beds so people nearby can be matched with it." />
      )}
      {resources.length > 0 && (
        <>
          {/* Desk screens: a table to scan and compare. */}
          <div className="hidden overflow-hidden rounded-xl border border-slate-200 bg-white md:block">
            <table className="w-full text-left text-sm">
              <caption className="sr-only">Your resources</caption>
              <thead className="bg-slate-50 text-slate-600">
                <tr>
                  <th scope="col" className="px-4 py-3 font-medium">Resource</th>
                  <th scope="col" className="px-4 py-3 font-medium">Available</th>
                  <th scope="col" className="px-4 py-3 font-medium">Reserved</th>
                  <th scope="col" className="px-4 py-3 font-medium">Status</th>
                  <th scope="col" className="px-4 py-3"><span className="sr-only">Actions</span></th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200">
                {resources.map((r) => (
                  <tr key={r.id}>
                    <th scope="row" className="px-4 py-3 font-medium text-slate-900">
                      <span className="inline-flex items-center gap-2"><TypeIcon type={r.type} className="size-4 text-slate-500" />{r.name}</span>
                      <PlaceName point={r.location} inline className="block text-xs font-normal text-slate-600" />
                    </th>
                    <td className="px-4 py-3">{r.availableLabel}</td>
                    <td className="px-4 py-3">{r.reservedLabel}</td>
                    <td className="px-4 py-3"><Badge tone={r.tone}>{r.statusLabel}</Badge></td>
                    <td className="px-4 py-3 text-right"><span className="inline-flex gap-2"><ActiveButton r={r} vm={vm} /><RemoveButton r={r} vm={vm} /></span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {/* Phones: one card per resource. */}
          <ul className="space-y-2 md:hidden">
            {resources.map((r) => (
              <li key={r.id} className="rounded-xl border border-slate-200 bg-white p-4">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <p className="inline-flex items-center gap-2 font-medium text-slate-900"><TypeIcon type={r.type} className="size-4 text-slate-500" />{r.name}</p>
                    <PlaceName point={r.location} inline className="block text-xs text-slate-600" />
                  </div>
                  <Badge tone={r.tone}>{r.statusLabel}</Badge>
                </div>
                <dl className="mt-2 grid grid-cols-2 gap-2 text-sm">
                  <div><dt className="text-slate-600">Available</dt><dd className="font-medium">{r.availableLabel}</dd></div>
                  <div><dt className="text-slate-600">Reserved</dt><dd className="font-medium">{r.reservedLabel}</dd></div>
                </dl>
                <div className="mt-3 flex gap-2"><ActiveButton r={r} vm={vm} /><RemoveButton r={r} vm={vm} /></div>
              </li>
            ))}
          </ul>
        </>
      )}
      <AddResourceDialog open={adding} onClose={() => setAdding(false)} onAdded={() => void vm.reload()} />
    </>
  );
}

function ActiveButton({ r, vm }: { r: Resource; vm: ReturnType<typeof useInventory> }) {
  return (
    <Button variant="secondary" onClick={() => void vm.setActive.run(r.id, !r.isActive)} disabled={vm.setActive.pending} aria-label={`${r.isActive ? 'Deactivate' : 'Activate'} ${r.name}`}>
      {r.isActive ? 'Deactivate' : 'Activate'}
    </Button>
  );
}

/** Only offered when nothing depends on the resource; the server checks again. */
function RemoveButton({ r, vm }: { r: Resource; vm: ReturnType<typeof useInventory> }) {
  if (!r.canRemove) return null;
  return (
    <Button
      variant="danger"
      disabled={vm.remove.pending}
      aria-label={`Remove ${r.name}`}
      onClick={() => {
        if (window.confirm(`Remove ${r.name} from your inventory? It will no longer be offered to anyone. Past handovers stay in your history.`)) {
          void vm.remove.run(r.id);
        }
      }}
    >
      Remove
    </Button>
  );
}
