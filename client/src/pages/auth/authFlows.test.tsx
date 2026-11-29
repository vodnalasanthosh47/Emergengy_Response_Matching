import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { authApi } from '../../api/authApi';
import { ApiError } from '../../api/http';
import { sessionService } from '../../services/sessionService';
import { fakeToken, IN_A_DAY } from '../../test/fixtures';
import { renderApp } from '../../test/renderApp';

vi.mock('../../components/MapView', () => ({ MapView: () => <div>map</div> }));

afterEach(() => {
  vi.restoreAllMocks();
  sessionService.signOut();
});

const tokenFor = (role: string) => fakeToken({ sub: `${role}:ab12cd34:1`, role, tv: 1, exp: IN_A_DAY });

describe('sign-in screens', () => {
  it('goes from "who are you" to the matching login form', async () => {
    const user = userEvent.setup();
    const router = renderApp('/');
    await user.click(screen.getByRole('radio', { name: /volunteer/i }));
    await user.click(screen.getByRole('button', { name: 'Continue' }));
    expect(router.state.location.pathname).toBe('/login/volunteer');
    expect(screen.getByRole('heading', { name: 'Log in' })).toBeInTheDocument();
  });

  it('checks the fields before calling the server', async () => {
    const user = userEvent.setup();
    const login = vi.spyOn(authApi, 'login');
    renderApp('/login/user');
    await user.click(screen.getByRole('button', { name: 'Log in' }));
    expect(screen.getByLabelText('Email')).toHaveAccessibleDescription('Enter your email');
    expect(login).not.toHaveBeenCalled();
  });

  it("shows the server's message when login fails", async () => {
    const user = userEvent.setup();
    vi.spyOn(authApi, 'login').mockRejectedValue(new ApiError(401, 'Invalid email or password'));
    renderApp('/login/user');
    await user.type(screen.getByLabelText('Email'), 'asha@example.com');
    await user.type(screen.getByLabelText('Password'), 'wrong pass');
    await user.click(screen.getByRole('button', { name: 'Log in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid email or password');
  });

  it("sends people to their own account's app, saying so", async () => {
    const user = userEvent.setup();
    vi.spyOn(authApi, 'login').mockResolvedValue({ id: 'organisation:ab12cd34:1', token: tokenFor('organisation') });
    vi.stubGlobal('fetch', vi.fn().mockImplementation(async () => new Response(JSON.stringify({ resources: [], partial: false, truncated: false }))));
    const router = renderApp('/login/user');
    await user.type(screen.getByLabelText('Email'), 'relief@example.org');
    await user.type(screen.getByLabelText('Password'), 'correct horse');
    await user.click(screen.getByRole('button', { name: 'Log in' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/org/inventory'));
    expect(await screen.findByText(/this account belongs to an organisation/i)).toBeInTheDocument();
    vi.unstubAllGlobals();
  });
});

describe('registration', () => {
  it('asks every kind of account for an address, and requires it', async () => {
    const user = userEvent.setup();
    const register = vi.spyOn(authApi, 'register');
    renderApp('/register/user');

    expect(screen.getByRole('combobox', { name: 'Address' })).toBeInTheDocument();
    await user.type(screen.getByLabelText('Full name'), 'Asha Rao');
    await user.type(screen.getByLabelText('Email'), 'asha@example.com');
    await user.type(screen.getByLabelText('Phone'), '+91 98450 00000');
    await user.type(screen.getByLabelText('Password'), 'correct horse');
    await user.click(screen.getByRole('button', { name: 'Create account' }));

    expect(screen.getByRole('combobox', { name: 'Address' })).toHaveAccessibleDescription('Enter your address');
    expect(register).not.toHaveBeenCalled();
  });
});

describe('forgot password', () => {
  it('walks through email, code and new password, then signs in', async () => {
    const user = userEvent.setup();
    const forgot = vi.spyOn(authApi, 'forgotPassword').mockResolvedValue(undefined);
    const verify = vi.spyOn(authApi, 'verifyResetCode').mockResolvedValue({ resetToken: 'reset-tok' });
    const reset = vi.spyOn(authApi, 'resetPassword').mockResolvedValue({ id: 'user:ab12cd34:1', token: tokenFor('user') });
    const router = renderApp('/forgot-password');

    await user.type(screen.getByLabelText('Email'), 'asha@example.com');
    await user.click(screen.getByRole('button', { name: 'Send code' }));
    expect(forgot).toHaveBeenCalledWith('asha@example.com');
    expect(await screen.findByRole('heading', { name: 'Check your email' })).toBeInTheDocument();
    expect(screen.getByText(/a•••@example.com/)).toBeInTheDocument();
    expect(screen.getByText(/new code in 60 s/)).toBeInTheDocument();

    await user.type(screen.getByLabelText('6-digit code'), '48a1592');
    expect(screen.getByLabelText('6-digit code')).toHaveValue('481592');
    await user.click(screen.getByRole('button', { name: 'Verify' }));
    expect(verify).toHaveBeenCalledWith('asha@example.com', '481592');

    await screen.findByRole('heading', { name: 'Set a new password' });
    await user.type(screen.getByLabelText('New password'), 'new secret pass');
    await user.type(screen.getByLabelText('Confirm password'), 'new secret pas');
    await user.click(screen.getByRole('button', { name: 'Save and log in' }));
    expect(screen.getByLabelText('Confirm password')).toHaveAccessibleDescription("The passwords don't match");
    expect(reset).not.toHaveBeenCalled();

    await user.type(screen.getByLabelText('Confirm password'), 's');
    vi.stubGlobal('fetch', vi.fn().mockImplementation(async () => new Response('{}')));
    await user.click(screen.getByRole('button', { name: 'Save and log in' }));
    expect(reset).toHaveBeenCalledWith('reset-tok', 'new secret pass');
    await waitFor(() => expect(router.state.location.pathname).toBe('/help'));
    expect(sessionService.session?.role).toBe('user');
    vi.unstubAllGlobals();
  });

  it('shows a wrong code and stays on the code step', async () => {
    const user = userEvent.setup();
    vi.spyOn(authApi, 'forgotPassword').mockResolvedValue(undefined);
    vi.spyOn(authApi, 'verifyResetCode').mockRejectedValue(new ApiError(400, 'Invalid or expired code'));
    renderApp('/forgot-password');
    await user.type(screen.getByLabelText('Email'), 'asha@example.com');
    await user.click(screen.getByRole('button', { name: 'Send code' }));
    await user.type(await screen.findByLabelText('6-digit code'), '000000');
    await user.click(screen.getByRole('button', { name: 'Verify' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid or expired code');
    expect(screen.getByRole('heading', { name: 'Check your email' })).toBeInTheDocument();
  });
});
