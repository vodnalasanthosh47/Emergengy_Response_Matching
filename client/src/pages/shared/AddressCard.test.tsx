import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { geocodingApi } from '../../api/geocodingApi';
import { AddressCard } from './AddressCard';

vi.mock('../../components/MapView', () => ({ MapView: () => <div>map</div> }));

describe('AddressCard', () => {
  it('changes the address to a chosen place', async () => {
    const user = userEvent.setup();
    vi.spyOn(geocodingApi, 'reverse').mockResolvedValue(null);
    vi.spyOn(geocodingApi, 'search').mockResolvedValue([
      { geometry: { coordinates: [77.6245, 12.9352] }, properties: { name: 'Koramangala', city: 'Bengaluru' } },
    ]);
    const save = vi.fn().mockResolvedValue(true);
    render(<AddressCard address={{ lat: 12.84, lng: 77.66 }} save={save} saving={false} error={null} />);

    await user.click(screen.getByRole('button', { name: 'Change address' }));
    await user.click(screen.getByRole('button', { name: 'Save address' }));
    expect(save).not.toHaveBeenCalled(); // nothing chosen yet
    expect(screen.getByRole('combobox', { name: 'New address' })).toHaveAccessibleDescription('Choose the new address from the suggestions');

    await user.type(screen.getByRole('combobox', { name: 'New address' }), 'kora');
    await user.click(await screen.findByRole('option', { name: /Koramangala/ }));
    await user.click(screen.getByRole('button', { name: 'Save address' }));

    expect(save).toHaveBeenCalledWith(expect.objectContaining({ lat: 12.9352, lng: 77.6245, label: 'Koramangala, Bengaluru' }));
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument(); // back to showing the address
  });

  it('offers to add an address when there is none', () => {
    render(<AddressCard address={null} save={vi.fn()} saving={false} error={null} />);
    expect(screen.getByText('No address yet')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add address' })).toBeInTheDocument();
  });
});
