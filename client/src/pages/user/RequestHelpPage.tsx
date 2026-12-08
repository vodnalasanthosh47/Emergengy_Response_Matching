import { useNavigate } from 'react-router';
import { Alert } from '../../components/Alert';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { ChoiceChips } from '../../components/ChoiceChips';
import { LocationSearchField } from '../../components/LocationSearchField';
import { MedicinePicker } from '../../components/MedicinePicker';
import { PageHeader } from '../../components/PageHeader';
import { SelectField } from '../../components/SelectField';
import { TextField } from '../../components/TextField';
import { Toggle } from '../../components/Toggle';
import { TypeIcon } from '../../components/TypeIcon';
import { REQUEST_TYPE_LIST, REQUEST_TYPES } from '../../models/requestType';
import { setFlashNotice } from '../../presentation/flashNotice';
import { useRequestForm } from '../../presentation/user/useRequestForm';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

const AMOUNT_LABEL = { DELIVERY: 'How much?', DIRECT: 'How many people need a bed?', SERVICE: 'How many passengers?' } as const;

export function RequestHelpPage() {
  useDocumentTitle('Get help');
  const navigate = useNavigate();
  const vm = useRequestForm();
  const info = REQUEST_TYPES[vm.type];

  return (
    <>
      <PageHeader title="What do you need?" subtitle="We'll find the nearest supplies and a volunteer." />
      <Card>
        <form
          noValidate
          className="space-y-5"
          onSubmit={async (e) => {
            e.preventDefault();
            const id = await vm.submit();
            if (!id) return;
            setFlashNotice("Request sent. We're looking for help now.");
            navigate(`/my-requests/${encodeURIComponent(id)}`);
          }}
        >
          {vm.failure && <Alert tone="danger">{vm.failure}</Alert>}
          <ChoiceChips
            legend="Type of help"
            name="type"
            value={vm.type}
            onChange={vm.setType}
            options={REQUEST_TYPE_LIST.map((t) => ({ value: t, label: REQUEST_TYPES[t].label, icon: <TypeIcon type={t} /> }))}
          />
          {vm.type === 'MEDICINE' && (
            <MedicinePicker label="Which medicine?" value={vm.medicine} onChange={vm.setMedicine} error={vm.errors.medicine} />
          )}
          <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,1fr)] gap-3">
            <TextField
              label={AMOUNT_LABEL[info.mode]}
              type="number"
              inputMode={info.countable ? 'numeric' : 'decimal'}
              min={0}
              step={info.countable ? 1 : 'any'}
              value={vm.amount}
              onChange={(e) => vm.setAmount(e.target.value)}
              error={vm.errors.amount}
            />
            {info.units.length > 1 ? (
              <SelectField label="Unit" value={vm.unit} onChange={(e) => vm.setUnit(e.target.value)} options={info.units.map((u) => ({ value: u, label: u }))} />
            ) : (
              <div>
                <span className="mb-1 block text-sm font-medium text-slate-800">Unit</span>
                <span className="flex min-h-11 items-center text-sm text-slate-700">{info.units[0]}</span>
              </div>
            )}
          </div>
          <LocationSearchField
            label="Where are you?"
            value={vm.location}
            onChange={vm.setLocation}
            error={vm.errors.location}
            myAddress={vm.myAddress}
            near={vm.myAddress}
          />
          {vm.type === 'SHELTER' && (
            <Toggle
              label="I need a ride to the shelter"
              description="Once a bed is held, we'll find a driver to take you (and everyone with you) there."
              checked={vm.needsRide}
              onChange={vm.setNeedsRide}
            />
          )}
          {vm.needsDestination && (
            <LocationSearchField
              label="Where do you need to go?"
              value={vm.destination}
              onChange={vm.setDestination}
              error={vm.errors.destination}
              near={vm.location}
              allowCurrentLocation={false}
              placeholder="Search for the destination"
            />
          )}
          <div>
            <label htmlFor="note" className="mb-1 block text-sm font-medium text-slate-800">Details (optional)</label>
            <textarea
              id="note"
              rows={3}
              maxLength={500}
              value={vm.note}
              onChange={(e) => vm.setNote(e.target.value)}
              placeholder="Landmark, floor, anyone needing special care"
              className="block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-base sm:text-sm"
            />
          </div>
          <Button type="submit" variant="primary" fullWidth loading={vm.pending}>Send request</Button>
        </form>
      </Card>
    </>
  );
}
