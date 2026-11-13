import { screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { DEMO_EMAIL } from '../../mocks/seed';
import { renderApp } from '../../test/render';
import { resetMockBackend } from '../../test/server';

const header = () => screen.getByRole('banner');

describe('landing header session actions', () => {
  it('offers log in and create account when /api/me answers 401', async () => {
    renderApp('/');

    const register = await within(header()).findByRole('link', { name: 'Create account' });
    expect(register).toHaveAttribute('href', '/register');
    expect(within(header()).getByRole('link', { name: 'Log in', hidden: true })).toHaveAttribute('href', '/login');
    expect(within(header()).queryByRole('link', { name: 'Open app', hidden: true })).not.toBeInTheDocument();
    expect(within(header()).queryByText(`Signed in as ${DEMO_EMAIL}`)).not.toBeInTheDocument();
  });

  it('shows the signed-in email and an Open app link to /app when signed in', async () => {
    resetMockBackend({ loggedIn: true });
    renderApp('/');

    const openApp = await within(header()).findByRole('link', { name: 'Open app' });
    expect(openApp).toHaveAttribute('href', '/app');
    expect(within(header()).getByText(`Signed in as ${DEMO_EMAIL}`)).toBeInTheDocument();
    expect(within(header()).queryByRole('link', { name: 'Log in', hidden: true })).not.toBeInTheDocument();
    expect(within(header()).queryByRole('link', { name: 'Create account', hidden: true })).not.toBeInTheDocument();
  });
});
