import { useState } from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { geocodingApi } from '../api/geocodingApi';
import type { ChosenPlace } from '../models/place';
import { LocationSearchField } from './LocationSearchField';

vi.mock('./MapView', () => ({ MapView: () => <div>map</div> }));

const KORAMANGALA = { geometry: { coordinates: [77.6245, 12.9352] as [number, number] }, properties: { name: 'Koramangala', city: 'Bengaluru' } };
const KR_PURAM = { geometry: { coordinates: [77.6974, 13.0075] as [number, number] }, properties: { name: 'KR Puram', city: 'Bengaluru' } };

/** The field inside a form that shows what it was given, like the real screens. */
function Harness({ onChange }: { onChange?: (p: ChosenPlace | null) => void }) {
  const [value, setValue] = useState<ChosenPlace | null>(null);
  return (
    <>
      <LocationSearchField label="Where are you?" value={value} onChange={(p) => { setValue(p); onChange?.(p); }} />
      <output>{value ? `${value.lat},${value.lng} ${value.label}` : 'nothing chosen'}</output>
    </>
  );
}

afterEach(() => vi.restoreAllMocks());

describe('LocationSearchField', () => {
  it('suggests places as you type and stores the chosen point with its name', async () => {
    const user = userEvent.setup();
    const search = vi.spyOn(geocodingApi, 'search').mockResolvedValue([KORAMANGALA, KR_PURAM]);
    render(<Harness />);

    await user.type(screen.getByRole('combobox', { name: 'Where are you?' }), 'kor');
    await user.click(await screen.findByRole('option', { name: /Koramangala/ }));

    expect(search).toHaveBeenCalledTimes(1); // once, after typing paused
    expect(screen.getByRole('combobox')).toHaveValue('Koramangala, Bengaluru');
    expect(screen.getByText('12.9352,77.6245 Koramangala, Bengaluru')).toBeInTheDocument();
  });

  it('works from the keyboard and forgets the choice when the text is edited', async () => {
    const user = userEvent.setup();
    vi.spyOn(geocodingApi, 'search').mockResolvedValue([KORAMANGALA, KR_PURAM]);
    render(<Harness />);
    const box = screen.getByRole('combobox');

    await user.type(box, 'bengaluru');
    await screen.findByRole('option', { name: /KR Puram/ });
    await user.keyboard('{ArrowDown}{ArrowDown}{Enter}');
    expect(screen.getByText(/KR Puram, Bengaluru/, { selector: 'output' })).toBeInTheDocument();

    await user.type(box, 'x');
    expect(screen.getByText('nothing chosen')).toBeInTheDocument();
  });

  it('fills the field with the name of the current location', async () => {
    const user = userEvent.setup();
    vi.stubGlobal('navigator', {
      ...navigator,
      geolocation: { getCurrentPosition: (ok: PositionCallback) => ok({ coords: { latitude: 12.8436, longitude: 77.6634 } } as GeolocationPosition) },
    });
    vi.spyOn(geocodingApi, 'reverse').mockResolvedValue({
      geometry: { coordinates: [77.6634, 12.8436] }, properties: { name: 'New Hostel', locality: 'Electronics City Phase 1' },
    });
    render(<Harness />);

    await user.click(screen.getByRole('button', { name: /current/i }));

    await waitFor(() => expect(screen.getByRole('combobox')).toHaveValue('New Hostel, Electronics City Phase 1'));
    expect(screen.getByText('12.8436,77.6634 New Hostel, Electronics City Phase 1')).toBeInTheDocument();
    vi.unstubAllGlobals();
  });

  it('offers the account address as "Use my address"', async () => {
    const user = userEvent.setup();
    vi.spyOn(geocodingApi, 'reverse').mockResolvedValue({
      geometry: { coordinates: [77.6245, 12.9352] }, properties: { name: 'Koramangala', city: 'Bengaluru' },
    });
    function WithAddress() {
      const [value, setValue] = useState<ChosenPlace | null>(null);
      return (
        <>
          <LocationSearchField label="Where are you?" value={value} onChange={setValue} myAddress={{ lat: 12.9352, lng: 77.6245 }} />
          <output>{value ? `${value.lat},${value.lng} ${value.label}` : 'nothing chosen'}</output>
        </>
      );
    }
    render(<WithAddress />);

    await user.click(screen.getByRole('button', { name: 'Use my address' }));

    await waitFor(() => expect(screen.getByRole('combobox')).toHaveValue('Koramangala, Bengaluru'));
    expect(screen.getByText('12.9352,77.6245 Koramangala, Bengaluru')).toBeInTheDocument();
  });

  it('has no "Use my address" without a saved address', () => {
    render(<Harness />);
    expect(screen.queryByRole('button', { name: 'Use my address' })).not.toBeInTheDocument();
  });

  it('does not search for fewer than 3 characters', async () => {
    const user = userEvent.setup();
    const search = vi.spyOn(geocodingApi, 'search').mockResolvedValue([KORAMANGALA]);
    render(<Harness />);
    await user.type(screen.getByRole('combobox'), 'ko');
    await new Promise((r) => setTimeout(r, 450));
    expect(search).not.toHaveBeenCalled();
  });
});
