import { render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { tasksApi } from '../../api/tasksApi';
import { requestDto } from '../../test/fixtures';
import { PastTasksPage } from './PastTasksPage';

afterEach(() => vi.restoreAllMocks());

const page = () => render(<MemoryRouter><PastTasksPage /></MemoryRouter>);

describe('PastTasksPage', () => {
  it('lists finished tasks newest first, by place name, with a count of completed ones', async () => {
    vi.spyOn(tasksApi, 'history').mockResolvedValue([
      requestDto({ request_id: 'request:a:old', status: 'COMPLETED', completedAt: '2026-11-18T10:00:00Z',
        location: { lat: 12.97, lng: 77.59, place: 'Koramangala, Bengaluru' } }),
      requestDto({ request_id: 'request:a:new', status: 'COMPLETED', completedAt: '2026-11-20T10:00:00Z', type: 'MEDICINE',
        itemName: 'ORS sachet (WHO low-osmolarity)', quantityRequired: 10, measuringMetric: 'units',
        location: { lat: 13.0, lng: 77.57, place: 'Malleshwaram, Bengaluru' } }),
      requestDto({ request_id: 'request:a:off', status: 'CANCELLED', cancelledAt: '2026-11-19T10:00:00Z',
        location: { lat: 12.9, lng: 77.6, place: 'HSR Layout, Bengaluru' } }),
    ]);
    page();

    const items = await screen.findAllByRole('listitem');
    expect(items.map((li) => within(li).getByText(/Bengaluru/).textContent)).toEqual([
      'Malleshwaram, Bengaluru', 'HSR Layout, Bengaluru', 'Koramangala, Bengaluru',
    ]);
    expect(within(items[0]!).getByText('ORS sachet (WHO low-osmolarity) · 10 units')).toBeInTheDocument();
    expect(within(items[1]!).getByText('Cancelled')).toBeInTheDocument();
    expect(screen.getByText('2 completed tasks')).toBeInTheDocument();
  });

  it('says so when there is nothing yet', async () => {
    vi.spyOn(tasksApi, 'history').mockResolvedValue([]);
    page();
    expect(await screen.findByText('Nothing here yet')).toBeInTheDocument();
  });
});
