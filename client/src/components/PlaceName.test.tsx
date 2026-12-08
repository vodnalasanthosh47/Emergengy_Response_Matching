import { render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { geocodingApi } from '../api/geocodingApi';
import { PlaceName } from './PlaceName';

afterEach(() => vi.restoreAllMocks());

describe('PlaceName', () => {
  it('shows the name saved with the point, without a lookup', () => {
    const reverse = vi.spyOn(geocodingApi, 'reverse');
    render(<PlaceName point={{ lat: 13.0035, lng: 77.5709, place: 'Malleshwaram, Bengaluru, Karnataka' }} />);

    expect(screen.getByText('Malleshwaram')).toBeInTheDocument();
    expect(screen.getByText('Bengaluru, Karnataka')).toBeInTheDocument();
    expect(reverse).not.toHaveBeenCalled();
  });

  it('never shows coordinates, even when no name can be found', async () => {
    vi.spyOn(geocodingApi, 'reverse').mockRejectedValue(new Error('geocoder down'));
    render(<PlaceName point={{ lat: 11.1111, lng: 22.2222 }} />);

    expect(screen.getByText('Finding the address…')).toBeInTheDocument();
    expect(await screen.findByText('Location shown on the map')).toBeInTheDocument();
    expect(screen.queryByText(/11\.1111/)).not.toBeInTheDocument();
  });
});
