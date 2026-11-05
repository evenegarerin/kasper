import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { DEMO_EMAIL, DEMO_PASSWORD, UNVERIFIED_EMAIL } from '../../mocks/seed';
import { renderApp } from '../../test/render';

async function logIn(email: string, password: string) {
  const user = userEvent.setup();
  await user.type(screen.getByLabelText(/email/i), email);
  await user.type(screen.getByLabelText(/^password/i), password);
  await user.click(screen.getByRole('button', { name: /^log in$/i }));
}

describe('login flow', () => {
  it('logs in and opens the repositories page', async () => {
    const { router } = renderApp('/login');
    await logIn(DEMO_EMAIL, DEMO_PASSWORD);
    expect(await screen.findByRole('heading', { name: 'Repositories' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/app');
    expect(await screen.findByRole('link', { name: 'acme/checkout-service' })).toBeInTheDocument();
  });

  it('shows a verification hint for email_not_verified', async () => {
    const { router } = renderApp('/login');
    await logIn(UNVERIFIED_EMAIL, DEMO_PASSWORD);
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(/verify your email first/i);
    expect(alert).toHaveTextContent(UNVERIFIED_EMAIL);
    expect(router.state.location.pathname).toBe('/login');
  });

  it('shows an error for wrong credentials', async () => {
    renderApp('/login');
    await logIn(DEMO_EMAIL, 'definitely-not-it');
    expect(await screen.findByRole('alert')).toHaveTextContent('Email or password is wrong.');
  });
});

describe('protected routes', () => {
  it('redirects to /login when GET /api/me returns 401', async () => {
    const { router } = renderApp('/app/settings');
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/login');
  });

  it('returns to the originally requested page after logging in', async () => {
    const { router } = renderApp('/app/settings');
    await screen.findByRole('heading', { name: 'Log in' });
    await logIn(DEMO_EMAIL, DEMO_PASSWORD);
    expect(await screen.findByRole('heading', { name: 'Settings' })).toBeInTheDocument();
    await waitFor(() => expect(router.state.location.pathname).toBe('/app/settings'));
  });
});
