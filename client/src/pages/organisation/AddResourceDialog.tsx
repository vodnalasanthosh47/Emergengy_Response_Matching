import { Alert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { ChoiceChips } from '../../components/ChoiceChips';
import { Dialog } from '../../components/Dialog';
import { LocationSearchField } from '../../components/LocationSearchField';
import { MedicinePicker } from '../../components/MedicinePicker';
import { PlaceName } from '../../components/PlaceName';
import { SelectField } from '../../components/SelectField';
import { TextField } from '../../components/TextField';
import { TypeIcon } from '../../components/TypeIcon';
import { REQUEST_TYPES, STOCK_TYPE_LIST } from '../../models/requestType';
import { useAddResource } from '../../presentation/organisation/useAddResource';

export function AddResourceDialog({ open, onClose, onAdded }: { open: boolean; onClose: () => void; onAdded: () => void }) {
  const vm = useAddResource(onAdded);
  const info = REQUEST_TYPES[vm.type];
  const close = () => {
    vm.reset();
    onClose();
  };
  return (
    <Dialog open={open} title="Add resource" onClose={close}>
      <form
        noValidate
        className="space-y-5"
        onSubmit={async (e) => {
          e.preventDefault();
          if (await vm.submit()) onClose();
        }}
      >
        {vm.failure && <Alert tone="danger">{vm.failure}</Alert>}
        <ChoiceChips
          legend="Type"
          name="resource-type"
          value={vm.type}
          onChange={vm.setType}
          options={STOCK_TYPE_LIST.map((t) => ({ value: t, label: REQUEST_TYPES[t].label, icon: <TypeIcon type={t} /> }))}
        />
        {vm.type === 'MEDICINE' && (
          <MedicinePicker label="Which medicine or supply?" value={vm.medicine} onChange={vm.setMedicine} error={vm.errors.medicine} />
        )}
        <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,1fr)] gap-3">
          <TextField label={vm.type === 'SHELTER' ? 'Beds' : 'Quantity'} type="number" inputMode="decimal" min={0} value={vm.amount} onChange={(e) => vm.setAmount(e.target.value)} error={vm.errors.amount} />
          <SelectField label="Unit" value={vm.unit} onChange={(e) => vm.setUnit(e.target.value)} options={info.units.map((u) => ({ value: u, label: u }))} />
        </div>
        <ChoiceChips
          legend="Does it move?"
          name="mobile"
          value={vm.mobile ? 'yes' : 'no'}
          onChange={(v) => vm.setMobile(v === 'yes')}
          options={[{ value: 'no', label: 'Fixed site' }, { value: 'yes', label: 'Mobile (truck, van)' }]}
        />
        {vm.atOrgAddress ? (
          <div>
            <p className="mb-1 text-sm font-medium text-slate-800">Where is it?</p>
            <div className="rounded-lg bg-slate-100 p-3 text-sm">
              <p className="text-xs text-slate-600">At your organisation's address</p>
              {vm.orgAddress ? <PlaceName point={vm.orgAddress} /> : <span className="text-slate-600">{vm.orgLoading ? 'Loading…' : 'Not available'}</span>}
            </div>
            {vm.errors.location && <p className="mt-1 text-xs font-medium text-red-700">{vm.errors.location}</p>}
            <button type="button" onClick={() => vm.setElsewhere(true)} className="mt-1 min-h-9 text-sm text-brand-700 underline-offset-2 hover:underline">
              It's at a different address
            </button>
          </div>
        ) : (
          <div>
            <LocationSearchField
              label={vm.mobile ? 'Where is the vehicle now?' : 'Where is it?'}
              value={vm.location}
              onChange={vm.setLocation}
              error={vm.errors.location}
              near={vm.orgAddress}
            />
            {!vm.mobile && (
              <button type="button" onClick={() => vm.setElsewhere(false)} className="min-h-9 text-sm text-brand-700 underline-offset-2 hover:underline">
                Use the organisation's address
              </button>
            )}
          </div>
        )}
        <div className="flex justify-end gap-2">
          <Button onClick={close}>Cancel</Button>
          <Button type="submit" variant="primary" loading={vm.pending}>Add resource</Button>
        </div>
      </form>
    </Dialog>
  );
}
